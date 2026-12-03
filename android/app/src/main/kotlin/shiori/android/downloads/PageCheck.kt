package shiori.android.downloads

import android.graphics.ImageDecoder
import android.os.Build
import shiori.android.design.images.UntrustedImage
import shiori.app.library.imageExtensionOrNull
import java.io.IOException
import java.nio.ByteBuffer

internal class BadImageException(cause: Throwable? = null) : Exception("Not a whole picture", cause)

/** A whole picture may be too large to ever be decoded. Fetching it again would not make it smaller. */
internal class TooLargeImageException : Exception("Too large a picture")

/**
 * Throws unless [bytes] are a whole picture: error pages and pages cut off in transfer must not
 * become part of a saved chapter, and neither must what could not be shown.
 */
internal fun checkPageImage(bytes: ByteArray) {
    val format = imageExtensionOrNull(bytes) ?: throw BadImageException()
    // Formats this Android version cannot decode are taken by their header.
    if (format == "jxl" || (format == "avif" && Build.VERSION.SDK_INT < 31)) return
    if (UntrustedImage.isTooLarge(bytes)) throw TooLargeImageException()
    val size = UntrustedImage.size(bytes) ?: throw BadImageException()
    try {
        UntrustedImage.decoding(size) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / CHECK_SIZE).coerceAtLeast(1))
            }.recycle()
        }
    } catch (error: IOException) {
        throw BadImageException(error)
    }
}

private const val CHECK_SIZE = 256
