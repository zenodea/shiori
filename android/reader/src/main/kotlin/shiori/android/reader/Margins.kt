package shiori.android.reader

import android.graphics.Bitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.roundToInt

/** Empty borders, as parts of the width and height. */
internal class Margins(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun of(size: IntSize) = IntRect(
        (size.width * left).roundToInt(), (size.height * top).roundToInt(),
        (size.width * (1 - right)).roundToInt(), (size.height * (1 - bottom)).roundToInt(),
    )
}

/** How much of each side may go, how different a pixel of a border may be, and how many others it may have. */
private const val MOST = 0.25f
private const val TOLERANCE = 28
private const val SPECKS = 0.006f

/** The white or black borders of a page; null when there are none worth cutting. */
internal fun findMargins(page: Bitmap): Margins? {
    val width = page.width
    val height = page.height
    if (width < 16 || height < 16) return null
    val pixels = IntArray(width * height).also { page.getPixels(it, 0, width, 0, 0, width, height) }
    fun light(x: Int, y: Int): Int = pixels[y * width + x].let { ((it shr 16 and 0xFF) * 3 + (it shr 8 and 0xFF) * 6 + (it and 0xFF)) / 10 }
    val corners = listOf(light(1, 1), light(width - 2, 1), light(1, height - 2), light(width - 2, height - 2)).sorted()
    val paper = if (corners[1] > 225) 255 else if (corners[2] < 30) 0 else return null
    fun empty(count: Int, at: (Int) -> Int): Boolean {
        var specks = 0
        for (i in 0 until count) if (abs(at(i) - paper) > TOLERANCE && ++specks > count * SPECKS) return false
        return true
    }
    fun side(length: Int, line: (Int) -> Boolean): Float {
        val most = (length * MOST).toInt()
        var cut = 0
        while (cut < most && line(cut)) cut++
        // A little paper stays around the drawing.
        return (cut - length / 100 - 1).coerceAtLeast(0) / length.toFloat()
    }
    val left = side(width) { x -> empty(height) { light(x, it) } }
    val right = side(width) { x -> empty(height) { light(width - 1 - x, it) } }
    val top = side(height) { y -> empty(width) { light(it, y) } }
    val bottom = side(height) { y -> empty(width) { light(it, height - 1 - y) } }
    return Margins(left, top, right, bottom).takeIf { left + right > 0.015f || top + bottom > 0.015f }
}
