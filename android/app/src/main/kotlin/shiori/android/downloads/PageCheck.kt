package shiori.android.downloads

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.os.Build
import shiori.app.library.imageExtensionOrNull
import java.io.IOException
import java.nio.ByteBuffer

internal class BadImageException(cause: Throwable? = null) : Exception("Not a whole picture", cause)

/**
 * Throws unless [bytes] are a whole picture: error pages and pages cut off in transfer must not
 * become part of a saved chapter. Decodes small, so a long page costs little memory.
 */
internal fun checkPageImage(bytes: ByteArray) {
    val format = imageExtensionOrNull(bytes) ?: throw BadImageException()
    // Formats this Android version cannot decode are taken by their header.
    if (format == "jxl" || (format == "avif" && Build.VERSION.SDK_INT < 31)) return
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / CHECK_SIZE).coerceAtLeast(1))
        }.recycle()
    } catch (error: IOException) {
        throw BadImageException(error)
    }
}

/** Covers are scaled down by their width only, so a very tall one would fill the memory. Reads the header only. */
internal fun isUsableCover(bytes: ByteArray): Boolean {
    if (bytes.size > MAX_COVER_BYTES) return false
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    return bounds.outWidth in 1..MAX_COVER_SIDE && bounds.outHeight in 1..MAX_COVER_SIDE
}

private const val CHECK_SIZE = 256
private const val MAX_COVER_BYTES = 10 * 1024 * 1024
private const val MAX_COVER_SIDE = 8000
