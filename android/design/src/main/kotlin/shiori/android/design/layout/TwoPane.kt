package shiori.android.design.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.round

/**
 * Two panes that meet at the fold when there is one, and at [fraction] of the width otherwise.
 * Around a separating horizontal fold the panes are above each other. Both panes fill their
 * area; give them their own padding. Use it only when [WindowLayout.twoPane] is true.
 */
@Composable
fun TwoPane(
    first: @Composable () -> Unit,
    second: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    fraction: Float = 0.5f,
) {
    val hinge = LocalWindowLayout.current.hinge?.takeIf { it.isVertical || it.isSeparating }
    val stacked = hinge != null && !hinge.isVertical
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    Layout(
        content = {
            Box(propagateMinConstraints = true) { first() }
            Box(propagateMinConstraints = true) { second() }
        },
        modifier = modifier.onPlaced { origin = it.positionInWindow().round() },
    ) { (a, b), constraints ->
        val total = if (stacked) constraints.maxHeight else constraints.maxWidth
        val fold = hinge?.bounds?.let {
            if (stacked) it.top.roundToPx()..it.bottom.roundToPx() else it.left.roundToPx()..it.right.roundToPx()
        }
        val split = splitPanes(
            total = total,
            origin = if (stacked) origin.y else origin.x,
            hinge = fold,
            fraction = fraction,
        )
        fun fixed(size: Int) =
            if (stacked) Constraints.fixed(constraints.maxWidth, size) else Constraints.fixed(size, constraints.maxHeight)
        val firstPane = a.measure(fixed(split.first))
        val secondPane = b.measure(fixed(split.second))
        layout(constraints.maxWidth, constraints.maxHeight) {
            // Not mirrored: the fold is where it is.
            firstPane.place(0, 0)
            if (stacked) secondPane.place(0, split.first + split.gap) else secondPane.place(split.first + split.gap, 0)
        }
    }
}
