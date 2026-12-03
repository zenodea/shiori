package shiori.android.covers

import android.graphics.Bitmap
import android.graphics.BitmapFactory

private const val MAX_SIDE = 10_000
private const val MAX_PIXELS = 50_000_000L
private const val MAX_SHOWN_SIDE = 2_048

/** 0 when it is no picture. */
internal fun pictureWidth(bytes: ByteArray): Int =
    BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }.outWidth.coerceAtLeast(0)

/**
 * A cover or icon at least [minWidth] wide where the picture is, and never more than 2,048 px on a side. Null when it
 * is no picture, or an absurd one: a few kilobytes can ask for hundreds of megabytes, and Android closes an app that
 * draws those.
 */
internal fun decodeSmall(bytes: ByteArray, minWidth: Int): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width !in 1..MAX_SIDE || height !in 1..MAX_SIDE || width.toLong() * height > MAX_PIXELS) {
        null
    } else {
        var sample = 1
        while (width / (sample * 2) >= minWidth || maxOf(width, height) / sample > MAX_SHOWN_SIDE) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }
} catch (_: OutOfMemoryError) {
    null
}
