package shiori.android.covers

import android.graphics.Bitmap
import android.graphics.BitmapFactory

internal const val MAX_IMAGE_BYTES = 10 * 1024 * 1024
private const val MAX_SIDE = 10_000
private const val MAX_PIXELS = 50_000_000L
private const val MAX_SHOWN_SIDE = 2_048

/**
 * A cover or icon at least [minWidth] wide where the picture is, and never more than 2,048 px on a side. Null when it
 * is not [isSane].
 */
internal fun decodeSmall(bytes: ByteArray, minWidth: Int): Bitmap? = try {
    saneSize(bytes)?.let { (width, height) ->
        var sample = 1
        while (width / (sample * 2) >= minWidth || maxOf(width, height) / sample > MAX_SHOWN_SIDE) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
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
internal fun saneSize(bytes: ByteArray): Pair<Int, Int>? {
    if (bytes.size > MAX_IMAGE_BYTES) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val width = bounds.outWidth
    val height = bounds.outHeight
    return (width to height).takeIf { width in 1..MAX_SIDE && height in 1..MAX_SIDE && width.toLong() * height <= MAX_PIXELS }
}
