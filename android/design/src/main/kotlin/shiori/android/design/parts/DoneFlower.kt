package shiori.android.design.parts

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.theme.Shiori
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val PETALS = 6

/** The flower a Japanese teacher stamps on good work. It blooms when something becomes [done]. */
@Composable
fun DoneFlower(done: Boolean, modifier: Modifier = Modifier, size: Dp = 44.dp) {
    val colors = Shiori.colors
    val spec: FiniteAnimationSpec<Float> = if (LocalReducedMotion.current) snap() else if (done) spring(0.42f, 260f) else spring(1f, 900f)
    val open by animateFloatAsState(if (done) 1f else 0f, spec, label = "flower")
    if (open <= 0.01f && !done) return
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = open
                scaleY = open
                rotationZ = -12f - 110f * (1f - open)
            }
            .drawBehind {
                val r = this.size.minDimension / 2
                // A pale edge keeps it apart from any cover.
                for (edge in listOf(1.5.dp.toPx(), 0f)) {
                    val color = if (edge > 0f) colors.onAccent else colors.accent
                    for (i in 0 until PETALS) {
                        val angle = 2 * PI * i / PETALS
                        drawCircle(color, r * 0.34f + edge, center + Offset((sin(angle) * r * 0.56f).toFloat(), (-cos(angle) * r * 0.56f).toFloat()))
                    }
                }
                drawCircle(colors.accent, r * 0.6f)
                drawCircle(colors.onAccent, r * 0.5f)
            }
            .clearAndSetSemantics { contentDescription = "Finished" },
        Alignment.Center,
    ) { Icon(ShioriIcons.Check, null, Modifier.size(size * 0.36f), tint = colors.accent) }
}
