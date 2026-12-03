package shiori.android.covers

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.unit.IntSize
import shiori.android.design.images.UntrustedImage

internal const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
private const val MAX_SIDE = 10_000
private const val MAX_SHOWN_SIDE = 2_048

/**
 * A cover or icon at least [minWidth] wide where the picture is, and never more than 2,048 px on a side. Null when it
 * is not [isSane].
 */
internal fun decodeSmall(bytes: ByteArray, minWidth: Int): Bitmap? = try {
    saneSize(bytes)?.let { size ->
        var sample = 1
        while (size.width / (sample * 2) >= minWidth || maxOf(size.width, size.height) / sample > MAX_SHOWN_SIDE) sample *= 2
        UntrustedImage.decoding(size) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }
} catch (_: OutOfMemoryError) {
    null
}

/**
 * Whether this is a picture that can be drawn. A few kilobytes can ask for hundreds of megabytes, and Android closes an
 * app that draws those. Reads the header only.
 */
internal fun isSane(bytes: ByteArray): Boolean = saneSize(bytes) != null

/** Its width and height. */
internal fun saneSize(bytes: ByteArray): IntSize? =
    if (bytes.size > MAX_IMAGE_BYTES) null else UntrustedImage.size(bytes)?.takeIf { maxOf(it.width, it.height) <= MAX_SIDE }
