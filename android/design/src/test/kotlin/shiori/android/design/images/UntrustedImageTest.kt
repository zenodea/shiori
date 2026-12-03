package shiori.android.design.images

import android.graphics.BitmapFactory
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import shiori.android.testing.png
import shiori.android.testing.progressiveJpeg
import shiori.android.testing.webp
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class UntrustedImageTest {
    @Test fun `pages of every real shape are fine`() {
        listOf(1_600 to 2_400, 800 to 30_000, 7_000 to 7_000, 30_000 to 800, 1 to 1).forEach { (w, h) ->
            listOf(png(w, h), progressiveJpeg(w, h)).forEach { assertEquals("$w x $h", IntSize(w, h), UntrustedImage.size(it)) }
            assertFalse(UntrustedImage.isTooLarge(png(w, h)))
        }
        assertEquals(IntSize(5_000, 5_000), UntrustedImage.size(webp(5_000, 5_000)))
    }

    @Test fun `what would take gigabytes to decode is refused by its header`() {
        val bombs = listOf(webp(16_383, 16_383), progressiveJpeg(30_000, 30_000), progressiveJpeg(65_500, 65_500), png(400, 150_000), png(1, 70_000))
        bombs.forEach { bytes ->
            assertNull(UntrustedImage.size(bytes))
            assertTrue(UntrustedImage.isTooLarge(bytes))
        }
        assertNull(UntrustedImage.size("<html>".encodeToByteArray()))
        assertFalse(UntrustedImage.isTooLarge("<html>".encodeToByteArray()))
        assertNull(UntrustedImage.size(byteArrayOf()))
        assertNull(UntrustedImage.size(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }

    @Test fun `a picture inside a JPEG counts too`() {
        assertNotNull(UntrustedImage.size(progressiveJpeg(100, 100) + progressiveJpeg(100, 100)))
        val hidden = progressiveJpeg(100, 100) + progressiveJpeg(65_500, 65_500)
        assertNull(UntrustedImage.size(hidden))
        assertTrue(UntrustedImage.isTooLarge(hidden))
    }

    @Test fun `the test picture is a whole one`() {
        assertEquals(300, BitmapFactory.decodeByteArray(webp(300, 200), 0, webp(300, 200).size).width)
    }

    @Test fun `large pictures are decoded one at a time, small ones side by side`() {
        assertEquals(1, mostAtOnce(IntSize(5_000, 5_000)))
        assertEquals(3, mostAtOnce(IntSize(1_600, 2_400)))
    }

    private fun mostAtOnce(size: IntSize): Int {
        val running = AtomicInteger()
        val most = AtomicInteger()
        val all = CountDownLatch(3)
        val threads = Executors.newFixedThreadPool(3)
        repeat(3) {
            threads.submit {
                UntrustedImage.decoding(size) {
                    most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
                    all.countDown()
                    all.await(300, TimeUnit.MILLISECONDS)
                    running.decrementAndGet()
                }
            }
        }
        threads.shutdown()
        assertTrue(threads.awaitTermination(10, TimeUnit.SECONDS))
        return most.get()
    }
}
