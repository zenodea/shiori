package shiori.android.design.images

import android.graphics.BitmapFactory
import androidx.compose.ui.unit.IntSize
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * The one limit for pictures that come from a site. Scaling down while decoding bounds only the result: progressive
 * JPEG keeps every coefficient and lossless WebP every pixel in native memory first, so a file of a few bytes can make
 * Android close the app. Nothing decodes such a picture without asking here.
 */
object UntrustedImage {
    const val MAX_PIXELS = 50_000_000L
    private const val MAX_SIDE = 65_535

    /** More than this is decoded one at a time in the whole app. */
    private const val LARGE_PIXELS = 8_000_000L
    private val large = ReentrantLock(true)

    /** The size, read from the header only; null when this is no picture or one that must not be decoded. */
    fun size(bytes: ByteArray): IntSize? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val size = IntSize(bounds.outWidth, bounds.outHeight)
        return size.takeIf { fits(it.width, it.height) && !hidesLargerJpeg(bytes) }
    }

    /** True when the header can be read and asks for more than is ever decoded. */
    fun isTooLarge(bytes: ByteArray): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0 && size(bytes) == null
    }

    /** Runs [decode] for a picture of [size], alone when it is a large one. Blocks. */
    fun <T> decoding(size: IntSize, decode: () -> T): T =
        if (size.width.toLong() * size.height <= LARGE_PIXELS) decode() else large.withLock(decode)

    private fun fits(width: Int, height: Int) =
        width in 1..MAX_SIDE && height in 1..MAX_SIDE && width.toLong() * height <= MAX_PIXELS

    /** A JPEG can carry others, such as a gain map, which Android decodes with it. Their frame headers count too. */
    private fun hidesLargerJpeg(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return false
        fun at(index: Int) = bytes[index].toInt() and 0xFF
        fun two(index: Int) = (at(index) shl 8) or at(index + 1)
        for (i in 2..bytes.size - 10) {
            if (at(i) != 0xFF) continue
            val marker = at(i + 1)
            // Start of frame: every C0 to CF except the Huffman and arithmetic tables and the reserved one.
            if (marker !in 0xC0..0xCF || marker == 0xC4 || marker == 0xC8 || marker == 0xCC) continue
            val isFrame = two(i + 2) == 8 + 3 * at(i + 9) && at(i + 9) in 1..4 && (at(i + 4) == 8 || at(i + 4) == 12)
            if (isFrame && !fits(two(i + 7), two(i + 5))) return true
        }
        return false
    }
}
