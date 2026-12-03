package shiori.android.design.parts

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/** A placeholder block that pulses softly while content loads. */
@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: Shape = Radius.tile) {
    val color = Shiori.colors.track
    val alpha = if (LocalReducedMotion.current) 0.5f else {
        val pulse by rememberInfiniteTransition(label = "skeleton")
            .animateFloat(0.35f, 0.7f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
        pulse
    }
    Box(modifier.graphicsLayer { this.alpha = alpha }.clip(shape).background(color))
}

/** Rows shown while a list loads. */
@Composable
fun SkeletonRows(count: Int, modifier: Modifier = Modifier) {
    Column(
        modifier.clearAndSetSemantics { contentDescription = "Loading" },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(count) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Skeleton(Modifier.size(52.dp, 73.dp))
                Column(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Skeleton(Modifier.fillMaxWidth(0.7f).height(16.dp))
                    Skeleton(Modifier.fillMaxWidth(0.4f).height(12.dp))
                }
            }
        }
    }
}

/** Something went wrong: what, and one way forward. */
@Composable
fun ErrorState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String = "Try again",
    onAction: (() -> Unit)? = null,
) = MessageState(ShioriIcons.Warning, title, message, actionLabel, onAction, modifier.semantics { liveRegion = LiveRegionMode.Polite })

/** Nothing here yet, and what to do about it. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) = MessageState(icon, title, message, actionLabel, onAction, modifier)

@Composable
private fun MessageState(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    modifier: Modifier,
) {
    val colors = Shiori.colors
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        // Scrolls, so large text on a short screen never hides the button.
        Column(
            Modifier.verticalScroll(rememberScrollState()).widthIn(max = 360.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, null, Modifier.padding(bottom = 4.dp).size(32.dp), tint = colors.accentText)
            Text(title, color = colors.text, style = ShioriType.paneTitle, textAlign = TextAlign.Center)
            Text(message, color = colors.textMuted, style = ShioriType.body, textAlign = TextAlign.Center)
            if (onAction != null && actionLabel != null) {
                SecondaryButton(actionLabel, onAction, Modifier.padding(top = 12.dp))
            }
        }
    }
}
