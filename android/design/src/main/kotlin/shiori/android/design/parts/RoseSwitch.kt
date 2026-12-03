package shiori.android.design.parts

import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import shiori.android.design.motion.Motion
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/** The 48x28 switch drawing. It has no click of its own: use [SwitchRow], or wrap it in `toggleable`. */
@Composable
fun RoseSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val colors = Shiori.colors
    val position by animateFloatAsState(if (checked) 1f else 0f, Motion.spec(Motion.THUMB_MS), label = "switch")
    val track by animateColorAsState(if (checked) colors.accent else colors.switchOff, Motion.spec(Motion.THUMB_MS), label = "track")
    Box(
        modifier.size(48.dp, 28.dp).background(track, Radius.pill).drawBehind {
            val radius = 11.dp.toPx()
            val inset = 3.dp.toPx() + radius
            val along = if (layoutDirection == LayoutDirection.Rtl) 1f - position else position
            drawCircle(colors.onAccent, radius, Offset(inset + (size.width - 2 * inset) * along, size.height / 2))
        },
    )
}

/** A settings row whose whole width toggles the switch. */
@Composable
fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, detail: String? = null) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(checked, role = Role.Switch) {
                haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onChange(it)
            }
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text, color = Shiori.colors.text, style = ShioriType.row)
            if (detail != null) Text(detail, color = Shiori.colors.textMuted, style = ShioriType.meta)
        }
        Spacer(Modifier.width(16.dp))
        RoseSwitch(checked)
    }
}
