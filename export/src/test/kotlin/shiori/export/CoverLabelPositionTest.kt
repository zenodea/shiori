package shiori.export

import shiori.core.CoverLabelPosition
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

class CoverLabelPositionTest {
    private val white = run {
        val image = BufferedImage(400, 600, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply { color = Color.WHITE; fillRect(0, 0, 400, 600); dispose() }
        val bytes = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        EpubImagePage(bytes, 400, 600)
    }

    private fun darkAt(page: EpubImagePage, x: Int, y: Int): Boolean {
        val image = ImageIO.read(ByteArrayInputStream(page.bytes))
        return Color(image.getRGB(x, y)).red < 60
    }

    @Test
    fun `each position draws its band on the matching edge only`() {
        val renderer = CoverRenderer()
        val cases = mapOf(
            CoverLabelPosition.LEFT to listOf(2 to 5),
            CoverLabelPosition.RIGHT to listOf(397 to 5),
            CoverLabelPosition.TOP to listOf(200 to 2),
            CoverLabelPosition.BOTTOM to listOf(200 to 597),
        )
        for ((position, inside) in cases) {
            val labelled = renderer.label(white, "Part 01", position = position)
            inside.forEach { (x, y) -> assertTrue(darkAt(labelled, x, y), "$position band should cover ($x, $y)") }
            assertTrue(!darkAt(labelled, 200, 300), "$position must leave the middle of the cover untouched")
        }
    }
}
