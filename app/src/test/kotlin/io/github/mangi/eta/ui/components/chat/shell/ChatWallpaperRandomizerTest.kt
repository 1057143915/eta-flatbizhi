package io.github.mangi.eta.ui.components.chat.shell

import io.github.mangi.eta.data.model.ChatBackgroundSettings
import io.github.mangi.eta.data.model.ChatBackgroundType
import java.io.File
import kotlin.random.Random
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 随机壁纸契约测试：手动池合并、时间片指纹、洗牌袋、目录池降级与 JSON 兼容。
 *
 * 全部是纯函数（不进入 Compose 组合），可直接在 JVM 单测里跑。
 */
class ChatWallpaperRandomizerTest {

    private fun tempImage(name: String): File {
        val file = File.createTempFile(name, ".jpg")
        file.writeBytes(ByteArray(16) { 1 })
        file.deleteOnExit()
        return file
    }

    @Test
    fun manualPoolMergesWithoutDuplicates() {
        val settings = ChatBackgroundSettings(
            customImagePath = "/tmp/b.jpg",
            imagePool = listOf("/tmp/a.jpg", "/tmp/b.jpg", "  ", "/tmp/a.jpg"),
        )
        assertEquals(listOf("/tmp/a.jpg", "/tmp/b.jpg"), settings.manualWallpaperPool())
        assertTrue(settings.hasAnyWallpaper())
        assertFalse(ChatBackgroundSettings().hasAnyWallpaper())
    }

    @Test
    fun folderAloneCountsAsWallpaperSource() {
        val settings = ChatBackgroundSettings(wallpaperFolder = "/storage/emulated/0/壁纸")
        assertTrue(settings.hasAnyWallpaper())
        assertTrue(settings.manualWallpaperPool().isEmpty())
    }

    @Test
    fun entryTokenAndRerollBreakTheKey() {
        val settings = ChatBackgroundSettings(changeOnEntry = true, changeOnTimer = false)
        val first = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 1L, now = 1_000L)
        val second = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 2L, now = 1_000L)
        assertNotEquals(first, second)

        val rerolled = ChatWallpaperRandomizer.rotationKey(
            settings.copy(rerollNonce = 7),
            entryToken = 1L,
            now = 1_000L,
        )
        assertNotEquals(first, rerolled)
    }

    @Test
    fun timerKeyFollowsSecondsSlice() {
        val settings = ChatBackgroundSettings(
            changeOnEntry = false,
            changeOnTimer = true,
            timerSeconds = 10,
        )
        val slice = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 1L, now = 10_000L)
        val sameSlice = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 1L, now = 19_999L)
        val nextSlice = ChatWallpaperRandomizer.rotationKey(settings, entryToken = 1L, now = 20_000L)
        assertEquals(slice, sameSlice)
        assertNotEquals(slice, nextSlice)
    }

    @Test
    fun timerKeyIgnoresTimeWhenTimerOff() {
        val settings = ChatBackgroundSettings(changeOnEntry = false, changeOnTimer = false)
        assertEquals(
            ChatWallpaperRandomizer.rotationKey(settings, entryToken = 5L, now = 1_000L),
            ChatWallpaperRandomizer.rotationKey(settings, entryToken = 9L, now = 999_999L),
        )
    }

    @Test
    fun millisUntilNextRotationWithinSpan() {
        val settings = ChatBackgroundSettings(changeOnTimer = true, timerSeconds = 10)
        val span = 10_000L
        val wait = ChatWallpaperRandomizer.millisUntilNextRotation(settings, now = 1_700_000_005_000L)
        assertTrue("wait=$wait 必须落在 (0, span] 内", wait > 0L && wait <= span)
        // 正好卡在切片边界时等满一整片，避免定时器空转
        assertEquals(span, ChatWallpaperRandomizer.millisUntilNextRotation(settings, now = span))
        // 关闭定时换时不要调度定时器
        assertEquals(
            -1L,
            ChatWallpaperRandomizer.millisUntilNextRotation(
                ChatBackgroundSettings(changeOnTimer = false),
            ),
        )
    }

    @Test
    fun timerIntervalIsClampedIntoOneToSixHundredSeconds() {
        assertEquals(1_000L, ChatBackgroundSettings(timerSeconds = 0).timerIntervalMillis())
        assertEquals(10_000L, ChatBackgroundSettings(timerSeconds = 10).timerIntervalMillis())
        assertEquals(600_000L, ChatBackgroundSettings(timerSeconds = 9_999).timerIntervalMillis())
    }

    @Test
    fun shuffleBagCoversWholePoolBeforeRepeating() {
        val pool = listOf("a.jpg", "b.jpg", "c.jpg")
        val random = Random(seed = 11)
        val firstRound = List(3) { ChatWallpaperRandomizer.nextFromBag(pool, random) }
        assertEquals("一轮内不能重复", 3, firstRound.toSet().size)
        val next = ChatWallpaperRandomizer.nextFromBag(pool, random)
        assertNotEquals("跨轮第一张不应接着上一张", firstRound.last(), next)
    }

    @Test
    fun resolveFallsBackToPinnedWhenRandomDisabled() {
        val image = tempImage("wall")
        val settings = ChatBackgroundSettings(
            type = ChatBackgroundType.CUSTOM_IMAGE,
            customImagePath = image.absolutePath,
            randomEnabled = false,
        )
        assertEquals(
            image.absolutePath,
            ChatWallpaperRandomizer.resolve(
                settings = settings,
                entryToken = 1L,
                pool = listOf(image.absolutePath),
                now = 1_000L,
                random = Random(3),
            ),
        )
    }

    @Test
    fun resolveReturnsNullForEmptyPoolAndNoPinnedImage() {
        val settings = ChatBackgroundSettings(
            type = ChatBackgroundType.CUSTOM_IMAGE,
            customImagePath = null,
            randomEnabled = true,
        )
        assertNull(
            ChatWallpaperRandomizer.resolve(
                settings = settings,
                entryToken = 1L,
                pool = emptyList(),
                now = 1_000L,
                random = Random(3),
            ),
        )
    }

    @Test
    fun resolveIsStableInsideOneSlice() {
        val first = tempImage("wall_a")
        val second = tempImage("wall_b")
        val pool = listOf(first.absolutePath, second.absolutePath)
        val settings = ChatBackgroundSettings(
            type = ChatBackgroundType.CUSTOM_IMAGE,
            randomEnabled = true,
            changeOnEntry = false,
            changeOnTimer = false,
        )
        val picked = ChatWallpaperRandomizer.resolve(settings, 1L, pool, now = 1_000L, random = Random(5))
        assertTrue(picked == first.absolutePath || picked == second.absolutePath)
        assertEquals(
            "同一时间片内必须稳定",
            picked,
            ChatWallpaperRandomizer.resolve(settings, 1L, pool, now = 2_000L, random = Random(9)),
        )
    }

    @Test
    fun folderScanReturnsSortedImagesAndSkipsOtherFiles() {
        val dir = File.createTempFile("walls", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }
        dir.deleteOnExit()
        val b = File(dir, "b.jpg").apply { writeBytes(ByteArray(8) { 2 }) }
        val a = File(dir, "a.PNG").apply { writeBytes(ByteArray(8) { 1 }) }
        File(dir, "note.txt").writeText("x")
        val sub = File(dir, "sub").apply { mkdirs() }
        val c = File(sub, "c.webp").apply { writeBytes(ByteArray(8) { 3 }) }
        listOf(b, a, c).forEach { it.deleteOnExit() }

        val scanned = ChatWallpaperRandomizer.scanWallpaperFolder(dir.absolutePath, recursive = true)
        assertEquals(listOf(a.absolutePath, b.absolutePath, c.absolutePath), scanned)

        val shallow = ChatWallpaperRandomizer.scanWallpaperFolder(dir.absolutePath, recursive = false)
        assertEquals(listOf(a.absolutePath, b.absolutePath), shallow)
    }

    @Test
    fun folderPoolCombinesFolderAndManualImports() {
        val dir = File.createTempFile("walls2", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }
        dir.deleteOnExit()
        val inFolder = File(dir, "x.jpg").apply { writeBytes(ByteArray(8) { 1 }) }
        inFolder.deleteOnExit()
        val manual = tempImage("manual")

        val settings = ChatBackgroundSettings(
            wallpaperFolder = dir.absolutePath,
            folderRecursive = false,
            imagePool = listOf(manual.absolutePath),
        )
        val pool = ChatWallpaperRandomizer.pool(settings)
        assertTrue(pool.contains(inFolder.absolutePath))
        assertTrue(pool.contains(manual.absolutePath))
    }

    @Test
    fun favoritesOnlyLimitsPoolToFavorites() {
        val first = tempImage("fav_a")
        val second = tempImage("fav_b")
        val settings = ChatBackgroundSettings(
            wallpaperFolder = "/storage/emulated/0/not-exists",
            favorites = listOf(first.absolutePath),
            favoritesOnly = true,
            imagePool = listOf(second.absolutePath),
        )
        assertEquals(listOf(first.absolutePath), ChatWallpaperRandomizer.pool(settings))
    }

    @Test
    fun jsonRoundTripKeepsFolderAndSwitches() {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            encodeDefaults = true
        }
        val original = ChatBackgroundSettings(
            type = ChatBackgroundType.CUSTOM_IMAGE,
            wallpaperFolder = "/storage/emulated/0/目录/Cospaly",
            folderRecursive = true,
            favorites = listOf("/storage/emulated/0/目录/Cospaly/a.jpg"),
            favoritesOnly = true,
            changeOnEntry = true,
            changeOnTimer = true,
            timerSeconds = 25,
            changeOnDoubleTap = false,
            randomEnabled = true,
            rerollNonce = 4,
        )
        val encoded = json.encodeToString(ChatBackgroundSettings.serializer(), original)
        val decoded = json.decodeFromString(ChatBackgroundSettings.serializer(), encoded)
        assertEquals(original, decoded)
        assertEquals("/storage/emulated/0/目录/Cospaly", decoded.wallpaperFolder)
        assertEquals(25, decoded.timerSeconds)
        assertFalse(decoded.changeOnDoubleTap)
    }

    @Test
    fun legacyJsonFallsBackToDefaults() {
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            encodeDefaults = true
        }
        val legacy = json.decodeFromString(
            ChatBackgroundSettings.serializer(),
            """{"customImagePath":"/tmp/old.jpg","rotation":"timed","rotationMinutes":30}""",
        )
        assertNull(legacy.wallpaperFolder)
        assertTrue(legacy.changeOnEntry)
        assertTrue(legacy.changeOnTimer)
        assertEquals(10, legacy.timerSeconds)
        assertTrue(legacy.changeOnDoubleTap)
        assertEquals(emptyList<String>(), legacy.favorites)
        assertEquals(listOf("/tmp/old.jpg"), legacy.manualWallpaperPool())
    }
}
