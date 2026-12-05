package io.github.mangi.eta.ui.components.chat.shell

import io.github.mangi.eta.data.model.ChatBackgroundSettings
import java.io.File
import kotlin.random.Random

/**
 * 随机聊天壁纸选择器：壁纸文件夹即池。
 *
 * 设计要点：
 * - **不拷贝原图**：只记录路径，扫描后直接解码读取，等于「直接用原图」，放多少张都不占额外空间；
 * - **洗牌袋**：一轮内不重复，播完重新洗牌，比纯随机少出现连抽同一张；
 * - **目录缓存**：扫描结果按「目录 + 目录 mtime + 是否递归」缓存 5 秒，同时限制上限 4000 张，
 *   避免几千张的大目录在每次重组时反复遍历；
 * - **失败降级**：目录不存在、图片被删、解码失败一律跳过，池空时退回纯色底，绝不黑屏。
 */
internal object ChatWallpaperRandomizer {
    /** 池上限：够用且能控制首次扫描耗时。 */
    const val MAX_POOL_SIZE = 4_000

    private const val FOLDER_CACHE_TTL_MS = 5_000L
    private const val MAX_SUBDIR_DEPTH = 2

    private val imageExtensions = setOf("jpg", "jpeg", "png", "webp")

    private data class Slot(val key: String, val path: String)

    @Volatile
    private var slot: Slot? = null

    // 洗牌袋：一轮内不重复
    private val bag = ArrayList<String>()
    private var bagSignature: String = ""
    private var lastPickedPath: String? = null

    private data class FolderCache(
        val signature: String,
        val paths: List<String>,
        val at: Long,
    )

    @Volatile
    private var folderCache: FolderCache? = null

    /** 路径是否指向一张真实可读的非空图片文件。 */
    fun isReadableWallpaper(path: String): Boolean {
        val file = File(path.removePrefix("file://"))
        return file.isFile && file.length() > 0L
    }

    /**
     * 壁纸文件夹里的全部图片（绝对路径，按文件名排序）。
     *
     * 会做 IO，必须从 IO 线程调用；结果按目录签名缓存 5 秒。
     */
    fun scanWallpaperFolder(folder: String, recursive: Boolean): List<String> {
        val dir = File(folder.removePrefix("file://"))
        if (!dir.isDirectory) return emptyList()
        val signature = "${dir.absolutePath}|${dir.lastModified()}|$recursive"
        val now = System.currentTimeMillis()
        val cached = folderCache
        if (cached != null && cached.signature == signature && now - cached.at < FOLDER_CACHE_TTL_MS) {
            return cached.paths
        }
        val collected = ArrayList<String>(64)
        collectImages(dir, recursive, 0, collected)
        val result = collected.sorted().take(MAX_POOL_SIZE)
        folderCache = FolderCache(signature, result, now)
        return result
    }

    /**
     * 当前生效的候选池：壁纸文件夹（或仅收藏） + 手动导入的壁纸。
     *
     * 只轮换收藏时，池子只取 [ChatBackgroundSettings.favorites]。
     */
    fun pool(settings: ChatBackgroundSettings): List<String> {
        val merged = LinkedHashSet<String>()

        if (settings.favoritesOnly) {
            settings.favorites.forEach { path ->
                if (merged.size < MAX_POOL_SIZE && isReadableWallpaper(path)) {
                    merged += path.removePrefix("file://")
                }
            }
            if (merged.isNotEmpty()) return merged.toList()
        }

        settings.wallpaperFolder
            ?.takeIf { it.isNotBlank() }
            ?.let { folder ->
                scanWallpaperFolder(folder, settings.folderRecursive).forEach { path ->
                    if (merged.size < MAX_POOL_SIZE) merged += path
                }
            }

        settings.manualWallpaperPool().forEach { path ->
            if (merged.size < MAX_POOL_SIZE && isReadableWallpaper(path)) {
                merged += path.removePrefix("file://")
            }
        }

        if (merged.isEmpty()) {
            settings.customImagePath?.takeIf { isReadableWallpaper(it) }?.let { merged += it }
        }
        return merged.toList()
    }

    /**
     * 当前时间片指纹：同一指纹内必须保持同一张壁纸。
     *
     * - changeOnEntry：每次进入页面换（[entryToken] 每次组合新生成）；
     * - changeOnTimer：每 [ChatBackgroundSettings.timerSeconds] 秒换一片；
     * - rerollNonce：手动换一张 / 双击换图立即破片。
     */
    fun rotationKey(
        settings: ChatBackgroundSettings,
        entryToken: Long,
        now: Long = System.currentTimeMillis(),
    ): String {
        val key = StringBuilder("n").append(settings.rerollNonce)
        if (settings.changeOnEntry) key.append(":e").append(entryToken)
        if (settings.changeOnTimer) key.append(":t").append(now / settings.timerIntervalMillis())
        return key.toString()
    }

    /**
     * 距离下一次定时换图还有多少毫秒；未开启定时换返回 -1（不要调度定时器）。
     */
    fun millisUntilNextRotation(
        settings: ChatBackgroundSettings,
        now: Long = System.currentTimeMillis(),
    ): Long {
        if (!settings.changeOnTimer) return -1L
        val span = settings.timerIntervalMillis()
        val remainder = ((now % span) + span) % span
        val until = span - remainder
        // 正好卡在切片边界时多等一整片，避免定时器空转
        return if (until < 1_000L) until + span else until
    }

    /**
     * 解析当前应该显示的壁纸路径。
     *
     * @param pool 已扫描好的候选池（由调用方在 IO 线程算好，避免这里重复遍历目录）。
     */
    fun resolve(
        settings: ChatBackgroundSettings,
        entryToken: Long,
        pool: List<String>,
        now: Long = System.currentTimeMillis(),
        random: Random = Random.Default,
    ): String? {
        val pinned = settings.customImagePath?.takeIf { isReadableWallpaper(it) }
        if (pool.isEmpty()) return pinned
        if (!settings.randomEnabled) return pinned ?: pool.first()

        val key = rotationKey(settings, entryToken, now)
        val cached = slot
        if (cached != null && cached.key == key && cached.path in pool) return cached.path

        val chosen = nextFromBag(pool, random) ?: return pinned ?: pool.first()
        slot = Slot(key, chosen)
        return chosen
    }

    /**
     * 洗牌袋抽签：池没变时一轮内不重复；池变化或抽完则重新洗牌，
     * 并尽量让新一轮的第一张不等于上一张（避免跨轮连抽同一图）。
     */
    @Synchronized
    fun nextFromBag(pool: List<String>, random: Random): String? {
        if (pool.isEmpty()) return null
        if (pool.size == 1) {
            lastPickedPath = pool.first()
            return pool.first()
        }
        val signature = "${pool.size}|${pool.first()}|${pool.last()}"
        if (bagSignature != signature) {
            bag.clear()
            bag.addAll(pool)
            bagSignature = signature
            lastPickedPath = null
        }
        if (bag.isEmpty()) {
            bag.addAll(pool)
        }
        val index = random.nextInt(bag.size)
        val picked = bag.removeAt(index)
        // 跨轮边界：上一张恰好又是本轮第一张时，换一张
        val finalPick = if (bag.size == pool.size - 1 && picked == lastPickedPath && bag.isNotEmpty()) {
            val swapIndex = random.nextInt(bag.size)
            val alternative = bag.removeAt(swapIndex)
            bag.add(picked)
            alternative
        } else {
            picked
        }
        lastPickedPath = finalPick
        return finalPick
    }

    /** 池内容签名变化时清掉缓存，供「换一张」后强制重扫使用。 */
    fun invalidateFolderCache() {
        folderCache = null
    }

    private fun collectImages(
        dir: File,
        recursive: Boolean,
        depth: Int,
        out: MutableList<String>,
    ) {
        if (out.size >= MAX_POOL_SIZE) return
        val children = dir.listFiles() ?: return
        children.sortBy { it.name.lowercase() }
        children.forEach { child ->
            if (out.size >= MAX_POOL_SIZE) return@forEach
            if (child.isDirectory) {
                if (recursive && depth < MAX_SUBDIR_DEPTH && !child.name.startsWith(".")) {
                    collectImages(child, recursive, depth + 1, out)
                }
            } else if (child.extension.lowercase() in imageExtensions && child.length() > 0L) {
                out += child.absolutePath
            }
        }
    }
}
