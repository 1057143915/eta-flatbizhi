package io.github.mangi.eta.data.model

import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

const val MIN_INTERFACE_SCALE = 0.75f
const val MAX_INTERFACE_SCALE = 1.20f
const val DEFAULT_INTERFACE_SCALE = 1.0f

@Serializable
enum class ChatBackgroundType(val persistedValue: String) {
    NONE("none"),
    PRESET_GRADIENT("preset_gradient"),
    CUSTOM_IMAGE("custom_image");

    companion object {
        fun fromPersistedValue(value: String?): ChatBackgroundType =
            entries.firstOrNull { it.persistedValue == value } ?: NONE
    }
}

/**
 * 随机壁纸的换图时机已拆成独立开关，见 [ChatBackgroundSettings]：
 * - changeOnEntry：每次进入聊天页换一张；
 * - changeOnTimer：按 timerSeconds 定时换；
 * - changeOnDoubleTap：双击聊天页空白处换一张。
 */
@Serializable
enum class ChatMessageSurfaceStyle(val persistedValue: String) {
    TRANSPARENT("transparent"),
    SOLID_CARD("solid_card"),
    TRANSLUCENT_CARD("translucent_card");

    companion object {
        fun fromPersistedValue(value: String?): ChatMessageSurfaceStyle =
            entries.firstOrNull { it.persistedValue == value } ?: SOLID_CARD
    }
}

@Serializable
data class ChatBackgroundSettings(
    val type: ChatBackgroundType = ChatBackgroundType.NONE,
    val presetId: String = "mist_blue",
    val customImagePath: String? = null,
    val blurDp: Float = 0f,
    val dimAlpha: Float = 0.16f,
    val surfaceStyle: ChatMessageSurfaceStyle = ChatMessageSurfaceStyle.SOLID_CARD,
    val cardAlpha: Float = 0.92f,
    /** 手动导入到应用私有目录的壁纸（单张补充，和壁纸文件夹一起参与随机）。 */
    val imagePool: List<String> = emptyList(),
    /** 壁纸文件夹绝对路径：该目录下所有图片都作为候选，直接读原图、不拷贝。 */
    val wallpaperFolder: String? = null,
    /** 扫描壁纸文件夹时是否递归子目录。 */
    val folderRecursive: Boolean = true,
    /** 收藏的图片绝对路径；配合 favoritesOnly 使用。 */
    val favorites: List<String> = emptyList(),
    /** 只轮换收藏：开启后池子只取 [favorites]。 */
    val favoritesOnly: Boolean = false,
    /** 每次进入聊天页换一张。 */
    val changeOnEntry: Boolean = true,
    /** 定时换：每次 [timerSeconds] 秒换一张。 */
    val changeOnTimer: Boolean = true,
    /** 定时换的间隔秒数（1–600）。 */
    val timerSeconds: Int = 10,
    /** 双击聊天页空白处换一张。 */
    val changeOnDoubleTap: Boolean = true,
    /** 随机开关：关闭时固定使用 [customImagePath]。 */
    val randomEnabled: Boolean = false,
    /** 手动换一张 / 双击换图的计数，变化即代表要求重新抽一张。 */
    val rerollNonce: Int = 0,
) {
    /** 是否有任何可用壁纸来源（文件夹或手动导入）。 */
    fun hasAnyWallpaper(): Boolean =
        !wallpaperFolder.isNullOrBlank() || imagePool.any { it.isNotBlank() } || !customImagePath.isNullOrBlank()

    /** 非文件夹来源的候选（手动导入 + 当前单张），去重并保持顺序。 */
    fun manualWallpaperPool(): List<String> {
        val merged = ArrayList<String>(imagePool.size + 1)
        imagePool.forEach { path ->
            val normalized = path.trim()
            if (normalized.isNotEmpty() && normalized !in merged) merged += normalized
        }
        val current = customImagePath?.trim().orEmpty()
        if (current.isNotEmpty() && current !in merged) merged += current
        return merged
    }

    /** 定时换的间隔（毫秒），1–600 秒。 */
    fun timerIntervalMillis(): Long = timerSeconds.coerceIn(1, 600).toLong() * 1_000L
}

@Serializable
enum class ChatChromeStyle(val persistedValue: String) {
    FLAT_MINIMAL("flat_minimal"),
    LIQUID_GLASS("liquid_glass");

    companion object {
        fun fromPersistedValue(value: String?): ChatChromeStyle =
            entries.firstOrNull { it.persistedValue == value } ?: FLAT_MINIMAL
    }
}

@Serializable
enum class StartupConversationMode(val persistedValue: String) {
    LAST_CONVERSATION("last_conversation"),
    NEW_CONVERSATION("new_conversation");

    companion object {
        fun fromPersistedValue(value: String?): StartupConversationMode =
            entries.firstOrNull { it.persistedValue == value } ?: LAST_CONVERSATION
    }
}

@Serializable
enum class EmptyStateSuggestionMode(val persistedValue: String) {
    SMART("smart"),
    CUSTOM("custom"),
    HIDDEN("hidden");

    companion object {
        fun fromPersistedValue(value: String?): EmptyStateSuggestionMode =
            entries.firstOrNull { it.persistedValue == value } ?: SMART
    }
}

@Serializable
data class CustomQuickPrompt(
    val id: String,
    val title: String,
    val prompt: String,
    val sendImmediately: Boolean = false,
)

@Serializable
data class AppearanceSettings(
    val themeMode: AppearanceThemeMode = AppearanceThemeMode.SYSTEM,
    val monetEnabled: Boolean = false,
    val paletteStyle: AppearancePaletteStyle = AppearancePaletteStyle.TONAL_SPOT,
    val accentColor: AppearanceAccentColor = AppearanceAccentColor.SYSTEM,
    val pureBlackEnabled: Boolean = false,
    val progressiveBlurEnabled: Boolean = true,
    val swipeDismissEnabled: Boolean = true,
    val predictiveBackEnabled: Boolean = true,
    val showMessageTimestamp: Boolean = false,
    val enterToSendEnabled: Boolean = false,
    val interfaceScale: Float = DEFAULT_INTERFACE_SCALE,
    val chatChromeStyle: ChatChromeStyle = ChatChromeStyle.FLAT_MINIMAL,
    val chatBackground: ChatBackgroundSettings = ChatBackgroundSettings(),
    val startupConversationMode: StartupConversationMode = StartupConversationMode.LAST_CONVERSATION,
    val emptyStateSuggestionMode: EmptyStateSuggestionMode = EmptyStateSuggestionMode.SMART,
    val hideEmptyStateGreeting: Boolean = false,
    val customQuickPrompts: List<CustomQuickPrompt> = emptyList(),
    val appIconId: String = "default",
    val dailyTokenBudget: Long = 0L,
    /** 聊天文字阴影：壁纸背景下提升可读性。 */
    val chatTextShadowEnabled: Boolean = true,
    /** 阴影强度（模糊半径，0–8）。0 等于无阴影。 */
    val chatTextShadowRadius: Float = 3f,
) {
    fun normalized(): AppearanceSettings = copy(
        interfaceScale = normalizeInterfaceScale(interfaceScale),
        chatTextShadowRadius = chatTextShadowRadius.coerceIn(0f, 8f),
        customQuickPrompts = customQuickPrompts
            .filter { it.title.isNotBlank() && it.prompt.isNotBlank() }
            .take(6),
        appIconId = appIconId.ifBlank { "default" },
        dailyTokenBudget = dailyTokenBudget.coerceAtLeast(0L),
    )
}

@Serializable
enum class AppearanceThemeMode(val persistedValue: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceThemeMode =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

@Serializable
enum class AppearancePaletteStyle(val persistedValue: String) {
    TONAL_SPOT("tonal_spot"),
    NEUTRAL("neutral"),
    VIBRANT("vibrant"),
    EXPRESSIVE("expressive"),
    RAINBOW("rainbow"),
    FRUIT_SALAD("fruit_salad"),
    MONOCHROME("monochrome"),
    FIDELITY("fidelity"),
    CONTENT("content"),
    CMF("cmf");

    companion object {
        fun fromPersistedValue(value: String?): AppearancePaletteStyle =
            entries.firstOrNull { it.persistedValue == value } ?: TONAL_SPOT
    }
}

@Serializable
enum class AppearanceAccentColor(val persistedValue: String) {
    SYSTEM("system"),
    BLUE("blue"),
    PURPLE("purple"),
    PINK("pink"),
    RED("red"),
    ORANGE("orange"),
    YELLOW("yellow"),
    GREEN("green"),
    TEAL("teal");

    companion object {
        fun fromPersistedValue(value: String?): AppearanceAccentColor =
            entries.firstOrNull { it.persistedValue == value } ?: SYSTEM
    }
}

fun normalizeInterfaceScale(value: Float): Float =
    if (value.isFinite()) {
        val clamped = value.coerceIn(MIN_INTERFACE_SCALE, MAX_INTERFACE_SCALE)
        (clamped * 100f).roundToInt() / 100f
    } else {
        DEFAULT_INTERFACE_SCALE
    }
