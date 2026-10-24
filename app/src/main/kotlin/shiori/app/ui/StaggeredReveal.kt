package shiori.app.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import shiori.app.ReducedMotionPreference

internal const val REVEAL_DURATION_MS = 180f
internal const val REVEAL_STEP_MS = 30f

/** One immutable initial-viewport cohort and clock per replacement set. */
internal class RevealBatch {
    private var availableKeys: Set<String>? = null
    private var indices by mutableStateOf<Map<String, Int>?>(null)
    private var finished by mutableStateOf(false)
    var elapsedMillis by mutableFloatStateOf(0f)
        private set
    val started: Boolean get() = indices != null
    val totalMillis: Float get() = indices?.let { (it.size - 1) * REVEAL_STEP_MS + REVEAL_DURATION_MS } ?: 0f

    fun offer(keys: List<String>) {
        if (availableKeys == null && keys.isNotEmpty()) availableKeys = keys.toSet()
    }

    fun begin(visibleKeys: List<String>) {
        if (started) return
        val cohort = visibleKeys.distinct().filter { it in availableKeys.orEmpty() }
        if (cohort.isEmpty()) return
        indices = cohort.mapIndexed { index, key -> key to index }.toMap()
        if (finished) elapsedMillis = totalMillis
    }

    fun advance(elapsed: Float) { elapsedMillis = elapsed.coerceIn(0f, totalMillis) }
    fun finish() { finished = true; elapsedMillis = totalMillis }

    fun progress(key: String): Float {
        if (finished) return 1f
        val cohort = indices ?: return 0f
        // Appends, prefetch and items scrolled into view later never join the cohort.
        val index = cohort[key] ?: return 1f
        val fraction = ((elapsedMillis - index * REVEAL_STEP_MS) / REVEAL_DURATION_MS).coerceIn(0f, 1f)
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
    SideEffect { batch.offer(keys) }
    LaunchedEffect(batch, reducedMotion) {
        try {
            val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
            if (reducedMotion || scale <= 0f) return@LaunchedEffect
            snapshotFlow { batch.started }.first { it }
            val start = withFrameNanos { it }
            while (batch.elapsedMillis < batch.totalMillis) {
                withFrameNanos { batch.advance((it - start) / 1_000_000f / scale) }
            }
        } finally {
            // Hiding a pane or enabling reduced motion finishes, never rewinds, its batch.
            batch.finish()
        }
    }
    return batch
}

/** Wait for the replacement's first measured layout, excluding lazy prefetch. */
@Composable
internal fun CaptureRevealViewport(batch: RevealBatch?, state: LazyListState) {
    LaunchedEffect(batch, state) {
        if (batch == null || batch.started) return@LaunchedEffect
        withFrameNanos { }
        snapshotFlow {
            val layout = state.layoutInfo
            layout.visibleItemsInfo.filter { it.offset + it.size > layout.viewportStartOffset && it.offset < layout.viewportEndOffset }
                .sortedBy { it.index }.mapNotNull { it.key as? String }
        }.first { keys -> batch.begin(keys); batch.started }
    }
}

@Composable
internal fun CaptureRevealViewport(batch: RevealBatch?, state: LazyGridState) {
    LaunchedEffect(batch, state) {
        if (batch == null || batch.started) return@LaunchedEffect
        withFrameNanos { }
        snapshotFlow {
            val layout = state.layoutInfo
            layout.visibleItemsInfo.filter { it.offset.y + it.size.height > layout.viewportStartOffset && it.offset.y < layout.viewportEndOffset }
                .sortedBy { it.index }.mapNotNull { it.key as? String }
        }.first { keys -> batch.begin(keys); batch.started }
    }
}

internal fun Modifier.revealItem(batch: RevealBatch?, key: String, reducedMotion: Boolean): Modifier =
    if (batch == null || reducedMotion) this else graphicsLayer {
        val progress = batch.progress(key)
        alpha = progress
        translationY = 8.dp.toPx() * (1f - progress)
    }
