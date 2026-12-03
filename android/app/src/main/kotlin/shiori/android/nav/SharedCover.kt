package shiori.android.nav

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import shiori.android.catalog.MangaRef
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** False in a section that stays built but is not showing: its covers must not fly. */
val LocalSharesCovers = staticCompositionLocalOf<() -> Boolean> { { true } }

// Covers of the manga screens that are composed now, with how many there are.
private val destinations = mutableStateMapOf<String, Int>()

/**
 * The cover that flies between a list and the manga screen. Use it on both, once per manga on
 * screen; the manga screen sets [destination]. Between two lists (a section switch) nothing flies.
 * Does nothing in previews, tests without navigation, and with reduced motion.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedCover(manga: MangaRef, destination: Boolean = false): Modifier {
    val transition = LocalSharedTransitionScope.current ?: return this
    if (LocalReducedMotion.current) return this
    val visibility = LocalNavAnimatedContentScope.current
    val key = "cover:${manga.sourceId}:${manga.id}:${manga.url}"
    if (destination) {
        DisposableEffect(key) {
            destinations[key] = (destinations[key] ?: 0) + 1
            onDispose {
                val left = (destinations[key] ?: 1) - 1
                if (left > 0) destinations[key] = left else destinations.remove(key)
            }
        }
    }
    val shares = LocalSharesCovers.current
    val config = remember(key, shares) {
        object : SharedTransitionScope.SharedContentConfig {
            override val SharedTransitionScope.SharedContentState.isEnabled: Boolean get() = destination || (shares() && key in destinations)
        }
    }
    val spec = Motion.spec<Rect>(Motion.PANEL_MS)
    return with(transition) {
        this@sharedCover.sharedElement(
            rememberSharedContentState(key, config),
            visibility,
            boundsTransform = BoundsTransform { _, _ -> spec },
        )
    }
}
