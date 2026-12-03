package shiori.android.reader

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.testing.png
import shiori.android.testing.progressiveJpeg
import shiori.android.testing.webp
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

internal fun image(width: Int, height: Int, format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG, color: Int = Color.LTGRAY): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val random = Random(width)
    bitmap.eraseColor(color)
    repeat(2000) { bitmap.setPixel(random.nextInt(width), random.nextInt(height), random.nextInt()) }
    return ByteArrayOutputStream().also { bitmap.compress(format, 90, it) }.toByteArray()
}

/** On the oldest Android, where parts are decoded with an older call, and on a current one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 36])
class PageDecoderTest {
    private val box = { _: IntSize -> IntSize(480, 720) }

    @Test fun `decodes to the size it is shown at`() {
        val page = PageDecoder.decode(image(2000, 3000), box)
        assertEquals(IntSize(2000, 3000), page.size)
        assertEquals(IntSize(480, 720), IntSize(page.bitmap.width, page.bitmap.height))
    }

    @Test fun `never enlarges`() {
        val page = PageDecoder.decode(image(60, 90), box)
        assertEquals(IntSize(60, 90), IntSize(page.bitmap.width, page.bitmap.height))
    }

    @Test fun `samples a very tall image down to the screen`() {
        val page = PageDecoder.decode(image(800, 12_000), box)
        assertEquals(IntSize(48, 720), IntSize(page.bitmap.width, page.bitmap.height))
    }

    @Test fun `damaged images are an error`() {
        val bytes = image(200, 300)
        assertFailsWith<DamagedImageException> { PageDecoder.decode(byteArrayOf(), box) }
        assertFailsWith<DamagedImageException> { PageDecoder.decode("<html>no</html>".encodeToByteArray(), box) }
        assertFailsWith<DamagedImageException> { PageDecoder.decode(bytes.copyOf(40), box) }
    }

    @Test fun `a page too large to decode is an error, a long strip is not`() {
        listOf(png(10_000, 10_000), webp(16_383, 16_383), progressiveJpeg(65_500, 65_500)).forEach { bytes ->
            assertFailsWith<DamagedImageException> { PageDecoder.decode(bytes, box) }
        }
        assertNull(PageDecoder.region(png(10_000, 10_000), IntSize(10_000, 10_000), IntRect(0, 0, 100, 100), 1))
        assertEquals(IntSize(800, 30_000), PageDecoder.decode(png(800, 30_000), box).size)
        assertNotNull(PageDecoder.region(png(800, 30_000), IntSize(800, 30_000), IntRect(0, 0, 800, 1_000), 1))
    }

    @Test fun `decodes a part for zooming, in every format`() {
        for (format in listOf(Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.PNG)) {
            val part = assertNotNull(PageDecoder.region(image(2000, 3000, format), IntSize(2000, 3000), IntRect(0, 0, 1000, 500), 2), "$format")
            assertEquals(IntSize(500, 250), IntSize(part.width, part.height))
        }
    }
}
