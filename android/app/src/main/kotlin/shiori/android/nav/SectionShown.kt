package shiori.android.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import shiori.android.design.motion.Motion

/** False in a section that stays built but is not showing: its covers must not fly. */
val LocalSectionShown = staticCompositionLocalOf<() -> Boolean> { { true } }

/** Runs once another section has taken this one's place, so coming back starts at the top. */
@Composable
fun WhenSectionLeft(reset: suspend () -> Unit) {
    val shown = LocalSectionShown.current
    val current by rememberUpdatedState(reset)
    LaunchedEffect(shown) {
        snapshotFlow { shown() }.distinctUntilChanged().drop(1).collectLatest { isShown ->
            // Not while it can still be seen fading out, unless it comes back before that.
            if (!isShown) delay(Motion.TAB_MS.toLong())
            current()
        }
    }
}
