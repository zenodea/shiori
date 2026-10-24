package shiori.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import shiori.app.ui.ExtensionItem
import shiori.app.ui.ExtensionStatus
import shiori.app.ui.LocalShioriPalette
import shiori.app.ui.ShioriTheme
import shiori.app.ui.RepositoryItem
import shiori.app.ui.WorkbenchDialogs
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchUiState
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorkbenchDialogLayoutTest {
    @Test
    fun `repository dialog is bounded and scrolling catalog leaves controls fixed`() {
        listOf(false, true).forEach { dark ->
            val state = WorkbenchUiState(
                showRepositoryManager = true,
                repositories = listOf(RepositoryItem("repo", "Test repository", "https://example.org/index.json")),
                extensions = List(140) { index ->
                    ExtensionItem("source-$index", "Source ${index + 1}", "en", "repo", sourceId = "source-$index", status = ExtensionStatus.AVAILABLE)
                },
            )
            val events = mutableListOf<WorkbenchEvent>()
            val scene = ImageComposeScene(width = 1280, height = 820, density = Density(1f)) {
                ShioriTheme(darkTheme = dark) {
                    Box(Modifier.fillMaxSize().background(LocalShioriPalette.current.bg)) {
                        WorkbenchDialogs(state, events::add)
                    }
                }
            }
            try {
                scene.render(0L).close()
                val before = snapshot(scene, 500_000_000L)
                val surface = if (dark) 0xFF21161A.toInt() else 0xFFFFFAFB.toInt()
                // A 680px centered sheet in a 1280px viewport, not a full-width surface.
                assertEquals(surface, before.getRGB(302, 160))
                assertEquals(surface, before.getRGB(977, 160))
                assertTrue(before.getRGB(290, 160) != surface)
                assertTrue(before.getRGB(990, 160) != surface)
                scene.sendPointerEvent(PointerEventType.Scroll, Offset(640f, 560f), scrollDelta = Offset(0f, 8f))
                for (frame in 1..30) scene.render(500_000_000L + frame * 16_666_667L).close()
                val after = snapshot(scene, 1_100_000_000L)
                assertTrue(regionsEqual(before, after, 320, 75, 960, 395), "Header, repositories and filters must stay fixed")
                assertTrue(!regionsEqual(before, after, 330, 500, 900, 700), "Only the extension list should move")
                scene.sendPointerEvent(PointerEventType.Press, Offset(10f, 10f))
                scene.sendPointerEvent(PointerEventType.Release, Offset(10f, 10f))
                assertTrue(WorkbenchEvent.CloseRepositoryManager in events, "Outside click must still dismiss the bounded dialog")
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun `extension loading preserves fixed dialog height in both themes and short windows`() {
        for (dark in listOf(false, true)) for (height in listOf(820, 560)) {
            val images = listOf(false, true).map { loading ->
                val scene = ImageComposeScene(width = 1280, height = height, density = Density(1f)) {
                    ShioriTheme(darkTheme = dark) {
                        Box(Modifier.fillMaxSize().background(LocalShioriPalette.current.bg)) {
                            WorkbenchDialogs(WorkbenchUiState(showRepositoryManager = true, repositoriesLoading = loading)) {}
                        }
                    }
                }
                try { scene.render(0).close(); snapshot(scene, 500_000_000L) } finally { scene.close() }
            }
            val surface = if (dark) 0xFF21161A.toInt() else 0xFFFFFAFB.toInt()
            val expectedTop = (height - minOf(600, height - 48)) / 2
            for (image in images) {
                assertEquals(surface, image.getRGB(640, expectedTop + 2))
                assertTrue(image.getRGB(640, expectedTop - 2) != surface)
                assertEquals(surface, image.getRGB(640, height - expectedTop - 3))
            }
            assertTrue(regionsEqual(images[0], images[1], 320, expectedTop + 24, 960, expectedTop + 290), "Loading must not shift search/filters")
        }
    }

    @Test
    fun `every modal retains its width cap on wide windows`() {
        val cases = listOf(
            WorkbenchUiState(showRepositoryManager = true) to 680,
            WorkbenchUiState(showRepositoryTrustWarning = true) to 460,
            WorkbenchUiState(showRangeDialog = true) to 460,
            WorkbenchUiState(showPreview = true) to 880,
            WorkbenchUiState(showExportProgress = true) to 560,
            WorkbenchUiState(showCloseWithExportsWarning = true) to 520,
            WorkbenchUiState(showSettings = true) to 520,
            WorkbenchUiState(showExportAppearance = true, selectedManga = shiori.core.Manga("m", "s", "Manga", url = "test://manga")) to 840,
        )
        cases.forEach { (state, width) ->
            val scene = ImageComposeScene(width = 1512, height = 818, density = Density(1f)) {
                ShioriTheme(darkTheme = false) {
                    Box(Modifier.fillMaxSize().background(LocalShioriPalette.current.bg)) {
                        WorkbenchDialogs(state) {}
                    }
                }
            }
            try {
                scene.render(0L).close()
                val image = snapshot(scene, 500_000_000L)
                val left = (1512 - width) / 2
                val right = left + width
                val surface = 0xFFFFFAFB.toInt()
                assertEquals(surface, image.getRGB(left + 2, 409), "Left edge for ${width}px dialog")
                assertEquals(surface, image.getRGB(right - 3, 409), "Right edge for ${width}px dialog")
                assertTrue(image.getRGB(left - 10, 409) != surface)
                assertTrue(image.getRGB(right + 10, 409) != surface)
            } finally {
                scene.close()
            }
        }
    }

    private fun snapshot(scene: ImageComposeScene, time: Long): BufferedImage =
        scene.render(time).use { image ->
            image.encodeToData(EncodedImageFormat.PNG)!!.use { data ->
                ImageIO.read(data.bytes.inputStream())
            }
        }

    private fun regionsEqual(a: BufferedImage, b: BufferedImage, left: Int, top: Int, right: Int, bottom: Int): Boolean =
        (top until bottom).all { y -> (left until right).all { x -> a.getRGB(x, y) == b.getRGB(x, y) } }
}
