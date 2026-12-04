package io.github.mangi.eta.ui.components.chat

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 聊天图片网络加载器：基于项目已有 OkHttp 客户端提供内存采样 + 磁盘缓存。
 * 仅允许 http/https 链接，单图限制 10 MiB、磁盘缓存上限约 64 MiB。
 */
internal object ChatNetworkImageLoader {
    private const val MAX_IMAGE_BYTES = 10L * 1024L * 1024L
    private const val MAX_DISK_CACHE_BYTES = 64L * 1024L * 1024L
    private const val CACHE_DIR_NAME = "chat_net_images"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val diskMutex = Mutex()

    fun isHttpUrl(source: String): Boolean =
        source.startsWith("http://", ignoreCase = true) ||
            source.startsWith("https://", ignoreCase = true)

    suspend fun loadBitmap(
        context: Context,
        url: String,
        maxDimensionPx: Int = 1600,
    ): ImageBitmap? = withContext(Dispatchers.IO) {
        if (!isHttpUrl(url)) return@withContext null
        val cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME).apply { mkdirs() }
        val cacheFile = File(cacheDir, sha256Hex(url))

        if (cacheFile.isFile && cacheFile.length() > 0L) {
            cacheFile.setLastModified(System.currentTimeMillis())
            decodeSampledFile(cacheFile, maxDimensionPx)?.let { return@withContext it }
            cacheFile.delete()
        }

        val downloaded = downloadToFile(url, cacheFile, cacheDir) ?: return@withContext null
        decodeSampledFile(downloaded, maxDimensionPx)
    }

    private suspend fun downloadToFile(
        url: String,
        targetFile: File,
        cacheDir: File,
    ): File? = diskMutex.withLock {
        if (targetFile.isFile && targetFile.length() > 0L) {
            return@withLock targetFile
        }
        val tempFile = File(cacheDir, "${targetFile.name}.tmp")
        val success = runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "image/*,*/*;q=0.8")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching false
                val body = response.body ?: return@runCatching false
                val contentLength = body.contentLength()
                if (contentLength > MAX_IMAGE_BYTES) return@runCatching false

                var totalBytes = 0L
                val buffer = ByteArray(8192)
                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > MAX_IMAGE_BYTES) return@runCatching false
                            output.write(buffer, 0, read)
                        }
                    }
                }
                totalBytes > 0L
            }
        }.getOrDefault(false)

        if (!success) {
            tempFile.delete()
            return@withLock null
        }

        if (targetFile.exists()) targetFile.delete()
        if (!tempFile.renameTo(targetFile)) {
            tempFile.delete()
            return@withLock null
        }
        trimDiskCacheLocked(cacheDir)
        targetFile
    }

    private fun trimDiskCacheLocked(cacheDir: File) {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_CACHE_BYTES) return
        val sortedByOldest = files.sortedBy { it.lastModified() }
        for (file in sortedByOldest) {
            if (total <= MAX_DISK_CACHE_BYTES * 3 / 4) break
            val size = file.length()
            if (file.delete()) {
                total -= size
            }
        }
    }

    private fun decodeSampledFile(file: File, maxDimensionPx: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        val limit = maxDimensionPx.coerceAtLeast(256)
        while ((w / sample) > limit || (h / sample) > limit) {
            sample *= 2
        }
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        )?.asImageBitmap()
    }.getOrNull()

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val hex = (byte.toInt() and 0xFF).toString(16)
                if (hex.length == 1) append('0')
                append(hex)
            }
        }
    }
}
