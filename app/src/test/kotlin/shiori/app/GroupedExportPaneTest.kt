package shiori.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import shiori.app.device.KindleDevice
import shiori.app.device.KindleDeviceStatus
import shiori.app.fake.FakeMangaSourceEngine
import shiori.app.ui.*
import shiori.core.ExportRoute
import org.jetbrains.skia.EncodedImageFormat
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

class GroupedExportPaneTest {
    @Test
    fun `grouped controls retain their actions and file scrolling leaves sections fixed`() = runBlocking {
        val engine = FakeMangaSourceEngine()
        val chapters = engine.chapters("lanterns")
        val events = mutableListOf<WorkbenchEvent>()
        val state = WorkbenchUiState(
            selectedManga = engine.details("lanterns"),
            chapters = chapters,
            selectedChapterIds = chapters.map { it.id }.toSet(),
            chaptersPerFile = 1,
            outputDirectory = "~/Downloads/Shiori",
            kindleDeviceStatus = KindleDeviceStatus.Connected(KindleDevice.MassStorage("Demo Kindle", Path.of("/demo"))),
        )
        val scene = ImageComposeScene(width = 320, height = 938, density = Density(1f)) {
            ShioriTheme(darkTheme = false) {
                GroupedExportPane(state, events::add, Modifier.fillMaxSize().background(LocalShioriPalette.current.bg))
            }
        }
        fun click(x: Float, y: Float) {
            scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
            scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))
        }
        fun snapshot(time: Long) = scene.render(time).use { image ->
            image.encodeToData(EncodedImageFormat.PNG)!!.use { ImageIO.read(it.bytes.inputStream()) }
        }
        try {
            scene.render(0L).close()
            val before = snapshot(500_000_000L)
            scene.sendPointerEvent(PointerEventType.Scroll, Offset(160f, 793f), scrollDelta = Offset(0f, 6f))
            repeat(30) { scene.render(520_000_000L + it * 16_666_667L).close() }
            val after = snapshot(1_100_000_000L)
            assertTrue((0 until 698).all { y -> (0 until 320).all { x -> before.getRGB(x, y) == after.getRGB(x, y) } }, "Device, Delivery, Pages, Book, Save to and After export must not scroll with Files")
            assertTrue((748 until 838).any { y -> (20 until 300).any { x -> before.getRGB(x, y) != after.getRGB(x, y) } }, "File rows must scroll")
            click(160f, 474f)
            click(274f, 330f)
            click(274f, 382f)
            click(260f, 565f)
            click(236f, 192f)
            click(80f, 896f)
            click(240f, 896f)
            assertTrue(WorkbenchEvent.OpenExportAppearance in events)
            assertTrue(WorkbenchEvent.SetCropPageMargins(false) in events)
            assertTrue(WorkbenchEvent.SetChaptersPerFile(2) in events)
            assertTrue(WorkbenchEvent.ChooseOutputFolder in events)
            assertTrue(WorkbenchEvent.SetRoute(ExportRoute.USB) in events)
            assertTrue(WorkbenchEvent.OpenPreview in events)
            assertTrue(WorkbenchEvent.StartExport in events)
        } finally { scene.close() }
    }
}
