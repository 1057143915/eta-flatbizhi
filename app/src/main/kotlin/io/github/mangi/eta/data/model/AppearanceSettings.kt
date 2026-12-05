package io.github.mangi.eta.data.model

import kotlinx.serialization.Serializable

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
 * 随机壁纸的轮换时机。
 *
 * - [PER_ENTRY]：每次进入聊天页（或切换会话后回到聊天页）重新随机一张；
 * - [DAILY]：同一自然日内保持同一张，跨零点自动换；
 * - [TIMED]：按 [ChatBackgroundSettings.rotationMinutes] 分钟为一片，跨片自动换。
 */
@Serializable
enum class ChatWallpaperRotation(val persistedValue: String) {
    PER_ENTRY("per_entry"),
    DAILY("daily"),
    TIMED("timed");

    companion object {
        fun fromPersistedValue(value: String?): ChatWallpaperRotation =
            entries.firstOrNull { it.persistedValue == value } ?: PER_ENTRY
    }
}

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
    /** 随机壁纸池：由 ChatBackgroundStorage 落盘的本地路径，按导入顺序保存。 */
    val imagePool: List<String> = emptyList(),
    /** 打开后聊天背景从 [imagePool] 里按 [rotation] 随机挑一张；关闭时固定使用 [customImagePath]。 */
    val randomEnabled: Boolean = false,
    val rotation: ChatWallpaperRotation = ChatWallpaperRotation.PER_ENTRY,
    /** [ChatWallpaperRotation.TIMED] 的轮换间隔，单位分钟。 */
    val rotationMinutes: Int = 30,
    /** 手动「换一张」的计数：变化即代表用户要求重新随机，同时参与随机种子。 */
    val rerollNonce: Int = 0,
) {
    /**
     * 随机壁纸候选池：显式壁纸池 + 当前单选壁纸，去重且保持导入顺序。
     *
     * 这里只做纯数据合并，是否真实存在于磁盘由调用侧（随机器 / 存储层）过滤。
     */
    fun effectiveWallpaperPool(): List<String> {
        if (imagePool.isEmpty() && customImagePath.isNullOrBlank()) return emptyList()
        val merged = ArrayList<String>(imagePool.size + 1)
        imagePool.forEach { path ->
            val normalized = path.trim()
            if (normalized.isNotEmpty() && normalized !in merged) merged += normalized
        }
        val current = customImagePath?.trim().orEmpty()
        if (current.isNotEmpty() && current !in merged) merged += current
        return merged
    }

    /** 池里真正可用的壁纸数量（不含被删除 / 损坏的条目）。 */
    fun hasAnyWallpaper(): Boolean =
        imagePool.any { it.isNotBlank() } || !customImagePath.isNullOrBlank()
}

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
    val chatBackground: ChatBackgroundSettings = ChatBackgroundSettings(),
)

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
