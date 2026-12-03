package shiori.android.design.layout

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker

/** A fold reported by the device, in window coordinates. A flat fold may have no width. */
@Immutable
data class Hinge(
    val bounds: DpRect,
    /** True when the fold line runs top to bottom, so the panes are side by side. */
    val isVertical: Boolean,
    /** Half-opened, or a gap that hides or splits content: nothing may sit on it. */
    val isSeparating: Boolean,
)

/** What layouts are chosen by: the window's size and the reported fold, never the device. */
@Immutable
data class WindowLayout(val size: DpSize, val hinge: Hinge? = null) {
    /** Rail at the side instead of the bar at the bottom. */
    val useRail: Boolean get() = size.width >= 600.dp

    /** Two panes side by side (or above each other around a half-opened horizontal hinge). */
    val twoPane: Boolean
        get() = when {
            hinge == null -> size.width >= 840.dp && size.height >= 480.dp
            hinge.isVertical -> size.width >= 600.dp
            else -> hinge.isSeparating || (size.width >= 840.dp && size.height >= 480.dp)
        }

    /** A phone on its side: vertical room is scarce. */
    val isShort: Boolean get() = size.height < 480.dp
}

val LocalWindowLayout = staticCompositionLocalOf { WindowLayout(DpSize(390.dp, 844.dp)) }

/** Provides [LocalWindowLayout] for the current window. Call once, at the root of the activity. */
@Composable
fun ProvideWindowLayout(content: @Composable () -> Unit) {
    val activity = LocalActivity.current
    val density = LocalDensity.current
    val container = LocalWindowInfo.current.containerSize
    val fold by produceState<FoldingFeature?>(null, activity) {
        if (activity == null) return@produceState
        WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).collect { info ->
            value = info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull()
        }
    }
    val layout = remember(container, density, fold) {
        with(density) {
            WindowLayout(
                size = DpSize(container.width.toDp(), container.height.toDp()),
                hinge = fold?.let {
                    Hinge(
                        bounds = DpRect(it.bounds.left.toDp(), it.bounds.top.toDp(), it.bounds.right.toDp(), it.bounds.bottom.toDp()),
                        isVertical = it.orientation == FoldingFeature.Orientation.VERTICAL,
                        isSeparating = it.isSeparating || it.state == FoldingFeature.State.HALF_OPENED,
                    )
                },
            )
        }
    }
    CompositionLocalProvider(LocalWindowLayout provides layout, content = content)
}

/** The two pane sizes and the gap between them, along one axis. */
internal data class PaneSplit(val first: Int, val gap: Int, val second: Int)

/**
 * Splits [total] px at the hinge when one lies inside the layout, otherwise at [fraction].
 * [origin] is where the layout starts in the window; hinge bounds are in window px.
 */
internal fun splitPanes(total: Int, origin: Int, hinge: IntRange?, fraction: Float): PaneSplit {
    val start = hinge?.first?.minus(origin)
    val end = hinge?.last?.minus(origin)
    if (start != null && end != null && start > 0 && end < total) {
        return PaneSplit(start, end - start, total - end)
    }
    val first = (total * fraction).toInt()
    return PaneSplit(first, 0, total - first)
}
