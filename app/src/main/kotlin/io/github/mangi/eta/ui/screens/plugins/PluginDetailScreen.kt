package io.github.mangi.eta.ui.screens.plugins

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.model.PluginSurface
import io.github.mangi.eta.ui.components.DialogActions
import io.github.mangi.eta.ui.components.StatusError
import io.github.mangi.eta.ui.components.StatusWarning
import io.github.mangi.eta.ui.components.chat.shell.rememberFlatChatPalette
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import io.github.mangi.eta.ui.screens.settings.FlatSettingsGroupCard
import io.github.mangi.eta.ui.screens.settings.FlatSettingsSectionHeader
import io.github.mangi.eta.ui.screens.settings.FlatSettingsTopBar
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PluginDetailScreen(
    record: InstalledPluginRecord?,
    storageBytes: Long,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onToggleSurface: (PluginSurface, Boolean) -> Unit,
    onOpenPanel: (String) -> Unit,
    onAskAiFixPlugin: (InstalledPluginRecord) -> Unit,
    onUninstall: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = rememberFlatChatPalette()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (record == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(palette.pageBackground),
        ) {
            FlatSettingsTopBar(title = "插件详情", onBack = onBack)
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "插件不存在或已被卸载",
                    style = MiuixTheme.textStyles.body1,
                    color = palette.textSecondary,
                )
            }
        }
        return
    }

    GlassDialog(
        show = showDeleteConfirm,
        backdrop = currentGlassOverlayBackdrop(),
        title = "卸载「${record.manifest.name}」",
        summary = "将同时删除该插件的所有本地配置与私有数据，此操作不可撤销。",
        onDismissRequest = { showDeleteConfirm = false },
    ) {
        DialogActions(
            confirmText = "卸载",
            destructive = true,
            onCancel = { showDeleteConfirm = false },
            onConfirm = {
                showDeleteConfirm = false
                onUninstall()
            },
        )
    }

    val navInsets = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.pageBackground),
    ) {
        FlatSettingsTopBar(title = record.manifest.name, onBack = onBack)

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(navInsets),
            contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "header-card") {
                FlatSettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(palette.surfaceMuted, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Extension,
                                    contentDescription = null,
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = record.manifest.name,
                                    style = MiuixTheme.textStyles.title3.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                                    color = palette.textPrimary,
                                )
                                Text(
                                    text = "v${record.manifest.version} · ${record.manifest.author} · ${record.source}",
                                    style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                                    color = palette.textSecondary,
                                )
                            }
                            Switch(
                                checked = record.enabled && !record.circuitBroken,
                                onCheckedChange = onToggleEnabled,
                            )
                        }

                        if (record.manifest.description.isNotBlank()) {
                            Text(
                                text = record.manifest.description,
                                style = MiuixTheme.textStyles.body2.copy(fontSize = 13.5.sp),
                                color = palette.textPrimary,
                            )
                        }

                        Text(
                            text = "标识：${record.manifest.id}",
                            style = MiuixTheme.textStyles.footnote1.copy(fontSize = 11.5.sp),
                            color = palette.textSecondary,
                        )
                    }
                }
            }

            if (record.circuitBroken || !record.lastError.isNullOrBlank()) {
                item(key = "error-card") {
                    FlatSettingsSectionHeader("运行异常")
                    FlatSettingsGroupCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = StatusError,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = if (record.circuitBroken) "插件连续异常已自动熔断" else "最近一次执行错误",
                                    style = MiuixTheme.textStyles.body2.copy(fontWeight = FontWeight.SemiBold),
                                    color = StatusError,
                                )
                            }
                            Text(
                                text = record.lastError.orEmpty(),
                                style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.5.sp),
                                color = palette.textPrimary,
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(palette.accentBackground, RoundedCornerShape(14.dp))
                                    .clickable { onAskAiFixPlugin(record) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "让 Eta 帮我修复",
                                    style = MiuixTheme.textStyles.button.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                                    color = palette.accentForeground,
                                )
                            }
                        }
                    }
                }
            }

            if (record.manifest.contributes.panels.isNotEmpty()) {
                item(key = "panels-section") {
                    FlatSettingsSectionHeader("原生面板")
                    FlatSettingsGroupCard {
                        record.manifest.contributes.panels.forEachIndexed { idx, panel ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenPanel(panel.id) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Dashboard,
                                    contentDescription = null,
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(
                                    text = panel.title,
                                    style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp),
                                    color = palette.textPrimary,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (idx < record.manifest.contributes.panels.lastIndex) {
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

            if (record.registeredTools.isNotEmpty()) {
                item(key = "tools-section") {
                    FlatSettingsSectionHeader("向 AI 提供的工具 (${record.registeredTools.size})")
                    FlatSettingsGroupCard {
                        record.registeredTools.forEachIndexed { idx, tool ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Build,
                                    contentDescription = null,
                                    tint = palette.textSecondary,
                                    modifier = Modifier.size(17.dp).padding(top = 2.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = tool.name,
                                        style = MiuixTheme.textStyles.body2.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                        color = palette.textPrimary,
                                    )
                                    Text(
                                        text = tool.description,
                                        style = MiuixTheme.textStyles.footnote1.copy(fontSize = 12.sp),
                                        color = palette.textSecondary,
                                    )
                                }
                            }
                            if (idx < record.registeredTools.lastIndex) {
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

            item(key = "permissions-section") {
                FlatSettingsSectionHeader("权限与存储")
                FlatSettingsGroupCard {
                    if (record.manifest.permissions.isEmpty()) {
                        Text(
                            text = "该插件未申请任何额外敏感权限",
                            style = MiuixTheme.textStyles.body2,
                            color = palette.textSecondary,
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        record.manifest.permissions.forEachIndexed { idx, perm ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Shield,
                                    contentDescription = null,
                                    tint = if (perm.isSensitive) StatusWarning else palette.textSecondary,
                                    modifier = Modifier.size(17.dp).padding(top = 2.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = perm.label,
                                        style = MiuixTheme.textStyles.body2.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                        color = if (perm.isSensitive) StatusWarning else palette.textPrimary,
                                    )
                                    Text(
                                        text = perm.description,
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
                        }
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "本地存储已占用",
                            style = MiuixTheme.textStyles.body2.copy(fontSize = 13.5.sp),
                            color = palette.textSecondary,
                        )
                        Text(
                            text = "${(storageBytes / 1024f).let { String.format("%.1f", it) }} KB / 256 KB",
                            style = MiuixTheme.textStyles.body2.copy(fontSize = 13.5.sp),
                            color = palette.textPrimary,
                        )
                    }
                }
            }

            item(key = "surfaces-section") {
                FlatSettingsSectionHeader("界面位置开关")
                val visibleSurfaces = listOf(PluginSurface.PANELS, PluginSurface.MESSAGE_ACTIONS)
                FlatSettingsGroupCard {
                    visibleSurfaces.forEachIndexed { idx, surface ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = surface.label,
                                style = MiuixTheme.textStyles.body2.copy(fontSize = 14.sp),
                                color = palette.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = surface.key !in record.disabledSurfaces,
                                onCheckedChange = { checked -> onToggleSurface(surface, checked) },
                            )
                        }
                        if (idx < visibleSurfaces.lastIndex) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = palette.borderSubtle,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }
                }
            }

            item(key = "danger-section") {
                FlatSettingsSectionHeader("管理")
                FlatSettingsGroupCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDeleteConfirm = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = StatusError,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "卸载插件",
                            style = MiuixTheme.textStyles.body1.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                            color = StatusError,
                        )
                    }
                }
            }
        }
    }
}
