package shiori.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import shiori.app.fake.FakeMangaSourceEngine
import shiori.app.fake.FakeWorkbenchStateHolder
import shiori.app.ui.*
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

class StaggeredRevealTest {
    @Test fun `batch has uncapped constant stagger and appends never join or restart it`() {
        val keys = (0..30).map(Int::toString)
        val batch = RevealBatch()
        batch.offer(keys)
        batch.begin(keys)
        batch.advance(180f)
        assertEquals(1f, batch.progress("0"))
        assertTrue(batch.progress("1") in 0f..0.999f)
        assertEquals(0f, batch.progress("11"))
        batch.advance(400f)
        assertTrue(batch.progress("11") > batch.progress("12"))
        assertEquals(0f, batch.progress("30"))
        assertEquals(1f, batch.progress("appended"))
        batch.begin(keys + "appended")
        assertEquals(400f, batch.elapsedMillis)
        assertEquals(1080f, batch.totalMillis)
        batch.advance(batch.totalMillis)
        assertTrue(keys.all { batch.progress(it) == 1f })
    }

    @Test fun `recomposition append scrolling and remount cannot replay a composed batch`() = runBlocking {
        var generation by mutableStateOf(0)
        var selected by mutableStateOf(false)
        var showRows by mutableStateOf(true)
        var keys by mutableStateOf((0..30).map(Int::toString))
        lateinit var observed: RevealBatch
        val scene = ImageComposeScene(width = 240, height = 200, density = Density(1f)) {
            observed = rememberRevealBatch(generation, keys, false)
            Column {
                WText(if (selected) "Selected" else "Not selected")
                if (showRows) {
                    val list = androidx.compose.foundation.lazy.rememberLazyListState()
                    CaptureRevealViewport(observed, list)
                    LazyColumn(state = list) {
                        items(keys, key = { it }) { key ->
                            Box(Modifier.fillMaxWidth().height(32.dp).revealItem(observed, key, false).background(Color.Red)) { WText(key) }
                        }
                    }
                }
            }
        }
        try {
            repeat(40) { frame -> scene.render(frame * 16_666_667L).close(); delay(2) }
            val original = observed
            assertEquals(original.totalMillis, original.elapsedMillis)
            selected = true
            scene.render(700_000_000L).close()
            assertSame(original, observed)
            keys = keys + "appended"
            scene.render(720_000_000L).close()
            assertSame(original, observed)
            assertEquals(1f, observed.progress("appended"))
            scene.sendPointerEvent(PointerEventType.Scroll, Offset(120f, 120f), scrollDelta = Offset(0f, 40f))
            scene.render(740_000_000L).close()
            showRows = false; scene.render(760_000_000L).close()
            showRows = true; scene.render(780_000_000L).close()
            assertSame(original, observed)
            assertEquals(observed.totalMillis, observed.elapsedMillis)
            generation++
            scene.render(800_000_000L).close()
            assertNotSame(original, observed)
            assertEquals(0f, observed.elapsedMillis)
        } finally { scene.close() }
    }

    @Test fun `scrolling during a long initial viewport reveal shows later rows immediately`() = runBlocking {
        val keys = (0..99).map(Int::toString)
        lateinit var batch: RevealBatch
        lateinit var list: androidx.compose.foundation.lazy.LazyListState
        val scene = ImageComposeScene(width = 240, height = 700, density = Density(1f)) {
            batch = rememberRevealBatch(0, keys, false)
            list = androidx.compose.foundation.lazy.rememberLazyListState()
            CaptureRevealViewport(batch, list)
            LazyColumn(state = list) {
                items(keys, key = { it }) { key ->
                    Box(Modifier.fillMaxWidth().height(32.dp).revealItem(batch, key, false).background(Color.Red))
                }
            }
        }
        try {
            repeat(6) { scene.render(it * 16_666_667L).close(); delay(2) }
            val initial = list.layoutInfo.visibleItemsInfo.map { it.key.toString() }.toSet()
            assertTrue(initial.size > 12)
            assertEquals((initial.size - 1) * 30f + 180f, batch.totalMillis)
            assertEquals(0f, batch.progress("13"), "Later initial rows keep their own delay")
            scene.sendPointerEvent(PointerEventType.Scroll, Offset(120f, 350f), scrollDelta = Offset(0f, 40f))
            repeat(6) { scene.render(100_000_000L + it * 16_666_667L).close(); delay(2) }
            val newlyVisible = list.layoutInfo.visibleItemsInfo.map { it.key.toString() }.filter { it !in initial }
            assertTrue(newlyVisible.isNotEmpty(), "Test must scroll beyond the initial cohort")
            assertTrue(batch.elapsedMillis < batch.totalMillis, "Initial reveal is still in progress")
            assertTrue(newlyVisible.all { batch.progress(it) == 1f }, "Scroll-in rows are immediately opaque")
        } finally { scene.close() }
    }

    @Test fun `reduced motion is immediately visible and disabling it does not replay old content`() = runBlocking {
        var reduced by mutableStateOf(true)
        lateinit var batch: RevealBatch
        val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
            CompositionLocalProvider(LocalReducedMotionOverride provides reduced) {
                val disabled = rememberReducedMotion()
                batch = rememberRevealBatch(0, listOf("one"), disabled)
                Box(Modifier.fillMaxSize().revealItem(batch, "one", disabled).background(Color.Red))
            }
        }
        try {
            assertEquals(0xffff0000.toInt(), pixels(scene, 0).getRGB(32, 32))
            repeat(3) { scene.render((it + 1) * 16_666_667L).close(); delay(2) }
            assertEquals(batch.totalMillis, batch.elapsedMillis)
            reduced = false
            assertEquals(0xffff0000.toInt(), pixels(scene, 100_000_000L).getRGB(32, 32))
            assertEquals(batch.totalMillis, batch.elapsedMillis)
        } finally { scene.close() }
    }

    @Test fun `Compose zero motion scale is visible on the first frame`() {
        val scale = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f }
        val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f), coroutineContext = kotlinx.coroutines.Dispatchers.Unconfined + scale) {
            CompositionLocalProvider(LocalReducedMotionOverride provides false) {
                val disabled = rememberReducedMotion()
                val batch = rememberRevealBatch(0, listOf("one"), disabled)
                Box(Modifier.fillMaxSize().revealItem(batch, "one", disabled).background(Color.Red))
            }
        }
        try { assertEquals(0xffff0000.toInt(), pixels(scene, 0).getRGB(32, 32)) }
        finally { scene.close() }
    }

    @Test fun `source icons crop baked white padding inside rounded tile in both themes`() {
        val bitmap = paddedIcon()
        for (dark in listOf(false, true)) for (selected in listOf(false, true)) {
            val scene = ImageComposeScene(width = 64, height = 64, density = Density(1f)) {
                ShioriTheme(darkTheme = dark) {
                    Box(Modifier.fillMaxSize().background(Color(0xff102030)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        AvatarTile("Hoshi", 0, selected, iconBytes = bitmap)
                    }
                }
            }
            try {
                val image = pixels(scene, 0)
                assertEquals(0xff14a0aa.toInt(), image.getRGB(19, 32), "No white left padding or selection border")
                assertEquals(0xff14a0aa.toInt(), image.getRGB(44, 32), "No white right padding")
                assertEquals(0xff102030.toInt(), image.getRGB(17, 32), "Scale stays inside tile")
                assertEquals(0xff102030.toInt(), image.getRGB(18, 18), "Rounded corner remains clipped")
                save(image, "avatar-${if (dark) "dark" else "light"}-$selected")
            } finally { scene.close() }
        }
    }

    @Test fun `desktop reduced motion settings are interpreted without altering preferences`() {
        assertTrue(linuxReducedMotion("GNOME") { "false" })
        assertFalse(linuxReducedMotion("GNOME") { "true" })
        assertTrue(linuxReducedMotion("KDE") { "0" })
        assertFalse(linuxReducedMotion("KDE") { "0.5" })
        assertTrue(linuxReducedMotion("XFCE") { "false" })
        assertFalse(linuxReducedMotion("unknown") { null })
        // Read-only smoke test of the native NSWorkspace BOOL bridge on macOS.
        if (MacWindowAppearance.supported) MacWindowAppearance.reduceMotion()
    }

    @Test fun `holder advances replacement revisions but not load more or selection`() = runBlocking {
        val holder = FakeWorkbenchStateHolder()
        suspend fun ready(predicate: (WorkbenchUiState) -> Boolean = { true }) = withTimeout(10_000) {
            holder.state.first { !it.isLoading && predicate(it) }
        }
        try {
            val initial = ready { it.selectedManga != null }
            holder.onEvent(WorkbenchEvent.BackToBrowse)
            holder.onEvent(WorkbenchEvent.LoadMore)
            val appended = ready { it.resultPage == 1 }
            assertEquals(initial.browseRevision, appended.browseRevision)
            holder.onEvent(WorkbenchEvent.SetBrowseMode(BrowseMode.LATEST))
            val latest = ready { it.browseRevision > appended.browseRevision }
            holder.onEvent(WorkbenchEvent.SearchChanged("Harbor"))
            val search = ready { it.browseRevision > latest.browseRevision }
            holder.onEvent(WorkbenchEvent.OpenManga(search.mangaResults.first().id))
            val detail = ready { it.chapterRevision > initial.chapterRevision }
            holder.onEvent(WorkbenchEvent.ToggleChapter(detail.chapters.first().id))
            assertEquals(detail.chapterRevision, holder.state.value.chapterRevision)
            holder.onEvent(WorkbenchEvent.SelectSource("mangafox"))
            val source = ready { it.browseRevision > search.browseRevision }
            assertEquals("mangafox", source.selectedSourceId)
        } finally { holder.close() }
    }

    @Test fun `render source grid and chapter reveal phases in both themes`() = runBlocking {
        val engine = FakeMangaSourceEngine()
        val icon = System.getenv("SHIORI_REVEAL_ICON")?.let { Image.makeFromEncoded(File(it).readBytes()).toComposeImageBitmap() } ?: paddedIcon()
        val sources = engine.sources().map { it.copy(iconUrl = "fake://icon/${it.id}") }
        val base = engine.popular(sources.first().id, 0).first()
        val manga = List(15) { base.copy(id = "manga-$it", title = "Harbor of Paper Lanterns ${it + 1}") }
        for (theme in listOf(ThemePreference.LIGHT, ThemePreference.DARK)) {
            var state by mutableStateOf(WorkbenchUiState(isFakeMode = true, sources = sources, selectedSourceId = sources.first().id, mangaResults = manga, remoteImages = sources.associate { it.iconUrl!! to icon }, themePreference = theme, mangaChapterCounts = manga.associate { it.id to 42 }))
            val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
                CompositionLocalProvider(LocalReducedMotionOverride provides false) { WorkbenchScreen(state, {}) }
            }
            suspend fun frames(prefix: String, start: Long) {
                repeat(40) { frame ->
                    val image = pixels(scene, start + frame * 16_666_667L)
                    if (frame in listOf(0, 8, 20, 39)) save(image, "$prefix-${theme.name.lowercase()}-$frame")
                    delay(2)
                }
            }
            try {
                frames("browse", 0)
                state = state.copy(selectedManga = base, chapters = engine.chapters(base.id), chapterRevision = 1)
                frames("chapters", 1_000_000_000L)
                state = state.copy(selectedManga = null, chapters = emptyList())
                save(pixels(scene, 2_000_000_000L), "back-no-replay-${theme.name.lowercase()}")
                state = state.copy(selectedSourceId = sources[1].id, mangaResults = manga.map { it.copy(id = "new-${it.id}") }, browseRevision = 1)
                frames("source-switch", 3_000_000_000L)
            } finally { scene.close() }
        }
    }

    private fun paddedIcon(): androidx.compose.ui.graphics.ImageBitmap {
        val image = BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            color = java.awt.Color.WHITE; fillRect(0, 0, 100, 100)
            color = java.awt.Color(20, 160, 170); fillRect(14, 14, 72, 72); dispose()
        }
        val output = ByteArrayOutputStream()
        ImageIO.write(image, "png", output)
        return Image.makeFromEncoded(output.toByteArray()).toComposeImageBitmap()
    }
    private fun pixels(scene: ImageComposeScene, time: Long): BufferedImage = scene.render(time).use { image ->
        image.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
    }
    private fun save(image: BufferedImage, name: String) {
        System.getenv("SHIORI_REVEAL_AUDIT")?.let { root ->
            File(root).mkdirs(); ImageIO.write(image, "png", File(root, "$name.png"))
        }
    }
}
