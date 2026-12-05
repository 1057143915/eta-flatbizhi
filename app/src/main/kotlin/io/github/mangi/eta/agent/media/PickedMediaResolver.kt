package io.github.mangi.eta.agent.media

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/**
 * Photo Picker 返回的 Uri 兜底解析。
 *
 * 背景：部分定制 ROM（如 MIUI）在 `ActivityThread.deliverResultsIfNeeded` 里读空 Bundle 抛 NPE，
 * 结果投递被打断，Picker 授予的临时读权限随之丢失——回调拿到了 `content://media/picker/...` 的 id，
 * 但 `ContentResolver.openInputStream` 直接抛 SecurityException，附件因此被判成 InvalidImage。
 *
 * 兜底思路：Photo Picker 的 Uri 末段就是 MediaStore 的 `_ID`（与 `MediaStore.Images.Media` 同一套 id），
 * 用它换回 `content://media/external/images/media/<id>`，这条路走的是应用自己的存储权限，
 * 不再依赖 Picker 的临时授权。只有真正能读出字节才返回候选，避免把无效 Uri 继续传下去。
 */
internal object PickedMediaResolver {

    /** 把 Picker Uri 映射回 MediaStore Uri；换不回来或读不出内容时返回 null。 */
    fun resolveFallback(context: Context, uri: Uri): Uri? {
        if (uri.scheme != "content") return null
        val mediaId = uri.lastPathSegment?.toLongOrNull() ?: return null
        val candidate = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, mediaId)
        val readable = runCatching {
            context.contentResolver.openInputStream(candidate)?.use { input ->
                input.read() >= 0
            } ?: false
        }.getOrDefault(false)
        return candidate.takeIf { readable }
    }
}
