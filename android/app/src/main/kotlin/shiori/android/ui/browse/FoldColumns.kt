package shiori.android.ui.browse

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import shiori.android.design.layout.LocalWindowLayout
import kotlin.math.roundToInt

/** Between two columns; wide enough to keep both off a fold. */
val ColumnGap = 32.dp

/** Left column width of [total] when the columns meet at [fold] (a window x), otherwise in the middle. */
internal fun leftColumn(total: Int, origin: Int, gap: Int, fold: Int?, min: Int): Int {
    val middle = (total - gap) / 2
    val left = if (fold == null) middle else fold - origin - gap / 2
    return if (left >= min && total - gap - left >= min) left else middle
}

@Composable
internal fun foldX(): Int? {
    val hinge = LocalWindowLayout.current.hinge?.takeIf { it.isVertical } ?: return null
    return with(LocalDensity.current) { ((hinge.bounds.left + hinge.bounds.right) / 2).roundToPx() }
}

/** Two grid columns that meet at the fold. [origin] is where the grid's content starts in the window. */
internal class FoldedCells(private val origin: Int, private val fold: Int?, private val rtl: Boolean) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val left = leftColumn(availableSize, origin, spacing, fold, 200.dp.roundToPx())
        val right = availableSize - spacing - left
        return if (rtl) listOf(right, left) else listOf(left, right)
    }

    override fun equals(other: Any?) = other is FoldedCells && other.origin == origin && other.fold == fold && other.rtl == rtl
    override fun hashCode() = origin * 31 + (fold ?: 0)
}

/** Two parts next to each other that meet where [FoldedCells] meets. As tall as the taller one. */
@Composable
internal fun FoldRow(modifier: Modifier = Modifier, gap: Dp = ColumnGap, left: @Composable () -> Unit, right: @Composable () -> Unit) {
    val fold = foldX()
    var origin by remember { mutableIntStateOf(0) }
    Layout(
        content = {
            Box { left() }
            Box { right() }
        },
        modifier = modifier.onPlaced { origin = it.positionInWindow().x.roundToInt() },
    ) { (a, b), constraints ->
        val width = leftColumn(constraints.maxWidth, origin, gap.roundToPx(), fold, 200.dp.roundToPx())
        val rest = constraints.maxWidth - gap.roundToPx() - width
        val first = a.measure(Constraints.fixedWidth(width))
        val second = b.measure(Constraints.fixedWidth(rest))
        val height = maxOf(first.height, second.height)
        layout(constraints.maxWidth, height) {
            first.place(0, (height - first.height) / 2)
            second.place(width + gap.roundToPx(), (height - second.height) / 2)
        }
    }
}

/** Next to the rail a section's title starts where its content does. */
@Composable
internal fun besideRail(padding: Dp = 0.dp): Modifier =
    if (LocalWindowLayout.current.useRail) Modifier.offset(x = (-16).dp - padding) else Modifier
