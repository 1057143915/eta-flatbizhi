package io.github.mangi.eta.ui.components.chat.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.ui.app.LocalAppearanceSettings

/**
 * 极简扁平圆形操作钮：纯色底 + 轻柔弥散阴影 + 0.5dp 淡描边，
 * 不依赖毛玻璃离屏采样，用于顶栏左右按钮与悬浮回底钮。
 */
@Composable
internal fun FlatCircleIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    enabled: Boolean = true,
    contentDescription: String? = null,
    palette: FlatChatPalette = rememberFlatChatPalette(),
    content: @Composable BoxScope.() -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics { this.contentDescription = contentDescription }
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .shadow(
                elevation = if (palette.isDark) 2.dp else 4.dp,
                shape = CircleShape,
                ambientColor = palette.shadowColor,
                spotColor = palette.shadowColor,
            )
            .clip(CircleShape)
            .background(palette.surfaceElevated, CircleShape)
            .border(0.5.dp, palette.borderSubtle, CircleShape)
            .then(semanticsModifier)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/**
 * 极简顶栏背景容器：默认无壁纸时为纯色不透明无缝顶栏（无黑线、长截屏零重影），启用自定义背景时透出底层壁纸。
 */
@Composable
internal fun FlatTopBarContainer(
    modifier: Modifier = Modifier,
    palette: FlatChatPalette = rememberFlatChatPalette(),
    content: @Composable BoxScope.() -> Unit,
) {
    val bgType = LocalAppearanceSettings.current.chatBackground.type
    val bgModifier = when (bgType) {
        ChatBackgroundType.NONE -> Modifier.background(palette.pageBackground)
        ChatBackgroundType.PRESET_GRADIENT -> Modifier
        ChatBackgroundType.CUSTOM_IMAGE -> {
            val topTint = if (palette.isDark) Color.Black else Color(0xFFF8F9FC)
            Modifier.background(
                Brush.verticalGradient(
                    0f to topTint.copy(alpha = 0.36f),
                    1f to Color.Transparent,
                ),
            )
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(bgModifier),
        content = content,
    )
}

/**
 * 极简扁平悬浮输入胶囊容器修饰符：大圆角（26dp）+ 轻阴影 + 细描边。
 */
internal fun Modifier.flatInputContainer(
    palette: FlatChatPalette,
    borderColor: Color = palette.borderSubtle,
    borderWidth: Dp = 0.75.dp,
    cornerRadius: Dp = 26.dp,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .shadow(
            elevation = if (palette.isDark) 3.dp else 6.dp,
            shape = shape,
            ambientColor = palette.shadowColor,
            spotColor = palette.shadowColor,
        )
        .clip(shape)
        .background(palette.surfaceElevated, shape)
        .border(borderWidth, borderColor, shape)
}

/**
 * 悬浮回底按钮（极简扁平样式）。
 */
@Composable
internal fun FlatScrollToBottomButton(
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    palette: FlatChatPalette = rememberFlatChatPalette(),
    icon: @Composable BoxScope.() -> Unit,
) {
    FlatCircleIconButton(
        onClick = onClick,
        size = 40.dp,
        contentDescription = contentDescription,
        palette = palette,
        modifier = modifier,
        content = icon,
    )
}
