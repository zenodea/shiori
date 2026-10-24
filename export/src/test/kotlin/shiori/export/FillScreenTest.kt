package shiori.export

import shiori.core.KindlePresets
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FillScreenTest {
    private val model = KindlePresets.default
    private val processor = ImageProcessor()

    private fun jpeg(width: Int, height: Int): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply { color = Color.BLACK; fillRect(0, 0, width, height); dispose() }
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpeg", it) }.toByteArray()
    }

    @Test
    fun `narrow pages are centred on a canvas the size of the screen`() {
        val page = ImageIO.read(ByteArrayInputStream(processor.fillScreen(jpeg(model.widthPx - 106, model.heightPx), model, 0.9f)))
        assertEquals(model.widthPx, page.width)
        assertEquals(model.heightPx, page.height)
        assertTrue(Color(page.getRGB(10, model.heightPx / 2)).red > 200, "left bar is white")
        assertTrue(Color(page.getRGB(model.widthPx - 10, model.heightPx / 2)).red > 200, "right bar is white")
        assertTrue(Color(page.getRGB(model.widthPx / 2, 5)).red < 60, "artwork starts at the top, no gap above it")
    }

    @Test
    fun `pages already at screen size are returned unchanged`() {
        val exact = jpeg(model.widthPx, model.heightPx)
        assertSame(exact, processor.fillScreen(exact, model, 0.9f))
    }
}
