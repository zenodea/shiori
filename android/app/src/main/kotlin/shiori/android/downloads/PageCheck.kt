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
    if (format == "jxl" || (format == "avif" && Build.VERSION.SDK_INT < 31) || (format == "heic" && Build.VERSION.SDK_INT < 28)) return
    if (Build.VERSION.SDK_INT >= 28) {
        try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / CHECK_SIZE).coerceAtLeast(1))
            }.recycle()
        } catch (error: IOException) {
            throw BadImageException(error)
        }
    } else {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || !bytes.hasEnd(format)) throw BadImageException()
    }
}

/** Before API 28 a cut-off picture decodes without an error, so look for its end marker. */
internal fun ByteArray.hasEnd(format: String): Boolean = when (format) {
    "jpg" -> lastIndexOf(byteArrayOf(0xFF.toByte(), 0xD9.toByte())) >= 0
    "png" -> lastIndexOf("IEND".encodeToByteArray()) >= 0
    "gif" -> last() == 0x3B.toByte()
    "webp" -> size >= 8 + (0..3).sumOf { (this[4 + it].toLong() and 0xFF) shl (8 * it) }
    else -> true
}

private fun ByteArray.lastIndexOf(marker: ByteArray): Int =
    (size - marker.size downTo maxOf(0, size - 4096)).firstOrNull { at -> marker.indices.all { this[at + it] == marker[it] } } ?: -1

private const val CHECK_SIZE = 256
