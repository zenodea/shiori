package shiori.app

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.layout.onSizeChanged
import kotlinx.coroutines.runBlocking
import shiori.app.fake.FakeMangaSourceEngine
import shiori.app.ui.*
import shiori.engine.EngineState
import org.jetbrains.skia.EncodedImageFormat
import java.awt.event.KeyEvent as AwtKeyEvent
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class BrowsingInteractionTest {
    @Test
    fun `search hides placeholder on focus clears by button and Escape and submits once`() {
        for (dark in listOf(false, true)) {
            var query by mutableStateOf("")
            var submissions = 0
            val scene = ImageComposeScene(width = 300, height = 44, density = Density(1f)) {
                ShioriTheme(darkTheme = dark) {
                    SearchPill(query, false, { query = it }, { submissions++ }, Modifier.fillMaxWidth())
                }
            }
            fun click(x: Float) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, 22f))
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, 22f))
            }
            fun key(code: Int, id: Int = AwtKeyEvent.KEY_PRESSED) {
                scene.sendKeyEvent(KeyEvent(key = if (code == AwtKeyEvent.VK_ENTER) Key.Enter else Key.Escape, type = if (id == AwtKeyEvent.KEY_PRESSED) KeyEventType.KeyDown else KeyEventType.KeyUp))
            }
            try {
                val before = snapshot(scene, 0)
                click(55f)
                val focused = snapshot(scene, 100_000_000L)
                assertTrue((18..100).any { x -> (12..30).any { y -> before.getRGB(x, y) != focused.getRGB(x, y) } }, "Placeholder must disappear immediately on focus")
                val surface = if (dark) 0xFF21161A.toInt() else 0xFFFFFAFB.toInt()
                assertTrue((46..135).all { x -> (12..30).all { y -> focused.getRGB(x, y) == surface } }, "Text starts after the icon; no placeholder behind caret")
                val iconPixels = (14..31).flatMap { x -> (13..30).filter { y -> focused.getRGB(x, y) != surface }.map { y -> x to y } }
                assertTrue(iconPixels.size > 30, "Magnifying glass is visible in the centered 18px slot")
                for ((x, y) in iconPixels) assertEquals(before.getRGB(x, y), focused.getRGB(x, y), "Search icon stays visible on focus")
                query = "Manga"
                scene.render(200_000_000L).close()
                key(AwtKeyEvent.VK_ENTER)
                key(AwtKeyEvent.VK_ENTER, AwtKeyEvent.KEY_RELEASED)
                assertEquals(1, submissions)
                key(AwtKeyEvent.VK_ESCAPE)
                assertEquals("", query)
                query = "Another"
                scene.render(300_000_000L).close()
                click(266f)
                assertEquals("", query)
            } finally { scene.close() }
        }
    }

    @Test
    fun `metadata is requested only for viewport cards and released when they leave`() = runBlocking {
        val engine = FakeMangaSourceEngine()
        val source = engine.sources().first()
        val base = engine.popular(source.id, 0).first()
        val results = List(60) { base.copy(id = "manga-$it") }
        val events = mutableListOf<WorkbenchEvent>()
        val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
            WorkbenchScreen(WorkbenchUiState(sources = listOf(source), selectedSourceId = source.id, mangaResults = results, engineState = EngineState.Ready("fake://local")), events::add)
        }
        try {
            repeat(4) { scene.render(it * 16_666_667L).close() }
            val initial = events.filterIsInstance<WorkbenchEvent.LoadMangaChapterCount>().map { it.mangaId }.toSet()
            assertTrue(initial.isNotEmpty())
            assertTrue(initial.size < 18, "Only visible cards, not whole results or offscreen prefetch: $initial")
            scene.sendPointerEvent(PointerEventType.Scroll, Offset(600f, 650f), scrollDelta = Offset(0f, 80f))
            repeat(30) { scene.render(100_000_000L + it * 16_666_667L).close() }
            assertTrue(events.filterIsInstance<WorkbenchEvent.ReleaseMangaChapterCount>().any { it.mangaId in initial })
            assertTrue(events.filterIsInstance<WorkbenchEvent.LoadMangaChapterCount>().any { it.mangaId !in initial })
        } finally { scene.close() }
    }

    @Test
    fun `menus and popovers retain their first-frame footprint in both themes`() = runBlocking {
        val engine = FakeMangaSourceEngine()
        val source = engine.sources().first()
        val variants = listOf(source, source.copy(id = "jp", lang = "ja"), source.copy(id = "es", lang = "es"))
        for (theme in listOf(ThemePreference.LIGHT, ThemePreference.DARK)) for (menu in listOf("language", "kindle", "exports", "exports-full")) {
            val sizes = mutableListOf<IntSize>()
            val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
                CompositionLocalProvider(LocalPopoverSizeObserver provides { name, size -> if (name == menu.substringBefore('-')) sizes.add(size) }) {
                WorkbenchScreen(
                    WorkbenchUiState(sources = variants, selectedSourceId = source.id, themePreference = theme, engineState = EngineState.Ready("fake://local"), showExportsPopover = menu.startsWith("exports"), exportJobs = if (menu == "exports-full") List(8) { ExportJobUiState("$it", "manga", "Export $it", ExportUiStatus.QUEUED, "/tmp", partCount = 1) } else emptyList()), {},
                    kindlePickerInitiallyExpanded = menu == "kindle", sourceLanguagePickerInitiallyExpanded = menu == "language",
                )
                }
            }
            try {
                scene.render(0).close()
                assertTrue(sizes.isNotEmpty(), "$menu must be measured on first frame")
                val firstSize = sizes.first()
                repeat(6) { scene.render(100_000_000L + it * 100_000_000L).close() }
                assertTrue(firstSize.width in 1..1280 && firstSize.height in 1..820, "$theme $menu must have a visible, bounded footprint: $firstSize")
                // Text metrics differ across OS/font backends (empty Exports is 87px on macOS,
                // 91px on Linux). The invariant is no opening-frame resize, not a fixed height.
                assertTrue(sizes.all {
                    kotlin.math.abs(it.width - firstSize.width) <= 1 &&
                        kotlin.math.abs(it.height - firstSize.height) <= 1
                }, "$theme $menu first-frame footprint changed by more than 1px: $sizes")
            } finally { scene.close() }
        }
    }

    @Test
    fun `Load more keeps dimensions and ignores clicks while its spinner is showing`() {
        var loading by mutableStateOf(false)
        var clicks = 0
        val sizes = mutableListOf<IntSize>()
        val scene = ImageComposeScene(width = 300, height = 60, density = Density(1f)) {
            ShioriTheme(darkTheme = false) {
                SecondaryButton("Load more", { clicks++ }, Modifier.onSizeChanged { sizes.add(it) }, enabled = !loading, loading = loading)
            }
        }
        try {
            scene.render(0).close()
            val idle = sizes.last()
            loading = true
            scene.render(100_000_000L).close()
            assertTrue(sizes.all { it == idle })
            scene.sendPointerEvent(PointerEventType.Press, Offset(40f, 22f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(40f, 22f))
            assertEquals(0, clicks)
            loading = false
            scene.render(200_000_000L).close()
            scene.sendPointerEvent(PointerEventType.Press, Offset(40f, 22f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(40f, 22f))
            assertEquals(1, clicks)
        } finally { scene.close() }
    }

    @Test
    fun `language press indication stays inside visible field while retaining full hit target`() = runBlocking {
        val source = FakeMangaSourceEngine().sources().first()
        for (dark in listOf(false, true)) {
            val sizes = mutableListOf<IntSize>()
            val scene = ImageComposeScene(width = 56, height = 160, density = Density(1f)) {
                ShioriTheme(darkTheme = dark) {
                    CompositionLocalProvider(LocalPopoverSizeObserver provides { _, size -> sizes += size }) {
                        Box(Modifier.fillMaxSize().background(Color.Gray)) {
                            SourceLanguageSelector(listOf(source, source.copy(id = "jp", lang = "ja")), source, true, {}, false)
                        }
                    }
                }
            }
            try {
                val before = snapshot(scene, 0)
                scene.sendPointerEvent(PointerEventType.Press, Offset(28f, 22f))
                repeat(5) { kotlinx.coroutines.delay(20); scene.render((it + 1) * 50_000_000L).close() }
                val pressed = snapshot(scene, 300_000_000L)
                for (y in (0..4) + (39..43)) for (x in 0..55) assertEquals(before.getRGB(x, y), pressed.getRGB(x, y), "Press leaked outside visible 32px field: $dark ($x,$y)")
                assertTrue((10..45).any { x -> (10..33).any { y -> before.getRGB(x, y) != pressed.getRGB(x, y) } }, "Press feedback remains visible within the button")
                scene.sendPointerEvent(PointerEventType.Release, Offset(28f, 22f))
                scene.render(400_000_000L).close()
                assertTrue(sizes.isNotEmpty(), "Language menu still opens")
            } finally { scene.close() }
        }
    }

    private fun snapshot(scene: ImageComposeScene, time: Long) = scene.render(time).use { image ->
        image.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
    }
}
