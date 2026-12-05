package io.github.mangi.eta.ui.components.chat.shell

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 聊天自定义壁纸本地存储。
 *
 * 从相册 Uri 按长边不超过 1920px 采样解码并落盘至应用私有目录，
 * 避免原图过大引起 OOM 或后续系统收回临时图库 Uri 读取权限导致黑屏。
 *
 * 随机壁纸是一个「多图池」：所有导入的图片都保留在同一目录，
 * 由外观设置里的 imagePool 记录生效顺序；
 * 单选壁纸（importWallpaper）仍保持旧行为——导入新图即清掉其它文件。
 */
internal object ChatBackgroundStorage {
    private const val DIR_NAME = "chat_backgrounds"
    private const val MAX_EDGE_PX = 1920
    private const val JPEG_QUALITY = 88

    /** 随机壁纸池上限：超过后按最后修改时间淘汰最旧的图片，避免无限占用存储。 */
    const val MAX_POOL_SIZE = 40

    /**
     * 导入单张壁纸并作为「唯一壁纸」使用：成功后会清理目录内其它文件。
     *
     * @return 落盘后的绝对路径；解码失败或写入失败返回 null。
     */
    suspend fun importWallpaper(context: Context, sourceUri: Uri): String? =
        importWallpaper(context, sourceUri, keepExisting = false)

    /**
     * 追加一张壁纸到随机池：不删除已有图片，供多选导入使用。
     *
     * @return 落盘后的绝对路径；解码失败或写入失败返回 null。
     */
    suspend fun addWallpaperToPool(context: Context, sourceUri: Uri): String? =
        importWallpaper(context, sourceUri, keepExisting = true)


    /** 打开图片来源：相册 Uri 走 ContentResolver，file:// 走 FileInputStream。 */
    private fun openSource(context: Context, uri: Uri): java.io.InputStream? =
        if (uri.scheme == "file") {
            runCatching { java.io.FileInputStream(requireNotNull(uri.path)) }.getOrNull()
        } else {
            runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
        }

    private suspend fun importWallpaper(
        context: Context,
        sourceUri: Uri,
        keepExisting: Boolean,
    ): String? = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val dir = File(appContext.filesDir, DIR_NAME).apply { mkdirs() }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching {
            openSource(appContext, sourceUri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
        }
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return@withContext null

        var sample = 1
        while ((rawW / sample) > MAX_EDGE_PX || (rawH / sample) > MAX_EDGE_PX) {
            sample *= 2
        }
        val decoded = runCatching {
            openSource(appContext, sourceUri)?.use { input ->
                BitmapFactory.decodeStream(
                    input,
                    null,
                    BitmapFactory.Options().apply { inSampleSize = sample },
                )
            }
        }.getOrNull() ?: return@withContext null

        val stamp = System.currentTimeMillis()
        val targetFile = File(dir, "wallpaper_${stamp}_${(stamp % 9973)}.jpg")
        val tempFile = File(dir, ".${targetFile.name}.tmp")
        val saved = runCatching {
            val scaled = downscaleIfNeeded(decoded, MAX_EDGE_PX)
            FileOutputStream(tempFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            if (targetFile.exists()) targetFile.delete()
            tempFile.renameTo(targetFile)
        }.getOrDefault(false)

        if (!saved) {
            runCatching { tempFile.delete() }
            runCatching { decoded.recycle() }
            return@withContext null
        }

        if (keepExisting) {
            trimToPoolLimit(dir, keepPath = targetFile.absolutePath)
        } else {
            deleteOthers(dir, keepPath = targetFile.absolutePath)
        }
        targetFile.absolutePath
    }

    /** 列出目录内所有已导入的壁纸，按最后修改时间从旧到新（即导入顺序）。 */
    suspend fun listWallpapers(context: Context): List<String> = withContext(Dispatchers.IO) {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        dir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") && it.length() > 0L }
            ?.sortedBy { it.lastModified() }
            ?.map { it.absolutePath }
            .orEmpty()
    }

    /** 删除池中的一张壁纸，文件不存在时静默成功。 */
    suspend fun deleteWallpaper(context: Context, path: String) = withContext(Dispatchers.IO) {
        val file = File(path.removePrefix("file://"))
        if (file.isFile) runCatching { file.delete() }
        Unit
    }

    /** 清空所有已导入壁纸（设置页「恢复默认纯色」）。 */
    suspend fun clearCustomWallpaper(context: Context) = withContext(Dispatchers.IO) {
        val dir = File(context.applicationContext.filesDir, DIR_NAME)
        dir.listFiles()?.forEach { existing ->
            if (existing.isFile) runCatching { existing.delete() }
        }
    }

    /**
     * 清理「设置里已不存在」的残留文件：
     * 例如用户手动清掉池里某张后进程被杀导致文件没删，或导入中断留下的孤儿文件。
     */
    suspend fun pruneToPool(context: Context, keepPaths: Collection<String>) {
        val keep = keepPaths.map { it.removePrefix("file://") }.toSet()
        withContext(Dispatchers.IO) {
            val dir = File(context.applicationContext.filesDir, DIR_NAME)
            dir.listFiles()?.forEach { existing ->
                if (existing.isFile && existing.absolutePath !in keep) {
                    runCatching { existing.delete() }
                }
            }
        }
        Unit
    }

    private fun deleteOthers(dir: File, keepPath: String) {
        dir.listFiles()?.forEach { existing ->
            if (existing.isFile && existing.absolutePath != keepPath) {
                runCatching { existing.delete() }
            }
        }
    }

    private fun trimToPoolLimit(dir: File, keepPath: String) {
        val files = dir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
        if (files.size <= MAX_POOL_SIZE) return
        val removeCount = files.size - MAX_POOL_SIZE
        files.take(removeCount).forEach { oldest ->
            if (oldest.absolutePath != keepPath) runCatching { oldest.delete() }
        }
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = maxOf(w, h)
        if (longest <= maxEdge || longest <= 0) return bitmap
        val ratio = maxEdge.toFloat() / longest.toFloat()
        val dstW = (w * ratio).toInt().coerceAtLeast(1)
        val dstH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, dstW, dstH, true)
    }
}
