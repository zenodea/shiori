package shiori.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ShioriAppIconTest {
    @Test
    fun `packaging iconset includes all retina sizes with transparent padding`() {
        val directory = java.nio.file.Files.createTempDirectory("shiori-icons").toFile()
        try {
            writePackagingIcons(directory)
            for (size in listOf(16, 32, 128, 256, 512)) for (scale in listOf(1, 2)) {
                val suffix = if (scale == 1) "" else "@2x"
                val image = javax.imageio.ImageIO.read(java.io.File(directory, "Shiori.iconset/icon_${size}x$size$suffix.png"))
                assertEquals(size * scale, image.width)
                assertEquals(size * scale, image.height)
                assertEquals(0, image.getRGB(0, 0) ushr 24)
                assertTrue(image.getRGB(image.width / 2, image.height / 2) ushr 24 > 0)
            }
            val linuxIcon = javax.imageio.ImageIO.read(java.io.File(directory, "shiori.png"))
            assertEquals(512, linuxIcon.width)
        } finally { directory.deleteRecursively() }
    }

    @Test
    fun `renders svg icon as png for window and taskbar`() {
        val icon = renderShioriAppIcon()

        assertEquals(256, icon.taskbarImage.width)
        assertEquals(256, icon.taskbarImage.height)
        assertTrue(icon.taskbarImage.getRGB(128, 128) ushr 24 > 0)
        assertNotNull(icon.painter)
        // All four cardinal points must contain the ring, not a clipped quadrant.
        val rose = 0xFFB4436A.toInt()
        listOf(128 to 20, 235 to 128, 128 to 235, 20 to 128).forEach { (x, y) ->
            assertEquals(rose, icon.taskbarImage.getRGB(x, y), "Ring at ($x, $y)")
        }
        listOf(0 to 0, 128 to 0, 255 to 128, 128 to 255, 0 to 128).forEach { (x, y) ->
            assertEquals(0, icon.taskbarImage.getRGB(x, y) ushr 24, "Transparent Dock padding at ($x, $y)")
        }
        val artifact = java.io.File("build/reports/icon/shiori-taskbar.png")
        artifact.parentFile.mkdirs()
        javax.imageio.ImageIO.write(icon.taskbarImage, "png", artifact)
    }
}
