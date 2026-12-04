package io.github.mangi.eta.ui.components.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.R
import io.github.mangi.eta.ui.components.chat.shell.FlatCircleIconButton
import io.github.mangi.eta.ui.components.chat.shell.FlatChatPalette
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 侧栏导航入口：图标 + 标题 + 可选右侧浅灰计数/说明。
 */
internal data class FlatPaneNavEntry(
    val icon: ImageVector,
    val title: String,
    val trailing: String? = null,
    val onClick: () -> Unit,
)

/**
 * 侧栏顶部：默认是「品牌标题 + 搜索按钮」，激活搜索后整行换成搜索胶囊。
 *
 * 两种形态共享同一行高度与左右留白，切换时不会跳位；
 * 搜索态不显示标题，是为了把宽度全部让给输入框（长历史标题检索是主要用途）。
 */
@Composable
internal fun FlatPaneHeader(
    query: String,
    isSearching: Boolean,
    onSearchActiveChange: (Boolean) -> Unit,
    onSearchChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val safeInsets = WindowInsets.safeDrawing.only(
        WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(safeInsets)
            .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isSearching) {
            SearchField(
                query = query,
                palette = palette,
                onSearchChange = onSearchChange,
                onClose = {
                    onSearchChange("")
                    onSearchActiveChange(false)
                },
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                text = stringResource(R.string.flat_pane_brand_title),
                style = MiuixTheme.textStyles.title1.copy(
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            FlatCircleIconButton(
                onClick = { onSearchActiveChange(true) },
                size = 38.dp,
                contentDescription = stringResource(R.string.flat_pane_search_open),
                palette = palette,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = palette.textPrimary,
                )
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    palette: FlatChatPalette,
    onSearchChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hint = stringResource(R.string.flat_pane_search_hint)
    Row(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(palette.surfaceMuted, CircleShape)
            .border(0.5.dp, palette.borderSubtle, CircleShape)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = palette.textSecondary,
        )
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = hint,
                    style = MiuixTheme.textStyles.body2.copy(fontSize = 14.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onSearchChange,
                singleLine = true,
                textStyle = MiuixTheme.textStyles.body2.copy(
                    fontSize = 14.sp,
                    color = palette.textPrimary,
                ),
                cursorBrush = SolidColor(MiuixTheme.colorScheme.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = palette.textSecondary,
            )
        }
    }
}

/**
 * 侧栏导航分区：无外框卡片，纯粹靠行高与圆角选中态分隔，视觉噪音最低。
 */
@Composable
internal fun FlatPaneNavSection(
    entries: List<FlatPaneNavEntry>,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        entries.forEach { entry ->
            val interaction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = entry.onClick,
                    )
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = palette.textPrimary,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = entry.title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                val trailing = entry.trailing
                if (!trailing.isNullOrBlank()) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = trailing,
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                        color = palette.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * 历史会话行（极简）。
 *
 * 选中态铺一层柔和浅底胶囊，而不是加竖条或描边；置顶与运行中只用一个极小的
 * 角标/圆点提示，保证扫视时不会被装饰元素抢走注意力。
 */
@Composable
internal fun FlatConversationRow(
    title: String,
    subtitle: String?,
    statusText: String?,
    selected: Boolean,
    isPinned: Boolean,
    isActiveRun: Boolean,
    characterAvatar: (@Composable () -> Unit)?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val rowShape = RoundedCornerShape(14.dp)
    val hasMeta = !subtitle.isNullOrBlank() || !statusText.isNullOrBlank()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .heightIn(min = 52.dp)
            .clip(rowShape)
            .then(
                if (selected) {
                    Modifier.background(palette.surfaceMuted, rowShape)
                } else {
                    Modifier
                },
            )
            .combinedLongClick(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (characterAvatar != null) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                characterAvatar()
            }
            Spacer(modifier = Modifier.width(10.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 14.5.sp),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isActiveRun) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MiuixTheme.colorScheme.primary, CircleShape),
                    )
                }
                if (isPinned && !selected) {
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = null,
                        modifier = Modifier.size(11.dp),
                        tint = palette.textSecondary.copy(alpha = 0.65f),
                    )
                }
            }
            if (hasMeta) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val meta = subtitle?.takeIf { it.isNotBlank() }
                        ?: statusText.orEmpty()
                    Text(
                        text = meta,
                        style = MiuixTheme.textStyles.footnote2.copy(fontSize = 12.sp),
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val extra = statusText?.takeIf { it.isNotBlank() && it != meta }
                    if (extra != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = extra,
                            style = MiuixTheme.textStyles.footnote2.copy(fontSize = 11.5.sp),
                            color = palette.textSecondary.copy(alpha = 0.8f),
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (selected) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onMoreClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = palette.textSecondary,
                )
            }
        }
    }
}

/**
 * 单击 + 长按共存：`combinedClickable` 需要 ExperimentalFoundationApi，
 * 这里用基础手势检测实现，避免在调用点散落 opt-in 注解。
 */
private fun Modifier.combinedLongClick(
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier = this.pointerInput(onClick, onLongClick) {
    detectTapGestures(
        onTap = { onClick() },
        onLongPress = { onLongClick() },
    )
}

/**
 * 底部悬浮操作栏：左侧「新对话」主胶囊，右侧权限与设置两个圆形按钮。
 */
@Composable
internal fun FlatPaneBottomBar(
    hasPermissionAttention: Boolean,
    onNewConversation: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    val navInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(navInsets)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 46.dp)
                .clip(CircleShape)
                .background(MiuixTheme.colorScheme.primary, CircleShape)
                .clickable(onClick = onNewConversation)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = Color.White,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.flat_pane_new_chat),
                style = MiuixTheme.textStyles.button.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = Color.White,
                maxLines = 1,
            )
        }

        FlatCircleIconButton(
            onClick = onOpenPermissions,
            size = 42.dp,
            palette = palette,
            modifier = Modifier.size(42.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Security,
                contentDescription = null,
                modifier = Modifier.size(19.dp),
                tint = palette.textPrimary,
            )
            if (hasPermissionAttention) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 8.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MiuixTheme.colorScheme.error, CircleShape),
                )
            }
        }

        FlatCircleIconButton(
            onClick = onOpenSettings,
            size = 42.dp,
            palette = palette,
            modifier = Modifier.size(42.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = null,
                modifier = Modifier.size(19.dp),
                tint = palette.textPrimary,
            )
        }
    }
}
