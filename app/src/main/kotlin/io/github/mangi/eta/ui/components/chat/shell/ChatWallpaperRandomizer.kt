package io.github.mangi.eta.ui.components.chat.shell

import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatWallpaperRotation
import java.io.File
import kotlin.random.Random

/**
 * 随机聊天壁纸选择器。
 *
 * 设计原则：
 * - **纯逻辑可测**：[rotationKey]、[pick]、[millisUntilNextRotation] 不碰 Compose / Android FS，
 *   可以直接在 JVM 单元测试里验证轮换边界；
 * - **同一时间片稳定**：用 [rotationKey] 作为「时间片指纹」，进程内记住上次结果，
 *   列表重组、拖滑块、键盘弹出都不会让壁纸跳动；
 * - **失败即降级**：池里全是坏路径时返回 null，由背景层退回纯色底，绝不黑屏。
 */
internal object ChatWallpaperRandomizer {
    private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
    private const val MIN_TICK_MILLIS = 1_000L

    private data class Slot(val key: String, val path: String)

    @Volatile
    private var slot: Slot? = null

    /** 路径是否指向一张真实可读的非空图片文件。 */
    fun isReadableWallpaper(path: String): Boolean {
        val file = File(path.removePrefix("file://"))
        return file.isFile && file.length() > 0L
    }

    /** 已导入且真实存在的壁纸（保持池内顺序）。 */
    fun availablePool(settings: ChatBackgroundSettings): List<String> =
        settings.effectiveWallpaperPool().filter { isReadableWallpaper(it) }

    /**
     * 当前时间片指纹：同一指纹内必须保持同一张壁纸。
     *
     * [entryToken] 由背景层在页面进入时生成，用来实现「每次进入换一张」；
     * [rerollNonce] 让用户点「换一张」时立刻跳出当前指纹。
     */
    fun rotationKey(
        settings: ChatBackgroundSettings,
        entryToken: Long,
        now: Long = System.currentTimeMillis(),
    ): String {
        val slice = when (settings.rotation) {
            ChatWallpaperRotation.PER_ENTRY -> entryToken
            ChatWallpaperRotation.DAILY -> now / DAY_MILLIS
            ChatWallpaperRotation.TIMED -> now / intervalMillis(settings)
        }
        return "${settings.rotation.persistedValue}:$slice:${settings.rerollNonce}"
    }

    /** [ChatWallpaperRotation.TIMED] 的轮换间隔（毫秒），1 分钟到 24 小时。 */
    fun intervalMillis(settings: ChatBackgroundSettings): Long =
        settings.rotationMinutes.coerceIn(1, 24 * 60).toLong() * 60_000L

    /**
     * 距离下一次轮换还有多少毫秒。
     *
     * [ChatWallpaperRotation.PER_ENTRY] 不需要定时器，返回 -1 表示「不要调度」。
     */
    fun millisUntilNextRotation(
        settings: ChatBackgroundSettings,
        now: Long = System.currentTimeMillis(),
    ): Long {
        val span = when (settings.rotation) {
            ChatWallpaperRotation.PER_ENTRY -> return -1L
            ChatWallpaperRotation.DAILY -> DAY_MILLIS
            ChatWallpaperRotation.TIMED -> intervalMillis(settings)
        }
        val remainder = ((now % span) + span) % span
        val until = span - remainder
        // 卡在边界上时多等一个片长，避免定时器空转
        return if (until < MIN_TICK_MILLIS) until + span else until
    }

    /**
     * 解析当前应该显示的壁纸路径。
     *
     * - 随机关闭：返回 [ChatBackgroundSettings.customImagePath]（无效则退回池首张）；
     * - 随机开启：按 [rotationKey] 在池中随机，同一时间片内结果稳定；
     * - 池为空：返回 null，调用侧退纯色底。
     */
    fun resolve(
        settings: ChatBackgroundSettings,
        entryToken: Long,
        now: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
    ): String? {
        val pool = availablePool(settings)
        val fallback = settings.customImagePath?.takeIf { isReadableWallpaper(it) }
        if (pool.isEmpty()) return fallback
        if (!settings.randomEnabled) return fallback ?: pool.first()

        val key = rotationKey(settings, entryToken, now)
        val cached = slot
        if (cached != null && cached.key == key && cached.path in pool) return cached.path

        val previous = cached?.path?.takeIf { cached.key == key }
        val chosen = pick(pool, previous, random) ?: return fallback ?: pool.first()
        slot = Slot(key, chosen)
        return chosen
    }

    /** 在池中挑一张；池大于 1 时尽量不重复 [previous]，避免「换一张」换了个寂寞。 */
    fun pick(pool: List<String>, previous: String?, random: Random): String? {
        if (pool.isEmpty()) return null
        if (pool.size == 1) return pool.first()
        val candidates = if (previous == null) pool else pool.filter { it != previous }
        val safe = candidates.ifEmpty { pool }
        return safe[random.nextInt(safe.size)]
    }
}
