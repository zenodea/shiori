package shiori.android.design.parts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/** Corner radii of the Android mockups. */
object Radius {
    val pane = RoundedCornerShape(24.dp)
    val card = RoundedCornerShape(20.dp)
    val group = RoundedCornerShape(16.dp)
    val button = RoundedCornerShape(14.dp)
    val row = RoundedCornerShape(12.dp)
    val tile = RoundedCornerShape(8.dp)
    val pill = RoundedCornerShape(percent = 50)
    val sheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
}

/** A card, pane or field: soft shadow in light mode, hairline border in dark mode. Clips its content. */
@Composable
fun Modifier.surface(shape: Shape, color: Color = Shiori.colors.surface, border: Color = Shiori.colors.surfaceBorder, elevation: Dp = 6.dp): Modifier {
    val colors = Shiori.colors
    val edge = if (colors.isDark) border(1.dp, border, shape) else {
        shadow(elevation, shape, clip = false, ambientColor = colors.text.copy(alpha = 0.25f), spotColor = colors.text.copy(alpha = 0.25f))
    }
    return edge.clip(shape).background(color)
}

/** Fades the edges that have more content to scroll to. */
fun Modifier.fadingEdges(state: ScrollableState, size: Dp = 20.dp): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val px = size.toPx()
        if (state.canScrollBackward) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = px), blendMode = BlendMode.DstIn)
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = this.size.height - px, endY = this.size.height),
                blendMode = BlendMode.DstIn,
            )
        }
    }

@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(Shiori.colors.divider, RectangleShape))
}

/** 13sp group label above a card, e.g. "Reading". An optional text button goes in [trailing]. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().heightIn(min = 32.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f).semantics { heading() }, color = Shiori.colors.textMuted, style = ShioriType.label)
        trailing()
    }
}

/** 4dp rose progress bar; [progress] is 0..1. Say the number next to it: the bar has no semantics of its own. */
@Composable
fun ProgressBar(progress: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(4.dp).clip(Radius.pill).background(Shiori.colors.track)) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(Shiori.colors.accent, Radius.pill))
    }
}

/** Text inside a shape of fixed size does not grow with the font scale; what it says is repeated elsewhere. */
@Composable
internal fun fixed(size: Dp): TextUnit = with(LocalDensity.current) { size.toSp() }

/** Rose count, e.g. running downloads. */
@Composable
fun Badge(count: Int, modifier: Modifier = Modifier) {
    val colors = Shiori.colors
    Box(
        modifier.heightIn(min = 18.dp).background(colors.accent, Radius.pill).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (count > 99) "99+" else "$count", color = colors.onAccent, style = ShioriType.badge.copy(fontSize = fixed(11.dp))) }
}
