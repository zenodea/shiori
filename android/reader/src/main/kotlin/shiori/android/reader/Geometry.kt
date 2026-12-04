package shiori.android.reader

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import shiori.android.design.layout.WindowLayout
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Shown for pages whose size is not known yet. */
private val usualPage = IntSize(2, 3)

internal val IntSize.isLandscape: Boolean get() = width > height

/** Where the pages are, in window px. [left] and [right] (in px of [bounds]) are the halves of a spread, null for one page. */
@Immutable
internal data class ReaderFrame(val bounds: IntRect, val left: IntRect?, val right: IntRect?, /** How wide the long strip is; 0 for pages. */ val strip: Int = 0) {
    val size: IntSize get() = bounds.size
    val isSpread: Boolean get() = left != null
    private val whole: IntRect get() = IntRect(IntOffset.Zero, size)

    /** The box a page of this shape has to fit in. */
    fun box(page: IntSize): IntSize = if (strip > 0) stripBox(page, strip) else if (left == null || page.isLandscape) size else left.size

    /** Puts the pages of one sheet in place. The halves of a spread meet at the hinge. */
    fun place(sheet: IntRange, rightToLeft: Boolean, sizeOf: (Int) -> IntSize?): List<PlacedPage> = sheet.map { index ->
        val page = sizeOf(index) ?: usualPage
        val half = when {
            left == null || right == null || page.isLandscape -> whole
            // The first page of a spread, and a page that is alone, is on the side reading starts from.
            (index == sheet.first) == rightToLeft -> right
            else -> left
        }
        val fit = fit(page, half.size)
        val x = when (half) {
            whole -> (size.width - fit.width) / 2
            left -> half.right - fit.width
            else -> half.left
        }
        PlacedPage(index, IntRect(IntOffset(x, half.top + (half.height - fit.height) / 2), fit))
    }
}

@Immutable
internal data class PlacedPage(val index: Int, val rect: IntRect)

/** The largest size of this shape inside [box]; may be larger than the image itself. */
internal fun fit(image: IntSize, box: IntSize): IntSize {
    val scale = min(box.width / image.width.toFloat(), box.height / image.height.toFloat())
    return IntSize(
        max(1, min(box.width, (image.width * scale).roundToInt())),
        max(1, min(box.height, (image.height * scale).roundToInt())),
    )
}

/** This much of a tall page, in its own px, is decoded at once. */
internal const val PIECE = 2_400
private const val PREVIEW = 2_048

/** In how many pieces a page of this size is shown in a strip: a screen cannot draw a bitmap of any height. */
internal fun pieces(page: IntSize): Int = if (page.height <= PIECE * 3 / 2) 1 else (page.height + PIECE - 1) / PIECE

/** A page in pieces is decoded small as a whole, to show until a piece is there. */
internal fun stripBox(page: IntSize, width: Int): IntSize =
    IntSize(width, if (pieces(page) > 1) PREVIEW else max(1, (width.toFloat() * page.height / page.width).roundToInt()))

/** Where the pieces of a page begin and the last ends, in px of a strip [width] wide. */
internal fun pieceEdge(page: IntSize, width: Int, piece: Int): Int =
    (minOf(if (pieces(page) == piece) page.height else piece * PIECE, page.height) * (width / page.width.toFloat())).roundToInt()

private val stripWidth = 600.dp

internal fun stripFrame(layout: WindowLayout, fullWidth: Boolean, density: Density): ReaderFrame {
    val frame = readerFrame(layout, twoPages = false, rightToLeft = false, density)
    val width = if (fullWidth) frame.size.width else minOf(frame.size.width, with(density) { stripWidth.roundToPx() })
    return frame.copy(strip = width.coerceAtLeast(1))
}

internal fun readerFrame(layout: WindowLayout, twoPages: Boolean, rightToLeft: Boolean, density: Density): ReaderFrame = with(density) {
    val width = layout.size.width.roundToPx()
    val height = layout.size.height.roundToPx()
    val hinge = layout.hinge
    val fold = hinge?.bounds?.let { IntRect(it.left.roundToPx(), it.top.roundToPx(), it.right.roundToPx(), it.bottom.roundToPx()) }
    val tabletop = fold != null && !hinge.isVertical && hinge.isSeparating && fold.top > 0
    val bounds = IntRect(0, 0, width, if (tabletop) fold.top else height)
    val vertical = fold?.takeIf { hinge.isVertical && it.left > 0 && it.right < width }
    val unfolded = vertical != null && layout.size.width >= 600.dp
    when {
        twoPages && (bounds.width > bounds.height || unfolded) -> {
            val start = vertical?.left ?: (width / 2)
            val end = vertical?.right ?: (width / 2)
            ReaderFrame(bounds, IntRect(0, 0, start, bounds.height), IntRect(end, 0, width, bounds.height))
        }
        // One page never lies across a bent screen.
        vertical != null && hinge.isSeparating && rightToLeft -> ReaderFrame(bounds.copy(left = vertical.right), null, null)
        vertical != null && hinge.isSeparating -> ReaderFrame(bounds.copy(right = vertical.left), null, null)
        else -> ReaderFrame(bounds, null, null)
    }
}

/**
 * What is shown together: page 1 alone, then pairs; landscape pages always alone. A sheet always
 * starts at [start], so learning the shape of an earlier page never changes the sheet on screen.
 */
internal fun sheets(count: Int, spread: Boolean, start: Int, isLandscape: (Int) -> Boolean): List<IntRange> = buildList {
    var first = 0
    while (first < count) {
        val second = first + 1
        val paired = spread && first != 0 && second < count && second != start && !isLandscape(first) && !isLandscape(second)
        val last = if (paired) second else first
        add(first..last)
        first = last + 1
    }
}
