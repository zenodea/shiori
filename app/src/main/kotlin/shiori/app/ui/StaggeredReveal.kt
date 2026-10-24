package shiori.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import shiori.app.ReducedMotionPreference

internal const val REVEAL_DURATION_MS = 180f
internal const val REVEAL_STEP_MS = 30f
internal const val REVEAL_LAST_STAGGER_INDEX = 11
internal const val REVEAL_TOTAL_MS = REVEAL_LAST_STAGGER_INDEX * REVEAL_STEP_MS + REVEAL_DURATION_MS

/** One clock per replacement set, not per lazy item. Remounting a row cannot restart it. */
internal class RevealBatch {
    private var indices: Map<String, Int>? = null
    var elapsedMillis by mutableFloatStateOf(0f)
        private set
    val started: Boolean get() = indices != null

    fun begin(keys: List<String>) {
        if (!started) indices = keys.mapIndexed { index, key -> key to index }.toMap()
    }

    fun advance(elapsed: Float) { elapsedMillis = elapsed.coerceIn(0f, REVEAL_TOTAL_MS) }
    fun finish() { elapsedMillis = REVEAL_TOTAL_MS }

    fun progress(key: String): Float {
        val cohort = indices ?: return 0f
        // Appended or subsequently installed items are visible immediately, even mid-reveal.
        val index = cohort[key] ?: return 1f
        val fraction = ((elapsedMillis - index.coerceAtMost(REVEAL_LAST_STAGGER_INDEX) * REVEAL_STEP_MS) / REVEAL_DURATION_MS).coerceIn(0f, 1f)
        return FastOutSlowInEasing.transform(fraction)
    }
}

internal data class WorkbenchReveals(
    val sources: RevealBatch? = null,
    val browse: RevealBatch? = null,
    val chapters: RevealBatch? = null,
    val reducedMotion: Boolean = false,
)
internal val LocalWorkbenchReveals = staticCompositionLocalOf { WorkbenchReveals() }
// Null reads the desktop setting; non-null provides deterministic previews/tests.
internal val LocalReducedMotionOverride = staticCompositionLocalOf<Boolean?> { null }

@Composable
internal fun rememberReducedMotion(): Boolean {
    val composeDisabled = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor == 0f
    LocalReducedMotionOverride.current?.let { return it || composeDisabled }
    // The desktop probe is process-cached: no subprocesses during recomposition or frames.
    // Compose's motion scale remains live; desktop settings are read once at application startup.
    return ReducedMotionPreference.initial || composeDisabled
}

@Composable
internal fun rememberRevealBatch(generation: Any, keys: List<String>, reducedMotion: Boolean): RevealBatch {
    val batch = remember(generation) { RevealBatch() }
    LaunchedEffect(batch, keys.isNotEmpty(), reducedMotion) {
        if (keys.isEmpty()) return@LaunchedEffect
        if (!batch.started) batch.begin(keys)
        else if (!reducedMotion) return@LaunchedEffect
        try {
            val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            if (reducedMotion || scale <= 0f) return@LaunchedEffect
            val start = withFrameNanos { it }
            while (batch.elapsedMillis < REVEAL_TOTAL_MS) {
                withFrameNanos { batch.advance((it - start) / 1_000_000f / scale) }
            }
        } finally {
            // Hiding a pane or enabling reduced motion finishes, never rewinds, its batch.
            batch.finish()
        }
    }
    return batch
}

internal fun Modifier.revealItem(batch: RevealBatch?, key: String, reducedMotion: Boolean): Modifier =
    if (batch == null || reducedMotion) this else graphicsLayer {
        val progress = batch.progress(key)
        alpha = progress
        translationY = 8.dp.toPx() * (1f - progress)
    }
