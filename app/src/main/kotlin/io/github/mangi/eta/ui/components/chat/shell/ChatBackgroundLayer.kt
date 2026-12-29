package io.github.mangi.eta.ui.components.chat.shell

import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.data.model.ChatMessageSurfaceStyle
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 聊天区静态背景层。
 *
 * 设计取舍（与「渐进模糊」壳层的本质区别）：
 * - 这里只画一张**静态**底图，模糊也只在解码后的位图 Image 上做单次 `Modifier.blur`；
 * - 绝不对消息卡片做 backdrop 实时采样，滚动时没有任何离屏重绘，长列表也不掉帧；
 * - 任何异常（文件缺失、解码失败、空字节）都静默降级回纯底色，绝不出现黑块或空洞。
 */
@Composable
internal fun ChatBackgroundLayer(
    settings: ChatBackgroundSettings,
    modifier: Modifier = Modifier,
    onRequestChange: (() -> Unit)? = null,
) {
    val palette = rememberFlatChatPalette()
    val isDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val baseColor = if (isDark) palette.pageBackground else Color(0xFFFFFFFF)
    val dimAlpha = settings.dimAlpha.coerceIn(0f, 0.7f)
    val veilColor = if (isDark) Color.Black else Color(0xFFF8F9FC)

    // 「每次进入换一张」：进页面时生成一次性 token，它变了就重新抽签。
    // key 只包含与「该用哪张图」相关的字段，拖模糊 / 压暗滑块不会触发换图。
    val entryToken = remember(
        settings.randomEnabled,
        settings.changeOnEntry,
        settings.wallpaperFolder,
        settings.folderRecursive,
        settings.favoritesOnly,
        settings.imagePool,
        settings.rerollNonce,
    ) {
        System.nanoTime()
    }
    // 定时换：只在开启时挂定时器，到点 bump 一次驱动重新抽签。
    var timerTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(settings.changeOnTimer, settings.timerSeconds) {
        if (!settings.changeOnTimer) return@LaunchedEffect
        while (true) {
            val wait = ChatWallpaperRandomizer.millisUntilNextRotation(settings)
            if (wait <= 0L) return@LaunchedEffect
            delay(wait)
            timerTick++
        }
    }
    // 候选池：壁纸文件夹是目录遍历，放到 IO 线程扫，结果按目录签名缓存 5 秒。
    val pool by produceState(
        initialValue = emptyList<String>(),
        settings.wallpaperFolder,
        settings.folderRecursive,
        settings.favoritesOnly,
        settings.favorites,
        settings.imagePool,
        settings.rerollNonce,
    ) {
        value = withContext(Dispatchers.IO) { ChatWallpaperRandomizer.pool(settings) }
    }
    val wallpaperPath = remember(settings, entryToken, timerTick, pool) {
        if (settings.type == ChatBackgroundType.CUSTOM_IMAGE) {
            ChatWallpaperRandomizer.resolve(settings, entryToken, pool)
        } else {
            null
        }
    }

    // 双击聊天页空白处换一张：在 Initial pass 只观察、不消费事件，
    // 避免覆盖层抢走消息操作栏、深度思考等上层控件的点击。
    val changeRequester = onRequestChange
    val doubleTapModifier = if (settings.changeOnDoubleTap && changeRequester != null) {
        Modifier.pointerInput(changeRequester) {
            awaitPointerEventScope {
                var lastDownTime = 0L
                var lastDownPosition = Offset.Zero
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    // 只看「按下」这一帧（pressed 由 false 变 true），不消费事件
                    if (!change.pressed || change.previousPressed) continue
                    val now = change.uptimeMillis
                    val isSecondTap = now - lastDownTime <= DOUBLE_TAP_TIMEOUT_MS &&
                        (change.position - lastDownPosition).getDistance() <= DOUBLE_TAP_SLOP_PX
                    if (isSecondTap) {
                        lastDownTime = 0L
                        changeRequester()
                    } else {
                        lastDownTime = now
                        lastDownPosition = change.position
                    }
                }
            }
        }
    } else {
        Modifier
    }

    Box(modifier = modifier.fillMaxSize().then(doubleTapModifier)) {
        when (settings.type) {
            ChatBackgroundType.NONE -> {
                Box(modifier = Modifier.fillMaxSize().background(baseColor))
            }

            ChatBackgroundType.PRESET_GRADIENT -> {
                val preset = ChatBackgroundPresets.findPreset(settings.presetId)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(ChatBackgroundPresets.brushFor(preset, isDark)),
                )
                if (dimAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(veilColor.copy(alpha = dimAlpha)),
                    )
                }
            }

            ChatBackgroundType.CUSTOM_IMAGE -> {
                // 先在壁纸池里解析出这张要显示的图：随机关闭时是单选壁纸，
                // 随机开启时按轮换时机在池中挑一张，同一时间片内稳定不闪。
                val path = wallpaperPath
                val cachedInitial = if (path != null) peekCachedWallpaper(path) else null
                val bitmap by produceState<ImageBitmap?>(initialValue = cachedInitial, path) {
                    value = if (path == null) {
                        null
                    } else {
                        peekCachedWallpaper(path) ?: withContext(Dispatchers.IO) { decodeWallpaper(path) }
                    }
                }

                val image = bitmap
                if (image == null) {
                    // 文件缺失 / 解码失败 / 空字节：直接退默认纯底色，不显示错误状态。
                    Box(modifier = Modifier.fillMaxSize().background(baseColor))
                } else {
                    // 双层渲染：
                    // 底层 = 同一张图放大铺满 + 模糊，补上整图比例与屏幕不一致留下的空白；
                    // 上层 = 整图完整显示（ContentScale.Fit），不再裁掉两侧或上下。
                    val fillBlurDp = maxOf(settings.blurDp.coerceIn(0f, 24f), 18f)
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(fillBlurDp.dp)
                            .graphicsLayer {
                                // 轻微放大，避免模糊后边缘出现半透明缝
                                scaleX = 1.08f
                                scaleY = 1.08f
                            },
                    )
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (dimAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(veilColor.copy(alpha = dimAlpha)),
                    )
                }
            }
        }
    }
}

/**
 * 消息卡片底板色。
 *
 * 返回 `null` 表示「不要底板」——即 [ChatBackgroundType.NONE] 或 [ChatMessageSurfaceStyle.TRANSPARENT] 时
 * 沿用聊天页通透排版（柔和渐变预设下直接铺在背景上，不强包白卡）。
 */
internal fun resolveChatMessageCardSurface(
    settings: ChatBackgroundSettings,
    isDark: Boolean,
): Color? {
    if (settings.type == ChatBackgroundType.NONE || settings.surfaceStyle == ChatMessageSurfaceStyle.TRANSPARENT) {
        return null
    }
    return when (settings.surfaceStyle) {
        ChatMessageSurfaceStyle.TRANSPARENT -> null
        ChatMessageSurfaceStyle.SOLID_CARD -> {
            if (isDark) Color(0xFF1C1D21) else Color(0xFFFFFFFF)
        }
        ChatMessageSurfaceStyle.TRANSLUCENT_CARD -> {
            val alpha = settings.cardAlpha.coerceIn(0.55f, 0.96f)
            if (isDark) {
                Color(0xFF18191D).copy(alpha = alpha)
            } else {
                Color(0xFFFFFFFF).copy(alpha = alpha)
            }
        }
    }
}

/**
 * 消息卡片描边色：与底板配套，无背景或无底板模式返回全透明（等价于不画描边）。
 */
internal fun resolveChatMessageCardBorder(
    settings: ChatBackgroundSettings,
    isDark: Boolean,
): Color {
    if (settings.type == ChatBackgroundType.NONE || settings.surfaceStyle == ChatMessageSurfaceStyle.TRANSPARENT) {
        return Color.Transparent
    }
    return when (settings.surfaceStyle) {
        ChatMessageSurfaceStyle.TRANSPARENT -> Color.Transparent
        ChatMessageSurfaceStyle.SOLID_CARD -> {
            if (isDark) Color.White.copy(alpha = 0.07f) else Color.Black.copy(alpha = 0.055f)
        }
        ChatMessageSurfaceStyle.TRANSLUCENT_CARD -> {
            if (isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.075f)
        }
    }
}

/** 预设渐变的展示用小色块（用于设置页的圆形色标）。 */
internal fun presetSwatchBrush(preset: ChatBackgroundPreset, isDark: Boolean): Brush =
    ChatBackgroundPresets.brushFor(preset, isDark)

@Volatile
private var cachedWallpaperKey: String? = null

@Volatile
private var cachedWallpaperBitmap: ImageBitmap? = null

private fun wallpaperCacheKey(file: File): String =
    "${file.absolutePath}|${file.lastModified()}|${file.length()}"

private fun peekCachedWallpaper(path: String): ImageBitmap? {
    val file = File(path.removePrefix("file://"))
    if (!file.isFile || file.length() <= 0L) return null
    val key = wallpaperCacheKey(file)
    return if (cachedWallpaperKey == key) cachedWallpaperBitmap else null
}

/**
 * 后台解码壁纸：目标长边 = 屏幕实际长边，**只缩小不放大**，PNG/JPEG/WEBP 统一走 `ImageDecoder`。
 * 原图比屏幕小就保持原尺寸（不再出现 1440×2178 被解成 720×1089 再放大变糊）。
 * 解码成功后放入单槽内存缓存，切页返回时零闪烁直出；任何异常都返回 null，由调用侧降级。
 */
private fun decodeWallpaper(path: String): ImageBitmap? = runCatching {
    val file = File(path.removePrefix("file://"))
    if (!file.isFile || file.length() <= 0L) return null
    val key = wallpaperCacheKey(file)
    if (cachedWallpaperKey == key) {
        cachedWallpaperBitmap?.let { return it }
    }

    val metrics = android.content.res.Resources.getSystem().displayMetrics
    val target = maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)

    val source = android.graphics.ImageDecoder.createSource(file)
    android.graphics.ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val srcW = info.size.width
        val srcH = info.size.height
        if (srcW <= 0 || srcH <= 0) return@decodeBitmap
        val maxSide = maxOf(srcW, srcH)
        val scale = if (maxSide > target) target.toFloat() / maxSide else 1f
        val dstW = (srcW * scale).toInt().coerceAtLeast(1)
        val dstH = (srcH * scale).toInt().coerceAtLeast(1)
        decoder.setTargetSize(dstW, dstH)
        decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
    }.asImageBitmap().also { decoded ->
        cachedWallpaperKey = key
        cachedWallpaperBitmap = decoded
    }
}.getOrNull()

/** 双击判定：两次按下间隔上限与位移容差。 */
private const val DOUBLE_TAP_TIMEOUT_MS = 300L
private const val DOUBLE_TAP_SLOP_PX = 80f
