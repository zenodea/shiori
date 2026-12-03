package shiori.android.design.motion

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

private const val REVEAL_DURATION_MS = 180f
private const val REVEAL_STEP_MS = 30f

/**
 * Staggered reveal of one new set of items (DESIGN.md §5). The items in the first measured
 * viewport reveal in order; items scrolled into view later, or appended, appear at once.
 *
 * ```
 * val reveal = rememberStaggeredReveal(generation = sourceId, ready = results.isNotEmpty())
 * RevealViewport(reveal, listState)
 * LazyColumn(state = listState) { items(results, key = { it.id }) { Row(Modifier.revealItem(reveal, it.id)) } }
 * ```
 * Item keys must be strings.
 */
class StaggeredReveal internal constructor(finished: Boolean) {
    private var indices by mutableStateOf<Map<String, Int>?>(null)
    internal var finished by mutableStateOf(finished)
    internal var elapsedMillis by mutableFloatStateOf(0f)
    internal val started: Boolean get() = indices != null
    internal val totalMillis: Float get() = indices?.let { (it.size - 1) * REVEAL_STEP_MS + REVEAL_DURATION_MS } ?: 0f

    internal fun begin(visibleKeys: List<String>) {
        if (started || visibleKeys.isEmpty()) return
        indices = visibleKeys.distinct().mapIndexed { index, key -> key to index }.toMap()
    }

    internal fun progress(key: String): Float {
        if (finished) return 1f
        val cohort = indices ?: return 0f
        val index = cohort[key] ?: return 1f
        return FastOutSlowInEasing.transform(((elapsedMillis - index * REVEAL_STEP_MS) / REVEAL_DURATION_MS).coerceIn(0f, 1f))
    }
}

/**
 * A new [generation] (a source switch, a search) reveals again; scrolling, selecting, appending,
 * folding and coming back to the screen do not. [generation] must be saveable, e.g. a string.
 * [ready] turns true when the items are there.
 */
@Composable
fun rememberStaggeredReveal(generation: Any, ready: Boolean): StaggeredReveal {
    val reducedMotion = LocalReducedMotion.current
    var done by rememberSaveable(generation) { mutableStateOf(false) }
    val reveal = remember(generation) { StaggeredReveal(finished = done) }
    if (reducedMotion && !reveal.finished) SideEffect { reveal.finished = true }
    LaunchedEffect(reveal, ready, reducedMotion) {
        if (!ready || reveal.finished) return@LaunchedEffect
        done = true
        snapshotFlow { reveal.started }.first { it }
        val start = withFrameNanos { it }
        try {
            while (reveal.elapsedMillis < reveal.totalMillis) {
                withFrameNanos { reveal.elapsedMillis = (it - start) / 1_000_000f }
            }
        } finally {
            reveal.finished = true
        }
    }
    return reveal
}

@Composable
fun RevealViewport(reveal: StaggeredReveal, state: LazyListState) = RevealViewport(reveal, state) {
    val layout = state.layoutInfo
    layout.visibleItemsInfo
        .filter { it.offset + it.size > layout.viewportStartOffset && it.offset < layout.viewportEndOffset }
        .mapNotNull { it.key as? String }
}

@Composable
fun RevealViewport(reveal: StaggeredReveal, state: LazyGridState) = RevealViewport(reveal, state) {
    val layout = state.layoutInfo
    layout.visibleItemsInfo
        .filter { it.offset.y + it.size.height > layout.viewportStartOffset && it.offset.y < layout.viewportEndOffset }
        .mapNotNull { it.key as? String }
}

@Composable
private fun RevealViewport(reveal: StaggeredReveal, state: Any, visibleKeys: () -> List<String>) {
    LaunchedEffect(reveal, state) {
        if (reveal.started || reveal.finished) return@LaunchedEffect
        snapshotFlow(visibleKeys).first { keys ->
            reveal.begin(keys)
            reveal.started
        }
    }
}

fun Modifier.revealItem(reveal: StaggeredReveal, key: String): Modifier = graphicsLayer {
    val progress = reveal.progress(key)
    alpha = progress
    translationY = 8.dp.toPx() * (1f - progress)
}
