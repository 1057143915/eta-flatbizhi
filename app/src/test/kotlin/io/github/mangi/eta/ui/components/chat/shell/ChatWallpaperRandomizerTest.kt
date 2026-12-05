package io.github.mangi.eta.ui.components.chat.shell

import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatWallpaperRotation
import kotlin.random.Random
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 随机聊天壁纸的契约测试：壁纸池合并、轮换时间片边界、抽签去重与序列化兼容。
 *
 * 全部是纯函数（不碰 Compose、不碰 Android Context / 文件系统），可直接在 JVM 单测里跑。
 */
class ChatWallpaperRandomizerTest {

    private val dayMillis = 24L * 60L * 60L * 1000L

    @Test
    fun effectivePoolMergesCurrentWallpaperWithoutDuplicates() {
        val settings = ChatBackgroundSettings(
            customImagePath = "/tmp/b.jpg",
            imagePool = listOf("/tmp/a.jpg", "/tmp/b.jpg", "  ", "/tmp/a.jpg"),
        )
        assertEquals(listOf("/tmp/a.jpg", "/tmp/b.jpg"), settings.effectiveWallpaperPool())
        assertTrue(settings.hasAnyWallpaper())

        assertEquals(emptyList<String>(), ChatBackgroundSettings().effectiveWallpaperPool())
        assertFalse(ChatBackgroundSettings().hasAnyWallpaper())

        // 只有单选壁纸（历史数据）时也要能进池
        val legacy = ChatBackgroundSettings(customImagePath = "/tmp/legacy.jpg")
        assertEquals(listOf("/tmp/legacy.jpg"), legacy.effectiveWallpaperPool())
    }

    @Test
    fun perEntryKeyFollowsEntryToken() {
        val settings = ChatBackgroundSettings(
            randomEnabled = true,
            rotation = ChatWallpaperRotation.PER_ENTRY,
        )
        val first = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 1L, now = 1_000L)
        val second = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 2L, now = 1_000L)
        assertNotEquals(first, second)

        // 同一 token 在任意时刻都稳定
        assertEquals(
            first,
            ChatWallpaperRandomizer.rotationKey(settings, entryToken = 1L, now = 999_999L),
        )
    }

    @Test
    fun dailyKeyOnlyChangesAcrossMidnight() {
        val settings = ChatBackgroundSettings(
            randomEnabled = true,
            rotation = ChatWallpaperRotation.DAILY,
        )
        val early = ChatWallpaperRandomizer.rotationKey(
            settings,
            entryToken = 5L,
            now = 10L * dayMillis + 1_000L,
        )
        val late = ChatWallpaperRandomizer.rotationKey(
            settings,
            entryToken = 5L,
            now = 10L * dayMillis + dayMillis - 1_000L,
        )
        assertEquals(early, late)

        val nextDay = ChatWallpaperRandomizer.rotationKey(
            settings,
            entryToken = 5L,
            now = 11L * dayMillis,
        )
        assertNotEquals(early, nextDay)
    }

    @Test
    fun rerollNonceBreaksTheCurrentSlice() {
        val settings = ChatBackgroundSettings(
            randomEnabled = true,
            rotation = ChatWallpaperRotation.DAILY,
        )
        val before = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 1L, now = 5L * dayMillis)
        val after = ChatWallpaperRandomizer.rotationKey(
            settings.copy(rerollNonce = 1),
            entryToken = 1L,
            now = 5L * dayMillis,
        )
        assertNotEquals("点「换一张」后同一时间片也必须重新抽签", before, after)
    }

    @Test
    fun timedIntervalIsClampedIntoOneMinuteToDay() {
        assertEquals(
            60_000L,
            ChatWallpaperRandomizer.intervalMillis(
                ChatBackgroundSettings(rotation = ChatWallpaperRotation.TIMED, rotationMinutes = 1),
            ),
        )
        assertEquals(
            30L * 60_000L,
            ChatWallpaperRandomizer.intervalMillis(
                ChatBackgroundSettings(rotation = ChatWallpaperRotation.TIMED, rotationMinutes = 30),
            ),
        )
        // 超出上限压到 24 小时，非法值压到 1 分钟
        assertEquals(
            dayMillis,
            ChatWallpaperRandomizer.intervalMillis(
                ChatBackgroundSettings(rotation = ChatWallpaperRotation.TIMED, rotationMinutes = 9_999),
            ),
        )
        assertEquals(
            60_000L,
            ChatWallpaperRandomizer.intervalMillis(
                ChatBackgroundSettings(rotation = ChatWallpaperRotation.TIMED, rotationMinutes = 0),
            ),
        )
    }

    @Test
    fun millisUntilNextRotationNeverExceedsOneSpan() {
        val settings = ChatBackgroundSettings(
            randomEnabled = true,
            rotation = ChatWallpaperRotation.TIMED,
            rotationMinutes = 30,
        )
        val span = 30L * 60_000L
        val wait = ChatWallpaperRandomizer.millisUntilNextRotation(settings, now = 1_700_000_000_000L)
        assertTrue("wait=$wait 必须落在 (0, span] 内", wait > 0L && wait <= span)

        // 正好落在切片起点：等满一整片，避免定时器空转
        assertEquals(span, ChatWallpaperRandomizer.millisUntilNextRotation(settings, now = span))

        // 每次进入都换的模式不需要定时器
        assertEquals(
            -1L,
            ChatWallpaperRandomizer.millisUntilNextRotation(
                ChatBackgroundSettings(rotation = ChatWallpaperRotation.PER_ENTRY),
            ),
        )

        val dailyWait = ChatWallpaperRandomizer.millisUntilNextRotation(
            ChatBackgroundSettings(rotation = ChatWallpaperRotation.DAILY),
            now = 10L * dayMillis + 1_000L,
        )
        assertTrue(dailyWait in 1L..dayMillis)
    }

    @Test
    fun pickNeverRepeatsPreviousWhenPoolHasAlternatives() {
        val pool = listOf("a.jpg", "b.jpg", "c.jpg")
        val random = Random(seed = 7)
        repeat(60) {
            val chosen = ChatWallpaperRandomizer.pick(pool, previous = "b.jpg", random = random)
            assertNotEquals("池里还有别的图时不应该抽回上一张", "b.jpg", chosen)
        }
        assertEquals(
            "a.jpg",
            ChatWallpaperRandomizer.pick(listOf("a.jpg"), previous = "a.jpg", random = random),
        )
        assertNull(ChatWallpaperRandomizer.pick(emptyList(), previous = null, random = random))
    }

    @Test
    fun randomPoolSurvivesJsonRoundTrip() {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            encodeDefaults = true
        }
        val original = ChatBackgroundSettings(
            type = io.github.mangi.eta.data.model.ChatBackgroundType.CUSTOM_IMAGE,
            customImagePath = "/data/user/0/io.github.mangi.eta/files/chat_backgrounds/wallpaper_1.jpg",
            imagePool = listOf(
                "/data/user/0/io.github.mangi.eta/files/chat_backgrounds/wallpaper_1.jpg",
                "/data/user/0/io.github.mangi.eta/files/chat_backgrounds/wallpaper_2.jpg",
            ),
            randomEnabled = true,
            rotation = ChatWallpaperRotation.TIMED,
            rotationMinutes = 45,
            rerollNonce = 3,
        )

        val encoded = json.encodeToString(ChatBackgroundSettings.serializer(), original)
        val decoded = json.decodeFromString(ChatBackgroundSettings.serializer(), encoded)
        assertEquals(original, decoded)
        assertEquals(2, decoded.imagePool.size)
        assertEquals(ChatWallpaperRotation.TIMED, decoded.rotation)
        assertEquals(45, decoded.rotationMinutes)
        assertEquals(3, decoded.rerollNonce)

        // 旧的 JSON（没有新字段）必须回落到默认值
        val legacy = json.decodeFromString(
            ChatBackgroundSettings.serializer(),
            """{"customImagePath":"/tmp/old.jpg"}""",
        )
        assertFalse(legacy.randomEnabled)
        assertEquals(emptyList<String>(), legacy.imagePool)
        assertEquals(ChatWallpaperRotation.PER_ENTRY, legacy.rotation)
        assertEquals(30, legacy.rotationMinutes)
        assertEquals(0, legacy.rerollNonce)
        assertEquals(listOf("/tmp/old.jpg"), legacy.effectiveWallpaperPool())
    }

    @Test
    fun rotationPersistedValuesRoundTrip() {
        ChatWallpaperRotation.entries.forEach { rotation ->
            assertEquals(
                rotation,
                ChatWallpaperRotation.fromPersistedValue(rotation.persistedValue),
            )
        }
        assertEquals(
            ChatWallpaperRotation.PER_ENTRY,
            ChatWallpaperRotation.fromPersistedValue("bogus"),
        )
        assertEquals(
            ChatWallpaperRotation.PER_ENTRY,
            ChatWallpaperRotation.fromPersistedValue(null),
        )
    }
}
