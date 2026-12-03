package shiori.android.design.parts

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import shiori.android.design.motion.Motion
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/** Equal options with one rose thumb that slides to the selected one. [label] names the group. */
@Composable
fun <T> SegmentedControl(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    track: Color = Shiori.colors.surface,
) {
    val colors = Shiori.colors
    val index = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val position by animateFloatAsState(index.toFloat(), Motion.spec(Motion.THUMB_MS), label = "thumb")
    Row(
        modifier
            .surface(Radius.button, track, elevation = 2.dp)
            .padding(4.dp)
            .height(IntrinsicSize.Min)
            .drawBehind {
                val width = size.width / options.size
                val slot = if (layoutDirection == LayoutDirection.Rtl) options.size - 1 - position else position
                drawRoundRect(colors.accent, Offset(slot * width, 0f), Size(width, size.height), CornerRadius(10.dp.toPx()))
            }
            .selectableGroup()
            .semantics { contentDescription = label },
    ) {
        options.forEachIndexed { i, (value, text) ->
            val color by animateColorAsState(if (i == index) colors.onAccent else colors.textMuted, Motion.spec(Motion.THUMB_MS), label = "label")
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .selectable(selected = i == index, role = Role.RadioButton) { onSelect(value) }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(text, color = color, style = ShioriType.control, textAlign = TextAlign.Center) }
        }
    }
}
