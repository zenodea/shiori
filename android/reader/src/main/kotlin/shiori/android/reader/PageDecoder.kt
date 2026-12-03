package shiori.android.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import java.io.IOException
import java.nio.ByteBuffer

/** The bytes are not an image that can be shown. */
internal class DamagedImageException : IOException()

internal class DecodedPage(val size: IntSize, val bitmap: Bitmap)

/** Decodes pages no larger than they are shown. Slow: never call it on the main thread. */
internal object PageDecoder {
    /** More than this is never decoded at once when an image cannot be decoded in parts. */
    private const val MAX_WHOLE_PIXELS = 16_000_000L

    /** [box] gives the space for an image of that size. */
    fun decode(bytes: ByteArray, box: (IntSize) -> IntSize): DecodedPage = try {
        attempt(bytes, box)
    } catch (_: OutOfMemoryError) {
        try {
            attempt(bytes) { size -> box(size).let { IntSize(it.width / 2, it.height / 2) } }
        } catch (_: OutOfMemoryError) {
            throw DamagedImageException()
        }
    }

    private fun attempt(bytes: ByteArray, box: (IntSize) -> IntSize): DecodedPage {
        val raw = bounds(bytes)
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                withImageDecoder(bytes) { size -> target(size, box(size)) }
            } else {
                DecodedPage(raw, withBitmapFactory(bytes, raw, target(raw, box(raw))))
            }
        } catch (_: Exception) {
            throw DamagedImageException()
        }
    }

    private fun bounds(bytes: ByteArray): IntSize {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) throw DamagedImageException()
        return IntSize(options.outWidth, options.outHeight)
    }

    /** Never larger than the image: the rest is done when drawing. */
    private fun target(image: IntSize, box: IntSize): IntSize {
        val fitted = fit(image, IntSize(box.width.coerceAtLeast(1), box.height.coerceAtLeast(1)))
        return if (fitted.width >= image.width || fitted.height >= image.height) image else fitted
    }

    @RequiresApi(28)
    private fun withImageDecoder(bytes: ByteArray, target: (IntSize) -> IntSize): DecodedPage {
        var full = IntSize.Zero
        // Throws when the file ends too early.
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            full = IntSize(info.size.width, info.size.height)
            val size = target(full)
            if (size != full) decoder.setTargetSize(size.width, size.height)
        }
        return DecodedPage(full, bitmap)
    }

    private fun withBitmapFactory(bytes: ByteArray, size: IntSize, target: IntSize): Bitmap {
        var sample = 1
        while (size.width / (sample * 2) >= target.width && size.height / (sample * 2) >= target.height) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (target.width < size.width / sample) {
                // Scales to exactly the wanted width.
                inDensity = size.width / sample
                inTargetDensity = target.width
            }
            inPreferredConfig = Bitmap.Config.HARDWARE
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options.apply { inPreferredConfig = Bitmap.Config.ARGB_8888 })
            ?: throw DamagedImageException()
    }

    /** One part of the image, [sample] times smaller; null when there is nothing better to show. */
    fun region(bytes: ByteArray, size: IntSize, part: IntRect, sample: Int): Bitmap? = try {
        // A turned photo (EXIF) is decoded turned as a whole but not in parts.
        if (bounds(bytes) != size) null else decodeRegion(bytes, part, sample) ?: cut(bytes, size, part, sample)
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
