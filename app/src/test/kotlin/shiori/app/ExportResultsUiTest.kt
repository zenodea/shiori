package shiori.app

import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import shiori.app.device.KindleDevice
import shiori.app.device.KindleDeviceStatus
import shiori.app.fake.demoCoverBytes
import shiori.app.ui.*
import shiori.core.Chapter
import shiori.core.ExportPlan
import shiori.core.ExportRoute
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.nio.file.Path
import kotlin.test.*

class ExportResultsUiTest {
    private val connected = KindleDeviceStatus.Connected(KindleDevice.MassStorage("My Kindle", Path.of("/test/documents")))
    private val chapters = (149..232).map { Chapter("chapter-$it", "manga", it.toDouble(), "Chapter $it") }
    private val job = ExportJobUiState("job", "manga", "A Journey Beyond the Clouds", ExportUiStatus.COMPLETE, "/Users/Reader/Documents/Manga exports/Ready for Kindle", parts = ExportPlan.planParts(chapters, 20), files = List(5) { index -> ExportJobFile("Manga — Part ${index + 1} — Chapters ${149 + index * 20}–${minOf(168 + index * 20, 232)}.azw3", 104815657) }, coverUrl = "https://example.test/cover.jpg", route = ExportRoute.USB)
    private val states = listOf(
        Triple("disconnected", KindleDeviceStatus.Disconnected, null),
        Triple("busy", KindleDeviceStatus.Unavailable(shiori.app.device.deviceBusyMessage(shiori.app.device.MtpDeviceHolder(333, "ptpcamerad"))), null),
        Triple("missing-tools", KindleDeviceStatus.Unavailable(shiori.app.device.MtpCliToolsLocator().helpText()), null),
        Triple("connected", connected, null),
        Triple("copying", connected, KindleCopyUiState(KindleCopyStatus.COPYING, 1, 5, job.files[1].name, 0.4)),
        Triple("copied", connected, KindleCopyUiState(KindleCopyStatus.COMPLETE, 5, 5)),
        Triple("failed", connected, KindleCopyUiState(KindleCopyStatus.FAILED, 1, 5, error = "Connection lost while copying")),
        Triple("cancelled", connected, KindleCopyUiState(KindleCopyStatus.CANCELLED, 1, 5)),
    )

    @Test fun `Kindle strip switches state and dispatches only the current action in both themes`() {
        for (dark in listOf(false, true)) {
            var device by mutableStateOf<KindleDeviceStatus>(KindleDeviceStatus.Disconnected)
            var copy by mutableStateOf<KindleCopyUiState?>(null)
            val events = mutableListOf<WorkbenchEvent>()
            val scene = ImageComposeScene(width = 512, height = 76, density = Density(1f)) {
                ShioriTheme(darkTheme = dark) { KindleResultStrip(job, device, copy, events::add) }
            }
            try {
                states.forEachIndexed { index, (name, status, transfer) ->
                    device = status; copy = transfer
                    scene.render(index * 100_000_000L).close()
                    events.clear()
                    click(scene, 478f, 26f)
                    val expected = when (name) {
                        "disconnected", "busy", "missing-tools" -> WorkbenchEvent.RetryKindleConnection
                        "copying" -> WorkbenchEvent.CancelKindleCopy(job.id)
                        "copied" -> null
                        else -> WorkbenchEvent.CopyJobToKindle(job.id)
                    }
                    assertEquals(listOfNotNull(expected), events, "$dark/$name")
                }
            } finally { scene.close() }
        }
        assertEquals("Kindle busy", kindleStripPresentation(job, states[1].second, null).text)
        assertTrue(kindleStripPresentation(job, states[1].second, null).detail!!.contains("ptpcamerad"))
        assertTrue(kindleStripPresentation(job, states[2].second, null).detail!!.contains("brew install libmtp"))
        assertEquals("Copy 1 file", kindleStripPresentation(job.copy(files = job.files.take(1)), connected, null).action)
        assertEquals("Copying 2 of 5…", kindleStripPresentation(job, connected, states[4].third).text)
        assertEquals(0.28f, copyProgress(states[4].third!!), 0.001f)
    }

    @Test fun `popover state switching keeps geometry and routes cancel copy clear and retry actions`() {
        for (dark in listOf(false, true)) {
            var state by mutableStateOf(WorkbenchUiState(exportJobs = listOf(job), kindleDeviceStatus = connected))
            val events = mutableListOf<WorkbenchEvent>()
            val sizes = mutableListOf<IntSize>()
            val scene = ImageComposeScene(width = 348, height = 420, density = Density(1f)) {
                ShioriTheme(darkTheme = dark) {
                    CompositionLocalProvider(LocalPopoverSizeObserver provides { _, size -> sizes += size }) { ExportJobsPanel(state, events::add) }
                }
            }
            try {
                scene.render(0).close()
                click(scene, 230f, 40f)
                assertEquals(WorkbenchEvent.CopyJobToKindle(job.id), events.last())
                state = state.copy(kindleCopyStates = mapOf(job.id to states[4].third!!))
                scene.render(100_000_000L).close(); events.clear()
                click(scene, 320f, 40f)
                assertEquals(WorkbenchEvent.CancelKindleCopy(job.id), events.last())
                events.clear(); click(scene, 280f, 95f)
                assertTrue(events.isEmpty(), "Clear finished cannot dismiss an active copy")
                state = state.copy(kindleCopyStates = mapOf(job.id to states[5].third!!))
                scene.render(200_000_000L).close(); events.clear()
                click(scene, 280f, 95f)
                assertEquals(listOf<WorkbenchEvent>(WorkbenchEvent.DismissExportJob(job.id)), events)
                state = state.copy(exportJobs = listOf(job.copy(status = ExportUiStatus.RUNNING)), kindleCopyStates = emptyMap())
                scene.render(300_000_000L).close(); events.clear(); click(scene, 320f, 40f)
                assertEquals(WorkbenchEvent.CancelExportJob(job.id), events.last())
                state = state.copy(exportJobs = listOf(job.copy(status = ExportUiStatus.FAILED, error = "Source unavailable")))
                scene.render(400_000_000L).close(); events.clear(); click(scene, 320f, 40f)
                audit(scene, "retry-menu-$dark", 500_000_000L); click(scene, 240f, 90f)
                assertTrue(WorkbenchEvent.RetryExportJob(job.id) in events, "Failed exports offer snapshot Retry: $events")
                state = state.copy(exportJobs = listOf(job), kindleCopyStates = mapOf(job.id to states[6].third!!))
                audit(scene, "copy-failed-state-$dark", 1_100_000_000L); events.clear(); click(scene, 320f, 40f)
                audit(scene, "retry-copy-menu-$dark", 1_700_000_000L); click(scene, 240f, 90f)
                assertTrue(WorkbenchEvent.CopyJobToKindle(job.id) in events, "Failed copies offer Retry: $events")
                assertTrue(sizes.all { it == sizes.first() })
                assertEquals(348, sizes.first().width)
            } finally { scene.close() }
        }
    }

    @Test fun `all result states render both themes and retain release cached covers`() {
        val bytes = System.getenv("SHIORI_EXPORT_UI_COVER")?.let { File(it).readBytes() } ?: demoCoverBytes()
        val bitmap = Image.makeFromEncoded(bytes).toComposeImageBitmap()
        for (theme in listOf(ThemePreference.LIGHT, ThemePreference.DARK)) {
            var state by mutableStateOf(WorkbenchUiState(exportJobs = listOf(job), activeExportJobId = job.id, exportStatus = ExportUiStatus.COMPLETE, showExportProgress = true, themePreference = theme, remoteImages = mapOf(job.coverUrl!! to bitmap)))
            val events = mutableListOf<WorkbenchEvent>()
            val dialog = ImageComposeScene(width = 1000, height = 820, density = Density(1f)) { ShioriTheme(darkTheme = theme == ThemePreference.DARK) { ExportCompleteDialog(state, events::add) } }
            try {
                states.forEachIndexed { index, (name, device, copy) ->
                    state = state.copy(kindleDeviceStatus = device, kindleCopyStates = copy?.let { mapOf(job.id to it) } ?: emptyMap())
                    audit(dialog, "dialog-$name-${theme.name.lowercase()}", index * 1_000_000_000L)
                    if (device is KindleDeviceStatus.Unavailable) {
                        val statusLine = ImageComposeScene(width = 280, height = 120, density = Density(1f)) { ShioriTheme(darkTheme = theme == ThemePreference.DARK) { KindleConnectionStatusLine(device) } }
                        try { audit(statusLine, "connection-$name-${theme.name.lowercase()}", 0) } finally { statusLine.close() }
                    }
                    val popover = ImageComposeScene(width = 348, height = 420, density = Density(1f)) { ShioriTheme(darkTheme = theme == ThemePreference.DARK) { ExportJobsPanel(state, {}) } }
                    try { audit(popover, "popover-$name-${theme.name.lowercase()}", 0) } finally { popover.close() }
                }
                listOf("english" to "A Very Long Manga Title About an Unexpected Journey Beyond the Clouds and Back Again", "cjk" to "異世界で出会った仲間たちと始める終わりのない冒険の物語・最終章特別完全版").forEachIndexed { index, (label, title) ->
                    state = state.copy(exportJobs = listOf(job.copy(mangaTitle = title)), kindleDeviceStatus = connected, kindleCopyStates = emptyMap())
                    audit(dialog, "dialog-long-$label-${theme.name.lowercase()}", (9L + index) * 1_000_000_000L)
                    val longTitle = ImageComposeScene(width = 348, height = 150, density = Density(1f)) { ShioriTheme(darkTheme = theme == ThemePreference.DARK) { ExportJobsPanel(state, {}) } }
                    try { audit(longTitle, "popover-long-$label-${theme.name.lowercase()}", 0) } finally { longTitle.close() }
                }
                state = state.copy(exportJobs = listOf(job.copy(route = ExportRoute.SEND_TO_KINDLE, files = job.files.map { it.copy(name = it.name.replace(".azw3", ".epub")) })), remoteImages = emptyMap())
                audit(dialog, "dialog-epub-fallback-${theme.name.lowercase()}", 11_000_000_000L)
                // No new cover fetch for copy-state changes; same cached URL retained once.
                assertEquals(1, events.filterIsInstance<WorkbenchEvent.LoadRemoteImage>().size)
            } finally { dialog.close() }
            assertEquals(1, events.filterIsInstance<WorkbenchEvent.ReleaseRemoteImage>().size)
            val mixedJobs = listOf(job.copy(id = "running", status = ExportUiStatus.RUNNING, totalPages = 100, completedPages = 45), job.copy(id = "queued", status = ExportUiStatus.QUEUED), job, job.copy(id = "failed-export", status = ExportUiStatus.FAILED, error = "Source rate limited"), job.copy(id = "cancelled-export", status = ExportUiStatus.CANCELLED), job.copy(id = "last"))
            val mixed = state.copy(exportJobs = mixedJobs, remoteImages = mapOf(job.coverUrl to bitmap), kindleCopyStates = emptyMap())
            val panel = ImageComposeScene(width = 348, height = 420, density = Density(1f)) { ShioriTheme(darkTheme = theme == ThemePreference.DARK) { ExportJobsPanel(mixed, {}) } }
            try { audit(panel, "popover-mixed-${theme.name.lowercase()}", 0) } finally { panel.close() }
            val empty = ImageComposeScene(width = 348, height = 150, density = Density(1f)) { ShioriTheme(darkTheme = theme == ThemePreference.DARK) { ExportJobsPanel(state.copy(exportJobs = emptyList(), kindleDeviceStatus = KindleDeviceStatus.Disconnected), {}) } }
            try { audit(empty, "popover-empty-${theme.name.lowercase()}", 0) } finally { empty.close() }
        }
    }

    @Test fun `short dialog scrolls only file rows and keeps Done reachable`() {
        for (theme in listOf(ThemePreference.LIGHT, ThemePreference.DARK)) {
            val many = job.copy(files = List(12) { i -> job.files.first().copy(name = "Part ${i + 1}.azw3") })
            val state = WorkbenchUiState(exportJobs = listOf(many), activeExportJobId = job.id, exportStatus = ExportUiStatus.COMPLETE, kindleDeviceStatus = connected)
            val events = mutableListOf<WorkbenchEvent>()
            val scene = ImageComposeScene(width = 640, height = 560, density = Density(1f)) { ShioriTheme(darkTheme = theme == ThemePreference.DARK) { ExportCompleteDialog(state, events::add) } }
            fun pixels(time: Long) = scene.render(time).use { image -> image.encodeToData(EncodedImageFormat.PNG)!!.use { javax.imageio.ImageIO.read(it.bytes.inputStream()) } }
            try {
                audit(scene, "dialog-short-before-${theme.name.lowercase()}", 0)
                val before = pixels(600_000_000L)
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(300f, 260f), scrollDelta = Offset(0f, 30f))
                audit(scene, "dialog-short-after-${theme.name.lowercase()}", 700_000_000L)
                val after = pixels(1_300_000_000L)
                assertTrue((48..590).all { x -> (50..145).all { y -> before.getRGB(x, y) == after.getRGB(x, y) } }, "Cover/header must not scroll")
                assertTrue((60..570).any { x -> (180..285).any { y -> before.getRGB(x, y) != after.getRGB(x, y) } }, "File rows must scroll")
                click(scene, 536f, 487f)
                assertTrue(WorkbenchEvent.CloseExportProgress in events, "Done remains visible in a short window: $events")
            } finally { scene.close() }
        }
        assertEquals("Part 01" to "Ch 1", exportFileLabels(job.copy(files = listOf(ExportJobFile("Name — Part 01 — Chapters 001–001.epub", 1))), 0))
    }

    private fun click(scene: ImageComposeScene, x: Float, y: Float) {
        scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
        scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
    }
    private fun audit(scene: ImageComposeScene, name: String, time: Long) {
        scene.render(time).close()
        kotlinx.coroutines.runBlocking {
            repeat(4) { index ->
                kotlinx.coroutines.delay(20)
                scene.render(time + (index + 1) * 100_000_000L).close()
            }
        }
        scene.render(time + 500_000_000L).use { image ->
            System.getenv("SHIORI_EXPORT_UI_AUDIT")?.let { directory ->
                val file = File(directory, "$name.png"); file.parentFile.mkdirs()
                image.encodeToData(EncodedImageFormat.PNG)!!.use { file.writeBytes(it.bytes) }
            }
        }
    }
}
