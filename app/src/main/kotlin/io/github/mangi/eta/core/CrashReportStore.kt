package io.github.mangi.eta.core

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.mangi.eta.BuildConfig
import io.github.mangi.eta.R
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

/**
 * 纯本地崩溃捕获、脱敏运行面包屑与诊断包导出中心（零第三方 SDK）。
 */
internal object CrashReportStore {

    private const val MAX_BREADCRUMBS = 150
    private const val MAX_REPORT_FILES = 10
    private const val CRASH_GUARD_PREFS = "eta_crash_guard"
    private const val KEY_LAST_CRASH_UI_AT = "last_crash_ui_at"
    private const val KEY_LAST_EXIT_REASON_TS = "last_exit_reason_ts"
    private const val KEY_UNREAD_CRASH_FILE = "unread_crash_file"
    private const val CRASH_GUARD_COOLDOWN_MS = 3_000L
    private const val CRASH_DIR = "crash_reports"
    private const val DIAGNOSTIC_DIR = "diagnostics"
    private const val CRASH_CHANNEL_ID = "eta_crash_report"
    internal const val CRASH_NOTIFICATION_ID = 0x457401
    private const val MAX_EXIT_TRACE_BYTES = 1024 * 1024
    private const val MAX_TEXT_TRACE_BYTES = 16 * 1024
    private const val MAX_TOMBSTONE_FRAMES = 32

    @Volatile
    private var installed = false

    private val breadcrumbLock = Any()
    private val breadcrumbs = ArrayDeque<String>(MAX_BREADCRUMBS)
    private val timestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    fun install(
        application: Application,
        crashActivityClassName: String = "io.github.mangi.eta.ui.screens.crash.CrashReportActivity",
    ) {
        if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true)) return
        val processName = runCatching { Application.getProcessName() }.getOrDefault("")
        if (processName.endsWith(":crash")) return
        if (installed) return
        synchronized(this) {
            if (installed) return
            installed = true
            val appContext = application.applicationContext
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                val reportFile = runCatching {
                    persistJavaCrash(appContext, processName.ifBlank { appContext.packageName }, thread, throwable)
                }.getOrNull()
                val headline = "${throwable::class.java.simpleName}: ${throwable.message.orEmpty().take(160)}"
                val displayPath = resolveDisplayLogPath(appContext, reportFile?.name.orEmpty())
                if (reportFile != null) {
                    postCrashNotification(appContext, reportFile, displayPath, headline)
                }
                val launchedCrashUi = reportFile != null &&
                    tryLaunchCrashFeedback(appContext, reportFile, displayPath, headline)
                if (launchedCrashUi) {
                    runCatching { Process.killProcess(Process.myPid()) }
                    exitProcess(10)
                } else if (previousHandler != null) {
                    previousHandler.uncaughtException(thread, throwable)
                } else {
                    runCatching { Process.killProcess(Process.myPid()) }
                    exitProcess(10)
                }
            }
        }
    }

    fun recordBreadcrumb(level: String, message: String) {
        if (message.isBlank()) return
        val sanitized = sanitizeSensitiveText(message).take(260)
        val ts = timestampFormat.get()?.format(Date()) ?: System.currentTimeMillis().toString()
        val entry = "$ts [$level] $sanitized"
        synchronized(breadcrumbLock) {
            if (breadcrumbs.size >= MAX_BREADCRUMBS) {
                breadcrumbs.removeFirst()
            }
            breadcrumbs.addLast(entry)
        }
    }

    fun recordRoute(routeName: String) {
        recordBreadcrumb("NAV", "route=$routeName")
    }

    internal fun snapshotBreadcrumbs(): List<String> = synchronized(breadcrumbLock) {
        breadcrumbs.toList()
    }

    private fun stripControlChars(input: String, keepNewlines: Boolean = true): String {
        var needsClean = false
        for (ch in input) {
            val isBad = ch == '\u007F' || (ch < ' ' && ch != '\t' && (!keepNewlines || (ch != '\n' && ch != '\r')))
            if (isBad) {
                needsClean = true
                break
            }
        }
        if (!needsClean) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val isBad = ch == '\u007F' || (ch < ' ' && ch != '\t' && (!keepNewlines || (ch != '\n' && ch != '\r')))
            if (!isBad) sb.append(ch)
        }
        return sb.toString()
    }

    internal fun sanitizeSensitiveText(input: String): String {
        var out = stripControlChars(input.replace('\r', ' ').replace('\n', ' '), keepNewlines = false)
        out = BEARER_REGEX.replace(out, "Bearer [REDACTED]")
        out = KEY_PREFIX_REGEX.replace(out, "[REDACTED_KEY]")
        out = AUTH_HEADER_REGEX.replace(out) { "${it.groupValues[1]}: [REDACTED]" }
        out = SECRET_KV_REGEX.replace(out) { "${it.groupValues[1]}=[REDACTED]" }
        return out.trim()
    }

    fun checkSystemExitCrash(context: Context) {
        val appContext = context.applicationContext
        val am = appContext.getSystemService(ActivityManager::class.java) ?: return
        val reasons = runCatching {
            am.getHistoricalProcessExitReasons(appContext.packageName, 0, 5)
        }.getOrNull().orEmpty()
        val prefs = appContext.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
        val lastSeenTs = prefs.getLong(KEY_LAST_EXIT_REASON_TS, 0L)
        val candidate = reasons.firstOrNull { info ->
            info.timestamp > lastSeenTs && isUnexpectedExitReason(info.reason)
        } ?: return

        prefs.edit().putLong(KEY_LAST_EXIT_REASON_TS, candidate.timestamp).apply()

        // 若刚刚 Java 崩溃已落盘并记录在最近窗口内，不重复制造双份提醒
        val latestCrashAt = listReportFiles(appContext).firstOrNull()?.lastModified() ?: 0L
        if (kotlin.math.abs(candidate.timestamp - latestCrashAt) <= 5_000L &&
            candidate.reason == ApplicationExitInfo.REASON_CRASH
        ) {
            return
        }

        val reasonName = exitReasonLabel(candidate.reason)
        val traceBytes = runCatching {
            candidate.traceInputStream?.use { stream ->
                readBoundedBytes(stream, MAX_EXIT_TRACE_BYTES)
            }
        }.getOrNull() ?: ByteArray(0)
        val traceSnippet = formatExitTrace(candidate.reason, traceBytes)

        val reportText = buildString {
            append(buildEnvironmentHeader(appContext, candidate.processName))
            append("ExitReason: ").append(reasonName).append(" (code=").append(candidate.reason).append(")\n")
            append("ExitStatus: ").append(candidate.status).append('\n')
            append("ExitTimestamp: ").append(formatTime(candidate.timestamp)).append('\n')
            candidate.description?.takeIf { it.isNotBlank() }?.let {
                append("Description: ").append(sanitizeSensitiveText(it)).append('\n')
            }
            if (traceSnippet.isNotBlank()) {
                append("\n--- System Trace ---\n")
                append(traceSnippet)
                append('\n')
            }
            appendBreadcrumbsSection(this)
        }
        val file = writeReportFile(appContext, "exit_${candidate.timestamp}.txt", reportText)
        if (file != null) {
            prefs.edit().putString(KEY_UNREAD_CRASH_FILE, file.name).apply()
        }
    }

    fun peekUnreadCrash(context: Context): CrashReportSummary? {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
        val name = prefs.getString(KEY_UNREAD_CRASH_FILE, null)?.takeIf { it.isNotBlank() } ?: return null
        val file = File(crashDir(appContext), name)
        if (!file.isFile) {
            prefs.edit().remove(KEY_UNREAD_CRASH_FILE).apply()
            return null
        }
        val content = runCatching { file.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
        if (content.isBlank()) return null
        val headline = content.lineSequence()
            .firstOrNull { line ->
                line.startsWith("Exception:") || line.startsWith("ExitReason:")
            }
            ?.trim()
            ?: "Unexpected termination"
        return CrashReportSummary(
            fileName = file.name,
            headline = headline,
            reportText = content,
            createdAtMs = file.lastModified(),
            displayPath = resolveDisplayLogPath(appContext, file.name),
        )
    }

    fun markUnreadCrashHandled(context: Context) {
        context.applicationContext
            .getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_UNREAD_CRASH_FILE)
            .apply()
    }

    fun listReports(context: Context): List<File> = listReportFiles(context.applicationContext)

    fun buildEnvironmentSummaryText(): String = buildString {
        append("App: Eta Flat ").append(BuildConfig.VERSION_NAME)
        append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append("Package: ").append(BuildConfig.APPLICATION_ID).append('\n')
        append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
        append(" (").append(Build.DEVICE).append(")\n")
        append("Android: ").append(Build.VERSION.RELEASE)
        append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        append("Fingerprint: ").append(Build.DISPLAY)
    }

    fun buildDiagnosticBundleText(context: Context): String {
        val appContext = context.applicationContext
        val latestFile = listReportFiles(appContext).firstOrNull()
        val latestCrash = latestFile
            ?.let { file -> runCatching { file.readText(Charsets.UTF_8) }.getOrNull() }
        val logPathHint = latestFile?.let { resolveDisplayLogPath(appContext, it.name) }
        return formatDiagnosticBundle(
            envHeader = buildEnvironmentHeader(appContext, appContext.packageName),
            breadcrumbs = snapshotBreadcrumbs(),
            latestCrash = latestCrash,
            latestCrashPath = logPathHint,
        )
    }

    internal fun formatDiagnosticBundle(
        envHeader: String,
        breadcrumbs: List<String>,
        latestCrash: String?,
        latestCrashPath: String? = null,
    ): String = buildString {
        append("=== Eta Flat Diagnostic Bundle ===\n")
        append(envHeader)
        if (!latestCrash.isNullOrBlank()) {
            append("\n=== Latest Crash Report ===\n")
            if (!latestCrashPath.isNullOrBlank()) {
                append("LogPath: ").append(latestCrashPath).append('\n')
            }
            append(latestCrash.take(12_000))
            if (latestCrash.length > 12_000) append("\n...(truncated)\n")
        } else {
            append("\n=== Latest Crash Report ===\n(none)\n")
        }
        append("\n--- Breadcrumbs (").append(breadcrumbs.size).append(") ---\n")
        if (breadcrumbs.isEmpty()) {
            append("(empty)\n")
        } else {
            breadcrumbs.forEach { append(it).append('\n') }
        }
    }

    fun createShareDiagnosticIntent(context: Context, customText: String? = null): Intent? {
        val appContext = context.applicationContext
        return runCatching {
            val dir = File(appContext.cacheDir, DIAGNOSTIC_DIR).apply { mkdirs() }
            dir.listFiles()?.forEach { old ->
                if (System.currentTimeMillis() - old.lastModified() > 24 * 3600_000L) old.delete()
            }
            val file = File(dir, "eta-flat-diagnostic-${System.currentTimeMillis()}.txt")
            file.writeText(customText ?: buildDiagnosticBundleText(appContext), Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file,
            )
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Eta Flat Diagnostic Report")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.getOrNull()
    }

    private fun persistJavaCrash(
        appContext: Context,
        processName: String,
        thread: Thread,
        throwable: Throwable,
    ): File? {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val nowMs = System.currentTimeMillis()
        val text = buildString {
            append(buildEnvironmentHeader(appContext, processName))
            append("Thread: ").append(thread.name)
        @Suppress("DEPRECATION")
        append(" (id=").append(thread.id).append(")\n")
            append("Time: ").append(formatTime(nowMs)).append('\n')
            append("Exception: ").append(throwable::class.java.name)
            throwable.message?.let { append(": ").append(sanitizeSensitiveText(it)) }
            append("\n\n--- Stacktrace ---\n")
            append(sw.toString())
            append('\n')
            appendBreadcrumbsSection(this)
        }
        val file = writeReportFile(appContext, "crash_$nowMs.txt", text)
        if (file != null) {
            appContext.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_UNREAD_CRASH_FILE, file.name)
                .commit()
        }
        return file
    }

    private fun tryLaunchCrashFeedback(
        appContext: Context,
        reportFile: File,
        displayPath: String,
        headline: String,
    ): Boolean {
        val prefs = appContext.getSharedPreferences(CRASH_GUARD_PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastAt = prefs.getLong(KEY_LAST_CRASH_UI_AT, 0L)
        if (now - lastAt in 0..CRASH_GUARD_COOLDOWN_MS) {
            return false
        }
        prefs.edit().putLong(KEY_LAST_CRASH_UI_AT, now).commit()

        val overlayStarted = if (Settings.canDrawOverlays(appContext)) {
            runCatching {
                val serviceClass = Class.forName("io.github.mangi.eta.ui.screens.crash.CrashOverlayService")
                val overlayIntent = Intent(appContext, serviceClass).apply {
                    putExtra(EXTRA_REPORT_FILE_NAME, reportFile.name)
                    putExtra(EXTRA_ERROR_HEADLINE, headline)
                    putExtra(EXTRA_LOG_PATH, displayPath)
                }
                appContext.startService(overlayIntent) != null
            }.getOrDefault(false)
        } else {
            false
        }

        val activityStarted = runCatching {
            val clazz = Class.forName("io.github.mangi.eta.ui.screens.crash.CrashReportActivity")
            val intent = Intent(appContext, clazz).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(EXTRA_REPORT_FILE_NAME, reportFile.name)
                putExtra(EXTRA_ERROR_HEADLINE, headline)
                putExtra(EXTRA_LOG_PATH, displayPath)
            }
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)

        return overlayStarted || activityStarted
    }

    private fun postCrashNotification(
        appContext: Context,
        reportFile: File,
        displayPath: String,
        headline: String,
    ) {
        runCatching {
            val nm = appContext.getSystemService(NotificationManager::class.java) ?: return
            if (!nm.areNotificationsEnabled()) return
            val channel = NotificationChannel(
                CRASH_CHANNEL_ID,
                AppStrings.get(R.string.crash_notification_channel_name, "崩溃诊断提醒"),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = AppStrings.get(R.string.crash_notification_channel_desc, "应用发生意外退出时显示本地日志路径并打开诊断页")
            }
            nm.createNotificationChannel(channel)

            val clazz = Class.forName("io.github.mangi.eta.ui.screens.crash.CrashReportActivity")
            val tapIntent = Intent(appContext, clazz).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                putExtra(EXTRA_REPORT_FILE_NAME, reportFile.name)
                putExtra(EXTRA_ERROR_HEADLINE, headline)
                putExtra(EXTRA_LOG_PATH, displayPath)
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                CRASH_NOTIFICATION_ID,
                tapIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val title = AppStrings.get(R.string.crash_notification_title, "Eta Flat 刚才意外退出了")
            val body = AppStrings.get(
                R.string.crash_notification_body,
                "%1\$s\n日志已保存至：%2\$s",
                headline,
                displayPath,
            )
            val notification = Notification.Builder(appContext, CRASH_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(headline)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ERROR)
                .build()
            nm.notify(CRASH_NOTIFICATION_ID, notification)
        }
    }

    fun resolveDisplayLogPath(context: Context, fileName: String): String {
        val appContext = context.applicationContext
        val cleanName = if (fileName.isNotBlank()) File(fileName).name else ""
        val extDir = externalCrashDir(appContext)
        if (extDir != null) {
            return if (cleanName.isNotEmpty()) File(extDir, cleanName).absolutePath else extDir.absolutePath
        }
        val internalDir = crashDir(appContext)
        return if (cleanName.isNotEmpty()) File(internalDir, cleanName).absolutePath else internalDir.absolutePath
    }

    private fun buildEnvironmentHeader(context: Context, processName: String): String = buildString {
        append("App: Eta Flat ").append(BuildConfig.VERSION_NAME)
            .append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        append("Package: ").append(context.packageName).append('\n')
        append("Process: ").append(processName).append('\n')
        append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" (").append(Build.DEVICE).append(")\n")
        append("Android: ").append(Build.VERSION.RELEASE)
            .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        append("Build: ").append(Build.DISPLAY).append('\n')
    }

    private fun appendBreadcrumbsSection(out: StringBuilder) {
        val items = snapshotBreadcrumbs()
        out.append("\n--- Breadcrumbs (").append(items.size).append(") ---\n")
        if (items.isEmpty()) {
            out.append("(empty)\n")
        } else {
            items.forEach { out.append(it).append('\n') }
        }
    }

    private fun crashDir(context: Context): File =
        File(context.filesDir, CRASH_DIR).apply { mkdirs() }

    private fun externalCrashDir(context: Context): File? =
        runCatching {
            context.getExternalFilesDir(CRASH_DIR)?.apply { mkdirs() }
        }.getOrNull()

    private fun listReportFiles(context: Context): List<File> =
        crashDir(context)
            .listFiles { f -> f.isFile && f.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    private fun writeReportFile(context: Context, name: String, content: String): File? {
        runCatching {
            val extDir = externalCrashDir(context)
            if (extDir != null) {
                val extTarget = File(extDir, name)
                extTarget.writeText(content, Charsets.UTF_8)
                val extAll = extDir.listFiles { f -> f.isFile && f.name.endsWith(".txt") }
                    ?.sortedByDescending { it.lastModified() }
                    .orEmpty()
                if (extAll.size > MAX_REPORT_FILES) {
                    extAll.drop(MAX_REPORT_FILES).forEach { it.delete() }
                }
            }
        }
        return runCatching {
            val dir = crashDir(context)
            val target = File(dir, name)
            target.writeText(content, Charsets.UTF_8)
            val all = listReportFiles(context)
            if (all.size > MAX_REPORT_FILES) {
                all.drop(MAX_REPORT_FILES).forEach { it.delete() }
            }
            target
        }.getOrNull()
    }

    private fun isUnexpectedExitReason(reason: Int): Boolean =
        reason == ApplicationExitInfo.REASON_CRASH ||
            reason == ApplicationExitInfo.REASON_CRASH_NATIVE ||
            reason == ApplicationExitInfo.REASON_ANR ||
            reason == ApplicationExitInfo.REASON_LOW_MEMORY

    private fun readBoundedBytes(stream: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(minOf(maxBytes, 8 * 1024))
        val buf = ByteArray(4 * 1024)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = stream.read(buf, 0, minOf(buf.size, remaining))
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    internal fun formatExitTrace(reason: Int, bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (reason == ApplicationExitInfo.REASON_CRASH_NATIVE && looksLikeBinary(bytes)) {
            val parsed = runCatching { parseNativeTombstoneProto(bytes) }.getOrNull()
            if (!parsed.isNullOrBlank()) return parsed
            val ascii = extractReadableAsciiSnippets(bytes, limit = 12)
            return buildString {
                append("[Native tombstone binary: ").append(bytes.size).append(" bytes]")
                if (ascii.isNotEmpty()) {
                    append('\n')
                    ascii.forEach { append(sanitizeSensitiveText(it)).append('\n') }
                }
            }.trimEnd()
        }
        val textBytes = if (bytes.size > MAX_TEXT_TRACE_BYTES) bytes.copyOf(MAX_TEXT_TRACE_BYTES) else bytes
        return stripControlChars(String(textBytes, Charsets.UTF_8), keepNewlines = true)
    }

    private fun looksLikeBinary(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 256)
        var nonText = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return true
            if (b < 0x20 && b != 0x09 && b != 0x0A && b != 0x0D) {
                nonText++
            }
        }
        return nonText > sampleLen / 10
    }

    private fun extractReadableAsciiSnippets(bytes: ByteArray, limit: Int): List<String> {
        val snippets = ArrayList<String>(limit)
        val current = StringBuilder()
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            if (b in 0x20..0x7E) {
                current.append(b.toChar())
            } else {
                if (current.length >= 10) {
                    snippets += current.toString().take(180)
                    if (snippets.size >= limit) return snippets
                }
                current.setLength(0)
            }
        }
        if (current.length >= 10 && snippets.size < limit) {
            snippets += current.toString().take(180)
        }
        return snippets
    }

    private data class TombstoneFrame(
        val relPc: Long = 0L,
        val pc: Long = 0L,
        val functionName: String = "",
        val functionOffset: Long = 0L,
        val fileName: String = "",
        val buildId: String = "",
    )

    private data class TombstoneThread(
        val id: Int = 0,
        val name: String = "",
        val frames: MutableList<TombstoneFrame> = mutableListOf(),
        val notes: MutableList<String> = mutableListOf(),
    )

    private data class TombstoneSignal(
        val number: Int = 0,
        val name: String = "",
        val code: Int = 0,
        val codeName: String = "",
        val hasFaultAddress: Boolean = false,
        val faultAddress: Long = 0L,
    )

    private class ProtoReader(
        private val data: ByteArray,
        private var pos: Int = 0,
        private val end: Int = data.size,
    ) {
        fun hasMore(): Boolean = pos < end

        fun readVarint(): Long? {
            var result = 0L
            var shift = 0
            while (shift < 64 && pos < end) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return null
        }

        fun readLengthDelimited(): Pair<Int, Int>? {
            val len = readVarint() ?: return null
            if (len < 0L || len > (end - pos).toLong()) return null
            val start = pos
            pos += len.toInt()
            return start to pos
        }

        fun readString(): String? {
            val (start, limit) = readLengthDelimited() ?: return null
            return stripControlChars(String(data, start, limit - start, Charsets.UTF_8), keepNewlines = true)
        }

        fun skip(wireType: Int): Boolean = when (wireType) {
            0 -> readVarint() != null
            1 -> {
                if (pos + 8 > end) false else {
                    pos += 8
                    true
                }
            }
            2 -> readLengthDelimited() != null
            5 -> {
                if (pos + 4 > end) false else {
                    pos += 4
                    true
                }
            }
            else -> false
        }
    }

    /**
     * 轻量纯 Kotlin AOSP `tombstone.proto` 解码器（零额外 protobuf 依赖，严格有界）。
     * 字段号依据 AOSP `system/core/debuggerd/proto/tombstone.proto`。
     */
    private fun parseNativeTombstoneProto(bytes: ByteArray): String? {
        val reader = ProtoReader(bytes)
        var buildFingerprint = ""
        var timestamp = ""
        var pid = 0
        var tid = 0
        var selinuxLabel = ""
        var abortMessage = ""
        val commandLine = mutableListOf<String>()
        var signal: TombstoneSignal? = null
        val causes = mutableListOf<String>()
        var crashThread: TombstoneThread? = null
        var fallbackThread: TombstoneThread? = null
        val deferredThreads = LinkedHashMap<Int, TombstoneThread>()

        while (reader.hasMore()) {
            val tag = reader.readVarint() ?: break
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x07L).toInt()
            when (fieldNumber) {
                2 -> if (wireType == 2) buildFingerprint = reader.readString().orEmpty() else if (!reader.skip(wireType)) break
                4 -> if (wireType == 2) timestamp = reader.readString().orEmpty() else if (!reader.skip(wireType)) break
                5 -> if (wireType == 0) pid = (reader.readVarint() ?: break).toInt() else if (!reader.skip(wireType)) break
                6 -> if (wireType == 0) tid = (reader.readVarint() ?: break).toInt() else if (!reader.skip(wireType)) break
                8 -> if (wireType == 2) selinuxLabel = reader.readString().orEmpty() else if (!reader.skip(wireType)) break
                9 -> if (wireType == 2) reader.readString()?.let { if (commandLine.size < 4) commandLine += it } else if (!reader.skip(wireType)) break
                10 -> if (wireType == 2) {
                    val (s, e) = reader.readLengthDelimited() ?: break
                    signal = parseSignal(bytes, s, e)
                } else if (!reader.skip(wireType)) break
                14 -> if (wireType == 2) abortMessage = reader.readString().orEmpty() else if (!reader.skip(wireType)) break
                15 -> if (wireType == 2) {
                    val (s, e) = reader.readLengthDelimited() ?: break
                    parseCause(bytes, s, e)?.takeIf { it.isNotBlank() }?.let { if (causes.size < 4) causes += it }
                } else if (!reader.skip(wireType)) break
                16 -> if (wireType == 2) {
                    val (s, e) = reader.readLengthDelimited() ?: break
                    if (tid != 0) {
                        val key = parseThreadMapEntryKey(bytes, s, e)
                        if (key == tid || (crashThread == null && fallbackThread == null)) {
                            parseThreadMapEntry(bytes, s, e)?.let { (entryKey, thread) ->
                                if (entryKey == tid || thread.id == tid) {
                                    crashThread = thread
                                } else if (fallbackThread == null) {
                                    fallbackThread = thread
                                }
                            }
                        }
                    } else if (deferredThreads.size < 256) {
                        parseThreadMapEntry(bytes, s, e)?.let { (key, thread) ->
                            deferredThreads[key] = thread
                        }
                    }
                } else if (!reader.skip(wireType)) break
                else -> if (!reader.skip(wireType)) break
            }
        }

        val targetThread = crashThread
            ?: deferredThreads[tid]
            ?: deferredThreads.values.firstOrNull { it.id == tid }
            ?: fallbackThread
            ?: deferredThreads.values.firstOrNull()

        val hasAnyUseful = signal != null || abortMessage.isNotBlank() || causes.isNotEmpty() || targetThread != null
        if (!hasAnyUseful) return null

        val out = StringBuilder()
        if (buildFingerprint.isNotBlank()) {
            out.append("BuildFingerprint: ").append(sanitizeSensitiveText(buildFingerprint)).append('\n')
        }
        if (timestamp.isNotBlank()) {
            out.append("TombstoneTime: ").append(sanitizeSensitiveText(timestamp)).append('\n')
        }
        if (pid != 0 || tid != 0) {
            out.append("pid: ").append(pid).append(", tid: ").append(tid).append('\n')
        }
        if (commandLine.isNotEmpty()) {
            out.append("CmdLine: ").append(sanitizeSensitiveText(commandLine.joinToString(" "))).append('\n')
        }
        if (selinuxLabel.isNotBlank()) {
            out.append("SELinux: ").append(sanitizeSensitiveText(selinuxLabel)).append('\n')
        }
        signal?.let { sig ->
            val sigName = sig.name.ifBlank { "SIG_${sig.number}" }
            val codeText = sig.codeName.ifBlank { sig.code.toString() }
            out.append("Signal: ").append(sigName).append(" (").append(sig.number)
                .append("), code ").append(sig.code).append(" (").append(codeText).append(')')
            if (sig.hasFaultAddress) {
                out.append(", fault addr 0x").append(java.lang.Long.toUnsignedString(sig.faultAddress, 16))
            }
            out.append('\n')
        }
        if (abortMessage.isNotBlank()) {
            out.append("AbortMessage: ").append(sanitizeSensitiveText(abortMessage).take(600)).append('\n')
        }
        causes.forEach { cause ->
            out.append("Cause: ").append(sanitizeSensitiveText(cause).take(300)).append('\n')
        }
        targetThread?.let { thread ->
            val threadId = if (thread.id != 0) thread.id else tid
            val threadName = sanitizeSensitiveText(thread.name.ifBlank { "unknown" })
            out.append("\nThread: ").append(threadName).append(" (tid=").append(threadId).append(")\n")
            thread.notes.take(4).forEach { note ->
                out.append("NOTE: ").append(sanitizeSensitiveText(note)).append('\n')
            }
            thread.frames.take(MAX_TOMBSTONE_FRAMES).forEachIndexed { idx, frame ->
                val addr = if (frame.relPc != 0L) frame.relPc else frame.pc
                val file = sanitizeSensitiveText(frame.fileName.ifBlank { "<unknown>" })
                out.append('#').append(idx.toString().padStart(2, '0'))
                    .append(" pc 0x").append(java.lang.Long.toUnsignedString(addr, 16))
                    .append(' ').append(file)
                if (frame.functionName.isNotBlank()) {
                    out.append(" (").append(sanitizeSensitiveText(frame.functionName))
                    if (frame.functionOffset != 0L) {
                        out.append("+0x").append(java.lang.Long.toUnsignedString(frame.functionOffset, 16))
                    }
                    out.append(')')
                }
                if (frame.buildId.isNotBlank()) {
                    out.append(" (BuildId: ").append(sanitizeSensitiveText(frame.buildId)).append(')')
                }
                out.append('\n')
            }
        }
        return out.toString().trimEnd()
    }

    private fun parseSignal(data: ByteArray, start: Int, end: Int): TombstoneSignal {
        val reader = ProtoReader(data, start, end)
        var number = 0
        var name = ""
        var code = 0
        var codeName = ""
        var hasFaultAddress = false
        var faultAddress = 0L
        while (reader.hasMore()) {
            val tag = reader.readVarint() ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when (field) {
                1 -> if (wire == 0) number = (reader.readVarint() ?: break).toInt() else if (!reader.skip(wire)) break
                2 -> if (wire == 2) name = reader.readString().orEmpty() else if (!reader.skip(wire)) break
                3 -> if (wire == 0) code = (reader.readVarint() ?: break).toInt() else if (!reader.skip(wire)) break
                4 -> if (wire == 2) codeName = reader.readString().orEmpty() else if (!reader.skip(wire)) break
                8 -> if (wire == 0) hasFaultAddress = (reader.readVarint() ?: break) != 0L else if (!reader.skip(wire)) break
                9 -> if (wire == 0) faultAddress = reader.readVarint() ?: break else if (!reader.skip(wire)) break
                else -> if (!reader.skip(wire)) break
            }
        }
        return TombstoneSignal(number, name, code, codeName, hasFaultAddress, faultAddress)
    }

    private fun parseCause(data: ByteArray, start: Int, end: Int): String? {
        val reader = ProtoReader(data, start, end)
        var humanReadable: String? = null
        while (reader.hasMore()) {
            val tag = reader.readVarint() ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            if (field == 1 && wire == 2) {
                humanReadable = reader.readString()
            } else if (!reader.skip(wire)) {
                break
            }
        }
        return humanReadable
    }

    private fun parseThreadMapEntryKey(data: ByteArray, start: Int, end: Int): Int? {
        val reader = ProtoReader(data, start, end)
        while (reader.hasMore()) {
            val tag = reader.readVarint() ?: return null
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            if (field == 1 && wire == 0) {
                return reader.readVarint()?.toInt()
            } else if (!reader.skip(wire)) {
                return null
            }
        }
        return null
    }

    private fun parseThreadMapEntry(data: ByteArray, start: Int, end: Int): Pair<Int, TombstoneThread>? {
        val reader = ProtoReader(data, start, end)
        var key = 0
        var thread: TombstoneThread? = null
        while (reader.hasMore()) {
            val tag = reader.readVarint() ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when (field) {
                1 -> if (wire == 0) key = (reader.readVarint() ?: break).toInt() else if (!reader.skip(wire)) break
                2 -> if (wire == 2) {
                    val (ts, te) = reader.readLengthDelimited() ?: break
                    thread = parseThread(data, ts, te)
                } else if (!reader.skip(wire)) break
                else -> if (!reader.skip(wire)) break
            }
        }
        return thread?.let { (if (key != 0) key else it.id) to it }
    }

    private fun parseThread(data: ByteArray, start: Int, end: Int): TombstoneThread {
        val reader = ProtoReader(data, start, end)
        var id = 0
        var name = ""
        val frames = mutableListOf<TombstoneFrame>()
        val notes = mutableListOf<String>()
        while (reader.hasMore()) {
            val tag = reader.readVarint() ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when (field) {
                1 -> if (wire == 0) id = (reader.readVarint() ?: break).toInt() else if (!reader.skip(wire)) break
                2 -> if (wire == 2) name = reader.readString().orEmpty() else if (!reader.skip(wire)) break
                4 -> if (wire == 2) {
                    val (fs, fe) = reader.readLengthDelimited() ?: break
                    if (frames.size < MAX_TOMBSTONE_FRAMES) {
                        frames += parseBacktraceFrame(data, fs, fe)
                    }
                } else if (!reader.skip(wire)) break
                7 -> if (wire == 2) reader.readString()?.let { if (notes.size < 4) notes += it } else if (!reader.skip(wire)) break
                else -> if (!reader.skip(wire)) break
            }
        }
        return TombstoneThread(id = id, name = name, frames = frames, notes = notes)
    }

    private fun parseBacktraceFrame(data: ByteArray, start: Int, end: Int): TombstoneFrame {
        val reader = ProtoReader(data, start, end)
        var relPc = 0L
        var pc = 0L
        var functionName = ""
        var functionOffset = 0L
        var fileName = ""
        var buildId = ""
        while (reader.hasMore()) {
            val tag = reader.readVarint() ?: break
            val field = (tag ushr 3).toInt()
            val wire = (tag and 0x07L).toInt()
            when (field) {
                1 -> if (wire == 0) relPc = reader.readVarint() ?: break else if (!reader.skip(wire)) break
                2 -> if (wire == 0) pc = reader.readVarint() ?: break else if (!reader.skip(wire)) break
                4 -> if (wire == 2) functionName = reader.readString().orEmpty() else if (!reader.skip(wire)) break
                5 -> if (wire == 0) functionOffset = reader.readVarint() ?: break else if (!reader.skip(wire)) break
                6 -> if (wire == 2) fileName = reader.readString().orEmpty() else if (!reader.skip(wire)) break
                8 -> if (wire == 2) buildId = reader.readString().orEmpty() else if (!reader.skip(wire)) break
                else -> if (!reader.skip(wire)) break
            }
        }
        return TombstoneFrame(relPc, pc, functionName, functionOffset, fileName, buildId)
    }

    private fun exitReasonLabel(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "NATIVE_CRASH"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY"
        else -> "EXIT_$reason"
    }

    private fun formatTime(ms: Long): String =
        timestampFormat.get()?.format(Date(ms)) ?: ms.toString()

    internal const val EXTRA_REPORT_FILE_NAME = "extra_report_file_name"
    internal const val EXTRA_ERROR_HEADLINE = "extra_error_headline"
    internal const val EXTRA_LOG_PATH = "extra_log_path"

    private val BEARER_REGEX = Regex("""Bearer\s+[A-Za-z0-9._\-+/=]+""", RegexOption.IGNORE_CASE)
    private val KEY_PREFIX_REGEX = Regex("""\b(?:sk-[A-Za-z0-9_-]{8,}|AIza[A-Za-z0-9_-]{12,}|gh[po]_[A-Za-z0-9]{12,})""")
    private val AUTH_HEADER_REGEX = Regex("""(?i)\b(Cookie|Authorization|x-api-key)\s*[:=]\s*[^\r\n;]+""")
    private val SECRET_KV_REGEX = Regex("""(?i)\b(pwd|password|token|secret|api_?key)\s*[:=]\s*[^\s,&;]+""")
}

internal data class CrashReportSummary(
    val fileName: String,
    val headline: String,
    val reportText: String,
    val createdAtMs: Long,
    val displayPath: String = "",
)
