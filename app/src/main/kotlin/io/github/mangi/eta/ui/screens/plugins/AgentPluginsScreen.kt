package io.github.mangi.eta.ui.screens.plugins

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.chat.shell.FlatCircleIconButton
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.components.plugin.PluginInstallConfirmCard
import io.github.mangi.eta.ui.screens.settings.FlatSettingsGroupCard
import io.github.mangi.eta.ui.screens.settings.FlatSettingsSectionHeader
import io.github.mangi.eta.ui.screens.settings.FlatSettingsTopBar
import io.github.mangi.eta.ui.state.AgentPluginsUiState
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentPluginsScreen(
    state: AgentPluginsUiState,
    onBack: () -> Unit,
    onImportArchive: (String) -> Unit,
    onConfirmPending: (String) -> Unit,
    onDismissPending: (String) -> Unit,
    onTogglePlugin: (String, Boolean) -> Unit,
    onOpenDetail: (String) -> Unit,
    onAskAiBuildPlugin: () -> Unit,
    onDismissNotice: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    var showGuideDialog by remember { mutableStateOf(false) }
    var retainedNotice by remember { mutableStateOf(state.notice) }
    if (state.notice != null) retainedNotice = state.notice

    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportArchive(uri.toString())
    }
    val launchPicker = {
        zipPicker.launch(
            arrayOf(
                "application/zip",
                "application/x-zip-compressed",
                "application/octet-stream",
                "*/*",
            ),
        )
    }

    val activeNotice = state.notice ?: retainedNotice
    GlassDialog(
        show = state.notice != null,
        backdrop = currentGlassOverlayBackdrop(),
        title = activeNotice?.title,
        summary = activeNotice?.message,
        onDismissRequest = onDismissNotice,
        onDismissFinished = { if (state.notice == null) retainedNotice = null },
    ) {
        GlassDialogButton(
            onClick = onDismissNotice,
            role = if (activeNotice?.isError == true) GlassDialogButtonRole.Normal else GlassDialogButtonRole.Primary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = "知道了", style = MiuixTheme.textStyles.button)
        }
    }

    GlassDialog(
        show = showGuideDialog,
        backdrop = currentGlassOverlayBackdrop(),
        title = "插件使用说明",
        summary = "1. 怎么获得：可导入 .etaplugin / .zip 包，或直接让 Eta 按你的描述现场写并安装。\n\n" +
            "2. 支持范围：小工具、接口查询、原生面板、消息操作、连接本机/局域网小服务，以及将轻量 dsh-Go / Operit 插件交给 Eta 自动适配。\n\n" +
            "3. 目前不支持：需要常驻后台或自带反代/多账号池的重型 Node.js 插件；依赖电脑端软件环境或内嵌完整网页的插件。\n\n" +
            "4. 隐私与功耗：插件平时不常驻后台，联网或敏感权限在安装前会明确列出由你确认。",
        onDismissRequest = { showGuideDialog = false },
    ) {
        GlassDialogButton(
            onClick = { showGuideDialog = false },
            role = GlassDialogButtonRole.Primary,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = "知道了", style = MiuixTheme.textStyles.button)
        }
    }

    val navInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.pageBackground),
    ) {
        FlatSettingsTopBar(
            title = "插件",
            onBack = onBack,
            trailingButton = {
                FlatCircleIconButton(
                    onClick = { showGuideDialog = true },
                    enabled = true,
                    size = 38.dp,
                    contentDescription = "插件说明",
                    palette = palette,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                        contentDescription = "插件说明",
                        modifier = Modifier.size(20.dp),
                        tint = palette.textPrimary,
                    )
                }
            },
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(navInsets),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.pendingInstalls.isNotEmpty()) {
                item(key = "pending-header") {
                    FlatSettingsSectionHeader("待确认安装")
                }
                itemsIndexed(
                    items = state.pendingInstalls,
                    key = { _, item -> "pending-${item.stagingId}" },
                ) { _, item ->
                    PluginInstallConfirmCard(
                        pending = item,
                        busy = state.isImporting,
                        onConfirm = { onConfirmPending(item.stagingId) },
                        onDismiss = { onDismissPending(item.stagingId) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            item(key = "actions-card") {
                FlatSettingsSectionHeader("获取插件")
                FlatSettingsGroupCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !state.isImporting, onClick = launchPicker)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(palette.surfaceMuted, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderZip,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (state.isImporting) "正在校验并导入…" else "导入本地插件包",
                                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                                color = palette.textPrimary,
                            )
                            Text(
                                text = "支持 .etaplugin 或标准 .zip 压缩包",
                                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                                color = palette.textSecondary,
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = palette.borderSubtle,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onAskAiBuildPlugin)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(palette.surfaceMuted, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "让 Eta 帮我新建 / 移植插件",
                                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                                color = palette.textPrimary,
                            )
                            Text(
                                text = "直接描述想法，或发送 dsh-Go / Operit 插件包让 AI 自动适配",
                                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                                color = palette.textSecondary,
                            )
                        }
                    }
                }
            }

            item(key = "installed-header") {
                FlatSettingsSectionHeader(
                    if (state.plugins.isEmpty()) "已安装" else "已安装 (${state.plugins.size})",
                )
            }

            if (state.plugins.isEmpty()) {
                item(key = "empty-plugins") {
                    FlatSettingsGroupCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 22.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "还没有安装插件",
                                style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                                color = palette.textPrimary,
                            )
                            Text(
                                text = "插件代码在轻量 QuickJS 沙箱按需执行，平时不常驻后台。你可以导入 .etaplugin，或直接让 Eta 现场写一个。",
                                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                                color = palette.textSecondary,
                            )
                            Row(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showGuideDialog = true }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "查看插件说明与支持范围",
                                    style = MiuixTheme.textStyles.footnote1.copy(
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MiuixTheme.colorScheme.primary,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    }
                }
            } else {
                item(key = "installed-card") {
                    FlatSettingsGroupCard {
                        state.plugins.forEachIndexed { idx, record ->
                            key(record.manifest.id) {
                                InstalledPluginRow(
                                    record = record,
                                    busy = state.busyPluginId == record.manifest.id,
                                    onClick = { onOpenDetail(record.manifest.id) },
                                    onToggle = { enabled -> onTogglePlugin(record.manifest.id, enabled) },
                                )
                                if (idx < state.plugins.lastIndex) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = palette.borderSubtle,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InstalledPluginRow(
    record: InstalledPluginRecord,
    busy: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val palette = rememberFlatChatPalette()
    val hasError = record.circuitBroken
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(
                    if (hasError) StatusError.copy(alpha = 0.14f) else palette.surfaceMuted,
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (hasError) Icons.Rounded.ErrorOutline else Icons.Rounded.Extension,
                contentDescription = null,
                tint = if (hasError) StatusError else palette.textPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = record.manifest.name,
                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "v${record.manifest.version}",
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                    color = palette.textSecondary,
                )
            }
            if (record.manifest.description.isNotBlank()) {
                Text(
                    text = record.manifest.description,
                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (record.registeredTools.isNotEmpty()) {
                    MiniTag("工具·${record.registeredTools.size}")
                }
                if (record.manifest.contributes.panels.isNotEmpty()) {
                    MiniTag("面板·${record.manifest.contributes.panels.size}")
                }
                if (hasError) {
                    MiniTag("已熔断", isError = true)
                }
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = record.enabled && !record.circuitBroken,
            enabled = !busy,
            onCheckedChange = onToggle,
        )
    }
}

@Composable
private fun MiniTag(
    text: String,
    isError: Boolean = false,
) {
    val palette = rememberFlatChatPalette()
    val bg = if (isError) StatusError.copy(alpha = 0.14f) else palette.surfaceMuted
    val fg = if (isError) StatusError else palette.textSecondary
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 10.5.sp),
            color = fg,
        )
    }
}
