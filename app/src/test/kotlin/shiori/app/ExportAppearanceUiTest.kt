package shiori.app

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import shiori.app.fake.FakeMangaSourceEngine
import shiori.app.fake.demoCoverBytes
import shiori.app.ui.*
import shiori.core.*
import org.jetbrains.skia.EncodedImageFormat
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(androidx.compose.ui.InternalComposeUiApi::class)
class ExportAppearanceUiTest {
    @Test fun `toggle typing and start numbering update right preview in both themes`() = runBlocking {
        val engine = FakeMangaSourceEngine()
        val manga = engine.details("lanterns")
        val chapters = engine.chapters(manga.id).take(2)
        for (dark in listOf(false, true)) {
            var state by mutableStateOf(WorkbenchUiState(selectedManga = manga, chapters = chapters,
                selectedChapterIds = chapters.map { it.id }.toSet(), chaptersPerFile = 1,
                showExportAppearance = true, coverPreviewSource = CoverPreviewSource(demoCoverBytes(), true)))
            val events = mutableListOf<WorkbenchEvent>()
            val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
                ShioriTheme(darkTheme = dark) {
                    ExportAppearanceDialog(state) { event ->
                        events += event
                        if (event is WorkbenchEvent.SetExportAppearance) state = state.copy(appearance = event.appearance)
                    }
                }
            }
            var frame = 0L
            suspend fun settle() { repeat(30) { delay(20); scene.render(++frame * 20_000_000L).close() } }
            fun click(x: Float, y: Float) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
                scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
            }
            fun snapshot() = scene.render(++frame * 20_000_000L).use { image ->
                image.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
            }
            try {
                settle()
                assertFalse(state.appearance.coverLabelEnabled)
                val off = snapshot()
                click(661f, 447f)
                assertTrue(state.appearance.coverLabelEnabled)
                assertEquals("Part {part}", state.appearance.coverLabelTemplate)
                // The demo cover is a real illustration now, so allow the off-thread render a few seconds.
                var on = snapshot()
                repeat(100) {
                    if ((240..570).any { y -> (745..780).any { x -> off.getRGB(x, y) != on.getRGB(x, y) } }) return@repeat
                    settle(); on = snapshot()
                }
                assertTrue((240..570).any { y -> (745..780).any { x -> off.getRGB(x, y) != on.getRGB(x, y) } }, "Enabling changes right-side artwork")
                click(662f, 351f)
                assertEquals(2, state.appearance.firstPartNumber)
                var second = snapshot()
                repeat(100) {
                    if ((240..570).any { y -> (745..780).any { x -> second.getRGB(x, y) != on.getRGB(x, y) } }) return@repeat
                    settle(); second = snapshot()
                }
                assertTrue((240..570).any { y -> (745..780).any { x -> second.getRGB(x, y) != on.getRGB(x, y) } }, "Start numbering changes the printed number")
                click(350f, 254f)
                scene.sendKeyEvent(KeyEvent(key = Key.X, type = KeyEventType.Unknown, codePoint = 'X'.code,
                    nativeEvent = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, 'X')))
                assertEquals("X", state.appearance.title)
                scene.render(++frame * 20_000_000L).close()
                click(350f, 502f)
                scene.sendKeyEvent(KeyEvent(key = Key.Y, type = KeyEventType.Unknown, codePoint = 'Y'.code,
                    nativeEvent = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, 'Y')))
                assertTrue(state.appearance.coverLabelTemplate.contains('Y'))
                scene.render(++frame * 20_000_000L).close()
                click(661f, 447f)
                assertFalse(state.appearance.coverLabelEnabled)
                assertTrue(state.appearance.coverLabelTemplate.contains('Y'), "Turning off retains the draft")
                click(1010f, 151f)
                assertTrue(WorkbenchEvent.CloseExportAppearance in events)
            } finally { scene.close() }
        }
    }

    @Test fun `preview fetches real cover only on demand and closing cancels pending work`() = runBlocking {
        val base = FakeMangaSourceEngine()
        var calls = 0
        var wait = false
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val engine = object : MangaSourceEngine by base {
            override suspend fun fetchPageImage(page: Page): ByteArray {
                calls++
                if (wait) {
                    started.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
                return demoCoverBytes()
            }
        }
        val state = MutableStateFlow(WorkbenchUiState(selectedManga = engine.details("lanterns")))
        val controller = ExportAppearanceController(this, state, engine)
        controller.open()
        assertEquals(0, calls)
        controller.load("chapter")
        withTimeout(3_000) { state.first { it.coverPreviewSource != null } }
        state.update { it.copy(appearance = ExportAppearance(title = "Edited", coverLabelEnabled = true)) }
        assertEquals(1, calls, "Editing does not refetch")
        controller.load("second")
        assertEquals(1, calls, "Changing preview part reuses the manga cover")
        wait = true
        controller.load("second", force = true)
        started.await()
        controller.close()
        withTimeout(3_000) { cancelled.await() }
        assertFalse(state.value.showExportAppearance)
        assertFalse(state.value.coverPreviewLoading)
        assertNull(state.value.coverPreviewSource)
    }

    @Test fun `queued jobs snapshot edited title and optional label settings`() = runBlocking {
        val captured = CompletableDeferred<ExportRequest>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val exporter = object : Exporter {
            override suspend fun export(request: ExportRequest, progress: (ExportProgress) -> Unit): ExportResult {
                captured.complete(request)
                return ExportResult(emptyList())
            }
        }
        try {
            val engine = FakeMangaSourceEngine()
            val manga = engine.details("lanterns")
            val appearance = ExportAppearance("Custom book", true, "Volume {part}")
            val request = ExportRequest(manga, engine.chapters(manga.id).take(2), ExportRoute.SEND_TO_KINDLE, 1,
                java.nio.file.Path.of("/tmp/unused-cover-snapshot"), appearance = appearance)
            val job = ExportJobManager(scope, exporter).enqueue(request)
            assertEquals("Custom book", job.mangaTitle)
            assertEquals(appearance, withTimeout(3_000) { captured.await() }.appearance)
            assertEquals("Volume 02", appearance.labelFor(2, request.chapters.takeLast(1)))
        } finally { scope.cancel() }
    }
}
