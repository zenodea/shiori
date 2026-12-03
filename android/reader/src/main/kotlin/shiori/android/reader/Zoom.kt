package shiori.android.reader

import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import shiori.android.design.motion.Motion
import kotlin.math.max

private const val MIN_MAX_SCALE = 5f
private const val DOUBLE_TAP_SCALE = 2.5f

/** How far one sheet is zoomed and where it is moved to: a point p of the sheet is drawn at p * [scale] + [pan]. */
@Stable
internal class Zoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var pan by mutableStateOf(Offset.Zero)
        private set
    private var viewport = Size.Zero
    private var content = Rect.Zero
    private var job: Job? = null

    val isZoomed: Boolean get() = scale > 1.01f

    /** Wide enough to read, also for a very tall strip. */
    private val fillScale: Float get() = if (content.width > 0f) viewport.width / content.width else 1f
    private val maxScale: Float get() = max(MIN_MAX_SCALE, fillScale * 2)

    /** What can be zoomed: the space the pages fill at scale 1. Zooming ends when it changes. */
    fun measure(viewport: Size, content: Rect) {
        if (viewport == this.viewport && content == this.content) return
        this.viewport = viewport
        this.content = content
        reset()
    }

    fun reset() {
        stop()
        scale = 1f
        pan = Offset.Zero
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    fun zoomBy(factor: Float, centroid: Offset) {
        val next = (scale * factor).coerceIn(1f, maxScale)
        pan = clamp(centroid - (centroid - pan) * (next / scale), next)
        scale = next
    }

    fun panBy(delta: Offset) {
        pan = clamp(pan + delta, scale)
    }

    /** Whether nothing more can be seen by moving the sheet this way. */
    fun atEdge(movingRight: Boolean): Boolean = !isZoomed || clamp(pan + Offset(if (movingRight) 2f else -2f, 0f), scale).x == pan.x

    fun doubleTap(at: Offset, scope: CoroutineScope, reducedMotion: Boolean) {
        val target = if (isZoomed) 1f else max(DOUBLE_TAP_SCALE, fillScale).coerceAtMost(maxScale)
        val startScale = scale
        val startPan = pan
        val endPan = clamp(at - (at - pan) * (target / scale), target)
        job?.cancel()
        job = scope.launch {
            animate(0f, 1f, animationSpec = Motion.spec(Motion.PANEL_MS, reducedMotion)) { progress, _ ->
                scale = lerp(startScale, target, progress)
                pan = lerp(startPan, endPan, progress)
            }
        }
    }

    fun fling(velocity: Velocity, decay: DecayAnimationSpec<Float>, scope: CoroutineScope) {
        job?.cancel()
        job = scope.launch {
            launch { glide(velocity.x, decay) { panBy(Offset(it, 0f)) } }
            launch { glide(velocity.y, decay) { panBy(Offset(0f, it)) } }
        }
    }

    private suspend fun glide(velocity: Float, decay: DecayAnimationSpec<Float>, move: (Float) -> Unit) {
        var last = 0f
        AnimationState(0f, velocity).animateDecay(decay) {
            val before = pan
            move(value - last)
            if (value != last && pan == before) cancelAnimation()
            last = value
        }
    }

    /** Keeps the pages in view; an axis where they are smaller than the view stays where it was. */
    private fun clamp(pan: Offset, scale: Float) = Offset(
        clamp(pan.x, scale, content.left, content.right, viewport.width),
        clamp(pan.y, scale, content.top, content.bottom, viewport.height),
    )

    private fun clamp(pan: Float, scale: Float, start: Float, end: Float, view: Float): Float {
        val length = (end - start) * scale
        if (length > view) return pan.coerceIn(view - end * scale, 0f - start * scale)
        val centred = (start + end) / 2 - length / 2
        return centred.coerceIn(0f, view - length) - start * scale
    }
}
