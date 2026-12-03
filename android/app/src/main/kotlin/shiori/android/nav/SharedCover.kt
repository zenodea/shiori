package shiori.android.nav

import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import shiori.android.catalog.MangaRef
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/**
 * The cover that flies between a list and the manga screen. Use it on both, once per manga on
 * screen. Does nothing in previews, tests without navigation, and with reduced motion.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedCover(manga: MangaRef): Modifier {
    val transition = LocalSharedTransitionScope.current ?: return this
    if (LocalReducedMotion.current) return this
    val visibility = LocalNavAnimatedContentScope.current
    val spec = Motion.spec<androidx.compose.ui.geometry.Rect>(Motion.PANEL_MS)
    return with(transition) {
        this@sharedCover.sharedElement(
            rememberSharedContentState("cover:${manga.sourceId}:${manga.id}"),
            visibility,
            boundsTransform = BoundsTransform { _, _ -> spec },
        )
    }
}
