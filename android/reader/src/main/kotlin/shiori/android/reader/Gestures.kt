package shiori.android.reader

import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Share of the width at each side where a tap turns the page. */
internal const val TURN_ZONE = 0.31f

private enum class Drag { NONE, TURN, PAN, PINCH, IGNORED }

/**
 * Taps, drags and pinches on the pages. A tap at a side turns at once, so it never waits for a
 * second tap; a double tap zooms in the middle, and anywhere while zoomed.
 */
internal suspend fun PointerInputScope.readerGestures(
    reader: ReaderState,
    scope: CoroutineScope,
    decay: DecayAnimationSpec<Float>,
    onTurn: (forward: Boolean) -> Unit,
    onMiddleTap: () -> Unit,
    onDragTurn: () -> Unit,
) {
    var pendingTap: Job? = null
    var lastTap: Offset? = null

    fun tap(at: Offset) {
        val side = when {
            reader.zoom.isZoomed || reader.load !is ChapterLoad.Ready -> 0
            at.x < size.width * TURN_ZONE -> -1
            at.x > size.width * (1 - TURN_ZONE) -> 1
            else -> 0
        }
        val previous = lastTap
        val waiting = pendingTap
        when {
            side != 0 -> onTurn(side == reader.direction)
            reader.showsPages && waiting?.isActive == true && previous != null && (previous - at).getDistance() < 100.dp.toPx() -> {
                waiting.cancel()
                reader.zoom.doubleTap(at, scope, reader.reducedMotion)
            }
            else -> {
                lastTap = at
                pendingTap = scope.launch {
                    delay(viewConfiguration.doubleTapTimeoutMillis)
                    onMiddleTap()
                }
            }
        }
    }

    awaitEachGesture {
        val down = awaitFirstDown()
        val zoom = reader.zoom
        val tracker = VelocityTracker()
        var mode = Drag.NONE
        var moved = Offset.Zero
        var pinched = false
        zoom.stop()
        tracker.addPointerInputChange(down)
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.any { it.isConsumed }) {
                mode = if (mode == Drag.TURN) mode else Drag.IGNORED
                break
            }
            val pressed = event.changes.filter { it.pressed }
            if (pressed.isEmpty()) {
                event.changes.forEach(tracker::addPointerInputChange)
                break
            }
            if (pressed.size > 1 && mode != Drag.TURN && reader.showsPages) {
                mode = Drag.PINCH
                pinched = true
                val centroid = event.calculateCentroid(useCurrent = false)
                if (centroid != Offset.Unspecified) {
                    zoom.zoomBy(event.calculateZoom(), centroid)
                    zoom.panBy(event.calculatePan())
                }
                event.changes.forEach { it.consume() }
                continue
            }
            val change = pressed.first()
            tracker.addPointerInputChange(change)
            var delta = change.positionChange()
            if (mode == Drag.PINCH) mode = Drag.PAN
            if (mode == Drag.NONE) {
                moved += delta
                val slop = viewConfiguration.touchSlop
                val sideways = abs(moved.x) > abs(moved.y)
                mode = when {
                    moved.getDistance() <= slop -> Drag.NONE
                    zoom.isZoomed && !(sideways && zoom.atEdge(movingRight = moved.x > 0)) -> Drag.PAN
                    sideways -> Drag.TURN
                    else -> Drag.IGNORED
                }
                if (mode == Drag.TURN) reader.startDrag()
                delta = if (mode == Drag.NONE) Offset.Zero else moved * ((moved.getDistance() - slop) / moved.getDistance())
            }
            when (mode) {
                Drag.TURN -> reader.dragBy(delta.x)
                Drag.PAN -> zoom.panBy(delta)
                else -> Unit
            }
            if (mode != Drag.NONE) change.consume()
        }
        when (mode) {
            Drag.NONE -> {
                val up = currentEvent.changes.first()
                if (up.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) tap(up.position)
            }
            Drag.TURN -> {
                val before = reader.sheet
                val chapter = reader.chapter
                reader.endDrag(tracker.calculateVelocity().x, turnDistance = 60.dp.toPx(), turnVelocity = 400.dp.toPx())
                if (reader.sheet != before || reader.chapter != chapter) onDragTurn()
            }
            Drag.PAN -> if (!pinched && !reader.reducedMotion) zoom.fling(tracker.calculateVelocity(), decay, scope)
            else -> Unit
        }
    }
}
