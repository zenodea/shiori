package shiori.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val IconActionVisualSize = 36.dp
private val IconActionShape = RoundedCornerShape(10.dp)
private val IconTooltipShape = RoundedCornerShape(8.dp)

/**
 * An icon-only button: a 36dp rounded shape (radius 10) centred in a [targetSize] click target.
 * The hover and pressed highlight is clipped to the rounded shape. [label] is both the tooltip
 * shown on hover and the accessibility description, unless [description] says more.
 *
 * @param hoverTint icon colour while hovered or pressed.
 * @param background fill of the 36dp shape at rest; [border] draws a 1dp line on its edge.
 * @param overlay drawn over the click target, for a badge.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun IconActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalShioriPalette.current.text2,
    hoverTint: Color = tint,
    enabled: Boolean = true,
    targetSize: Dp = 44.dp,
    iconSize: Dp = 18.dp,
    background: Color = Color.Transparent,
    border: Color? = null,
    description: String = label,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val palette = LocalShioriPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val active = enabled && (hovered || pressed)
    val color by animateColorAsState(
        when {
            !enabled -> palette.textFaint.copy(alpha = 0.5f)
            active -> hoverTint
            else -> tint
        },
        tween(150),
        label = "icon-action-color",
    )
    val highlight = when {
        !enabled -> Color.Transparent
        pressed -> palette.accent.copy(alpha = 0.22f)
        hovered -> palette.accent.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    TooltipArea(
        tooltip = { IconTooltip(label) },
        modifier = modifier,
        delayMillis = 500,
        tooltipPlacement = TooltipPlacement.ComponentRect(
            anchor = Alignment.BottomCenter,
            alignment = Alignment.BottomCenter,
            offset = DpOffset(0.dp, 4.dp),
        ),
    ) {
        Box(
            modifier = Modifier
                .size(targetSize)
                .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                .clickable(interactionSource = interactionSource, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(IconActionVisualSize)
                    .clip(IconActionShape)
                    .background(background)
                    .then(if (border != null) Modifier.border(1.dp, border, IconActionShape) else Modifier)
                    .background(highlight),
                contentAlignment = Alignment.Center,
            ) {
                ShioriIcon(icon, size = iconSize, tint = color)
            }
            overlay()
        }
    }
}

@Composable
private fun IconTooltip(text: String) {
    val palette = LocalShioriPalette.current
    Box(
        Modifier
            .shadow(6.dp, IconTooltipShape)
            .clip(IconTooltipShape)
            .background(palette.surface)
            .border(1.dp, palette.controlBorder, IconTooltipShape)
            .padding(horizontal = 9.dp, vertical = 5.dp),
    ) {
        Text(
            text,
            style = TextStyle(fontFamily = FigtreeFamily, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
            color = palette.text,
            maxLines = 1,
        )
    }
}
