package shiori.android.design.parts

import shiori.android.design.motion.pressScale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/** The one main action of a screen. 50dp tall, taller with large text. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val colors = Shiori.colors
    ButtonBody(
        text, icon, onClick, enabled,
        color = if (enabled) colors.onAccent else colors.textFaint,
        modifier = modifier
            .pressScale(0.975f)
            .shadow(if (enabled) 10.dp else 0.dp, Radius.button, ambientColor = colors.accent, spotColor = colors.accent)
            .clip(Radius.button)
            .background(if (enabled) colors.accent else colors.track),
    )
}

/** An outlined action next to or below the primary one. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val colors = Shiori.colors
    ButtonBody(
        text, icon, onClick, enabled,
        color = if (enabled) colors.text else colors.textFaint,
        modifier = modifier.pressScale(0.975f).clip(Radius.button).border(1.dp, colors.controlBorder, Radius.button),
    )
}

@Composable
private fun ButtonBody(text: String, icon: ImageVector?, onClick: () -> Unit, enabled: Boolean, color: Color, modifier: Modifier) {
    Row(
        modifier
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 50.dp)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(18.dp), tint = color)
        Text(text, color = color, style = ShioriType.button, textAlign = TextAlign.Center)
    }
}

/** "Select", "Clear finished", "Retry": a word without a box. At least 48dp tall. */
@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = Shiori.colors
    Box(
        modifier
            .pressScale(0.95f)
            .clip(Radius.row)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (enabled) colors.accentText else colors.textFaint, style = ShioriType.control) }
}

/** 48dp icon button. [label] is what TalkBack says. */
@Composable
fun ShioriIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Shiori.colors.text2,
    background: Color = Color.Transparent,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .pressScale(0.88f)
            .size(48.dp)
            .clip(CircleShape)
            .background(background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(iconSize), tint = if (enabled) tint else tint.copy(alpha = 0.38f)) }
}
