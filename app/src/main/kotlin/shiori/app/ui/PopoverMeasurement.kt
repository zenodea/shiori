package shiori.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.IntSize

/** Internal layout observer for first-frame size regression tests. No sizing state/recomposition. */
internal val LocalPopoverSizeObserver = staticCompositionLocalOf<(String, IntSize) -> Unit> { { _, _ -> } }
