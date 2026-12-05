package io.github.mangi.eta.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.eta.R
import io.github.mangi.eta.data.model.AppearanceAccentColor
import io.github.mangi.eta.data.model.AppearancePaletteStyle
import io.github.mangi.eta.data.model.AppearanceSettings
import io.github.mangi.eta.data.model.AppearanceThemeMode
import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatBackgroundType
import io.github.mangi.eta.data.repository.AppearanceSettingsRepository
import io.github.mangi.eta.ui.app.LocalAppearanceSettings
import io.github.mangi.eta.ui.components.ScaffoldPage
import io.github.mangi.eta.ui.components.chat.shell.ChatBackgroundStorage
import io.github.mangi.eta.ui.components.currentGlassOverlayBackdrop
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.preference.SwitchPreference

@Composable
internal fun AppearanceSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val appearance = LocalAppearanceSettings.current
    val coroutineScope = rememberCoroutineScope()

    fun update(transform: (AppearanceSettings) -> AppearanceSettings) {
        coroutineScope.launch {
            AppearanceSettingsRepository.update(transform)
        }
    }

    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val importedPath = ChatBackgroundStorage.importWallpaper(context, uri)
                if (!importedPath.isNullOrBlank()) {
                    AppearanceSettingsRepository.update { current ->
                        val switchingIntoImage = current.chatBackground.type != ChatBackgroundType.CUSTOM_IMAGE
                        current.copy(
                            chatBackground = current.chatBackground.copy(
                                type = ChatBackgroundType.CUSTOM_IMAGE,
                                customImagePath = importedPath,
                                // 单张导入会清理目录内其它文件，池里只保留这一张，避免悬空路径
                                imagePool = listOf(importedPath),
                                randomEnabled = false,
                                blurDp = if (switchingIntoImage) 6f else current.chatBackground.blurDp,
                                dimAlpha = if (switchingIntoImage) 0.22f else current.chatBackground.dimAlpha,
                                surfaceStyle = if (switchingIntoImage) {
                                    io.github.mangi.eta.data.model.ChatMessageSurfaceStyle.TRANSLUCENT_CARD
                                } else {
                                    current.chatBackground.surfaceStyle
                                },
                                cardAlpha = if (switchingIntoImage) 0.82f else current.chatBackground.cardAlpha,
                            ),
                        )
                    }
                }
            }
        }
    }

    // 批量导入：一次挑多张，全部落盘进「随机壁纸池」，并自动打开随机轮换
    val poolPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20),
    ) { uris ->
        if (uris.isNotEmpty()) {
            coroutineScope.launch {
                val imported = uris.mapNotNull { uri ->
                    ChatBackgroundStorage.addWallpaperToPool(context, uri)
                }
                if (imported.isNotEmpty()) {
                    AppearanceSettingsRepository.update { current ->
                        val bg = current.chatBackground
                        val merged = (bg.imagePool + imported)
                            .distinct()
                            .takeLast(ChatBackgroundStorage.MAX_POOL_SIZE)
                        val switchingIntoImage = bg.type != ChatBackgroundType.CUSTOM_IMAGE
                        current.copy(
                            chatBackground = bg.copy(
                                type = ChatBackgroundType.CUSTOM_IMAGE,
                                imagePool = merged,
                                customImagePath = imported.first(),
                                randomEnabled = true,
                                blurDp = if (switchingIntoImage) 6f else bg.blurDp,
                                dimAlpha = if (switchingIntoImage) 0.22f else bg.dimAlpha,
                                surfaceStyle = if (switchingIntoImage) {
                                    io.github.mangi.eta.data.model.ChatMessageSurfaceStyle.TRANSLUCENT_CARD
                                } else {
                                    bg.surfaceStyle
                                },
                                cardAlpha = if (switchingIntoImage) 0.82f else bg.cardAlpha,
                                rerollNonce = bg.rerollNonce + 1,
                            ),
                        )
                    }
                }
            }
        }
    }

    val themeModes = AppearanceThemeMode.entries
    val themeModeLabels = listOf(
        stringResource(R.string.appearance_theme_system),
        stringResource(R.string.appearance_theme_light),
        stringResource(R.string.appearance_theme_dark),
    )
    val paletteStyles = AppearancePaletteStyle.entries
    val paletteLabels = listOf(
        stringResource(R.string.appearance_palette_tonal_spot),
        stringResource(R.string.appearance_palette_neutral),
        stringResource(R.string.appearance_palette_vibrant),
        stringResource(R.string.appearance_palette_expressive),
        stringResource(R.string.appearance_palette_rainbow),
        stringResource(R.string.appearance_palette_fruit_salad),
        stringResource(R.string.appearance_palette_monochrome),
        stringResource(R.string.appearance_palette_fidelity),
        stringResource(R.string.appearance_palette_content),
        stringResource(R.string.appearance_palette_cmf),
    )
    val accentColors = AppearanceAccentColor.entries
    val accentLabels = listOf(
        stringResource(R.string.appearance_accent_system),
        stringResource(R.string.appearance_accent_blue),
        stringResource(R.string.appearance_accent_purple),
        stringResource(R.string.appearance_accent_pink),
        stringResource(R.string.appearance_accent_red),
        stringResource(R.string.appearance_accent_orange),
        stringResource(R.string.appearance_accent_yellow),
        stringResource(R.string.appearance_accent_green),
        stringResource(R.string.appearance_accent_teal),
    )

    ScaffoldPage(
        title = stringResource(R.string.appearance_title),
        onBack = onBack,
    ) {
        item(key = "appearance_color") {
            val backdrop = currentGlassOverlayBackdrop()
            SmallTitle(text = stringResource(R.string.appearance_group_color))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                GlassDropdownPreference(
                    title = stringResource(R.string.appearance_theme_mode),
                    items = themeModeLabels,
                    selectedIndex = appearance.themeMode.ordinal,
                    backdrop = backdrop,
                    onSelectedIndexChange = { index ->
                        themeModes.getOrNull(index)?.let { mode ->
                            update { current -> current.copy(themeMode = mode) }
                        }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_monet),
                    checked = appearance.monetEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(monetEnabled = enabled) }
                    },
                )
                AnimatedVisibility(
                    visible = appearance.monetEnabled,
                    enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                    exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                ) {
                    Column {
                        GlassDropdownPreference(
                            title = stringResource(R.string.appearance_palette_style),
                            items = paletteLabels,
                            selectedIndex = appearance.paletteStyle.ordinal,
                            backdrop = backdrop,
                            onSelectedIndexChange = { index ->
                                paletteStyles.getOrNull(index)?.let { style ->
                                    update { current -> current.copy(paletteStyle = style) }
                                }
                            },
                        )
                        GlassDropdownPreference(
                            title = stringResource(R.string.appearance_accent_color),
                            items = accentLabels,
                            selectedIndex = appearance.accentColor.ordinal,
                            backdrop = backdrop,
                            onSelectedIndexChange = { index ->
                                accentColors.getOrNull(index)?.let { accent ->
                                    update { current -> current.copy(accentColor = accent) }
                                }
                            },
                        )
                        SwitchPreference(
                            title = stringResource(R.string.appearance_pure_black),
                            checked = appearance.pureBlackEnabled,
                            onCheckedChange = { enabled ->
                                update { current -> current.copy(pureBlackEnabled = enabled) }
                            },
                        )
                    }
                }
            }
        }

        item(key = "appearance_chat_background") {
            ChatBackgroundSettingsSection(
                settings = appearance.chatBackground,
                onUpdate = { transformBg ->
                    update { current ->
                        current.copy(chatBackground = transformBg(current.chatBackground))
                    }
                },
                onPickCustomWallpaper = {
                    wallpaperPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onAddPoolWallpapers = {
                    poolPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onDeleteWallpaper = { path ->
                    coroutineScope.launch {
                        ChatBackgroundStorage.deleteWallpaper(context, path)
                        AppearanceSettingsRepository.update { current ->
                            val bg = current.chatBackground
                            val nextPool = bg.imagePool.filter { it != path }
                            val nextCurrent = if (bg.customImagePath == path) {
                                nextPool.lastOrNull()
                            } else {
                                bg.customImagePath
                            }
                            current.copy(
                                chatBackground = bg.copy(
                                    imagePool = nextPool,
                                    customImagePath = nextCurrent,
                                    type = if (nextPool.isEmpty() && nextCurrent == null) {
                                        ChatBackgroundType.NONE
                                    } else {
                                        bg.type
                                    },
                                    randomEnabled = bg.randomEnabled && nextPool.isNotEmpty(),
                                ),
                            )
                        }
                    }
                },
                onResetDefault = {
                    coroutineScope.launch {
                        ChatBackgroundStorage.clearCustomWallpaper(context)
                        AppearanceSettingsRepository.update { current ->
                            current.copy(chatBackground = ChatBackgroundSettings())
                        }
                    }
                },
            )
        }

        item(key = "appearance_interface") {
            SmallTitle(text = stringResource(R.string.appearance_group_interface))
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp),
            ) {
                SwitchPreference(
                    title = stringResource(R.string.appearance_swipe_dismiss),
                    checked = appearance.swipeDismissEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(swipeDismissEnabled = enabled) }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_predictive_back),
                    checked = appearance.predictiveBackEnabled,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(predictiveBackEnabled = enabled) }
                    },
                )
                SwitchPreference(
                    title = stringResource(R.string.appearance_show_message_timestamp),
                    summary = stringResource(R.string.appearance_show_message_timestamp_summary),
                    checked = appearance.showMessageTimestamp,
                    onCheckedChange = { enabled ->
                        update { current -> current.copy(showMessageTimestamp = enabled) }
                    },
                )
                if (isRuntimeShaderSupported()) {
                    SwitchPreference(
                        title = stringResource(R.string.appearance_progressive_blur),
                        summary = stringResource(R.string.appearance_progressive_blur_summary),
                        checked = appearance.progressiveBlurEnabled,
                        onCheckedChange = { enabled ->
                            update { current -> current.copy(progressiveBlurEnabled = enabled) }
                        },
                    )
                }
            }
        }
    }
}
