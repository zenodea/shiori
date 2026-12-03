package shiori.android.reader

import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.os.Build
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import shiori.android.design.images.UntrustedImage
import java.io.IOException
import java.nio.ByteBuffer

/** The bytes are not an image that can be shown. */
internal class DamagedImageException : IOException()

/** [size] is what is shown: the whole image, or what is left of it at [offset] without its margins. */
internal class DecodedPage(val size: IntSize, val bitmap: Bitmap, val offset: IntOffset = IntOffset.Zero, val whole: IntSize = size)

/** Decodes pages no larger than they are shown. Slow: never call it on the main thread. */
internal object PageDecoder {
    /** More than this is never decoded at once when an image cannot be decoded in parts. */
    private const val MAX_WHOLE_PIXELS = 16_000_000L

    /** [box] gives the space for an image of that size. */
    fun decode(bytes: ByteArray, box: (IntSize) -> IntSize, trim: Boolean = false): DecodedPage = try {
        attempt(bytes, trim, box)
    } catch (_: OutOfMemoryError) {
        try {
            attempt(bytes, trim) { size -> box(size).let { IntSize(it.width / 2, it.height / 2) } }
        } catch (_: OutOfMemoryError) {
            throw DamagedImageException()
        }
    }

    private fun attempt(bytes: ByteArray, trim: Boolean, box: (IntSize) -> IntSize): DecodedPage = try {
        UntrustedImage.decoding(bounds(bytes)) {
            withImageDecoder(bytes, if (trim) margins(bytes) else null) { size -> target(size, box(size)) }
        }
    } catch (_: Exception) {
        throw DamagedImageException()
    }

    private fun bounds(bytes: ByteArray): IntSize = UntrustedImage.size(bytes) ?: throw DamagedImageException()

    /** Never larger than the image: the rest is done when drawing. */
    private fun target(image: IntSize, box: IntSize): IntSize {
        val fitted = fit(image, IntSize(box.width.coerceAtLeast(1), box.height.coerceAtLeast(1)))
        return if (fitted.width >= image.width || fitted.height >= image.height) image else fitted
    }

    private fun margins(bytes: ByteArray): Margins? {
        val small = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / 480).coerceAtLeast(1))
        }
        return findMargins(small).also { small.recycle() }
    }

    private fun withImageDecoder(bytes: ByteArray, margins: Margins?, target: (IntSize) -> IntSize): DecodedPage {
        var whole = IntSize.Zero
        var shown = IntRect.Zero
        // Throws when the file ends too early.
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            whole = IntSize(info.size.width, info.size.height)
            shown = margins?.of(whole) ?: IntRect(IntOffset.Zero, whole)
            val size = target(shown.size)
            val scale = size.width / shown.width.toFloat()
            val scaled = if (size == shown.size) whole else IntSize((whole.width * scale).roundToInt().coerceAtLeast(1), (whole.height * scale).roundToInt().coerceAtLeast(1))
            if (scaled != whole) decoder.setTargetSize(scaled.width, scaled.height)
            if (shown.size != whole) {
                val x = scaled.width / whole.width.toFloat()
                val y = scaled.height / whole.height.toFloat()
                val left = (shown.left * x).roundToInt().coerceIn(0, scaled.width - 1)
                val top = (shown.top * y).roundToInt().coerceIn(0, scaled.height - 1)
                decoder.crop = Rect(left, top, (shown.right * x).roundToInt().coerceIn(left + 1, scaled.width), (shown.bottom * y).roundToInt().coerceIn(top + 1, scaled.height))
            }
        }
        return DecodedPage(shown.size, bitmap, shown.topLeft, whole)
    }

    /** One part of the image, [sample] times smaller; null when there is nothing better to show. */
    fun region(bytes: ByteArray, size: IntSize, part: IntRect, sample: Int): Bitmap? = try {
        // A turned photo (EXIF) is decoded turned as a whole but not in parts.
        if (bounds(bytes) != size) null else UntrustedImage.decoding(size) { decodeRegion(bytes, part, sample) ?: cut(bytes, size, part, sample) }
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }

    private fun decodeRegion(bytes: ByteArray, part: IntRect, sample: Int): Bitmap? = try {
        @Suppress("DEPRECATION")
        val decoder = if (Build.VERSION.SDK_INT >= 31) {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        } else {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.HARDWARE
        }
        decoder.decodeRegion(Rect(part.left, part.top, part.right, part.bottom), options).also { decoder.recycle() }
    } catch (_: IOException) {
        null // A format without partial decoding, such as GIF.
    }

    private fun cut(bytes: ByteArray, size: IntSize, part: IntRect, sample: Int): Bitmap? {
        var whole = sample
        while (size.width.toLong() / whole * (size.height / whole) > MAX_WHOLE_PIXELS) whole *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = whole }) ?: return null
        val x = bitmap.width.toFloat() / size.width
        val y = bitmap.height.toFloat() / size.height
        val left = (part.left * x).toInt().coerceIn(0, bitmap.width - 1)
        val top = (part.top * y).toInt().coerceIn(0, bitmap.height - 1)
        return Bitmap.createBitmap(
            bitmap, left, top,
            (part.width * x).toInt().coerceIn(1, bitmap.width - left),
            (part.height * y).toInt().coerceIn(1, bitmap.height - top),
        )
    }
}
