package shiori.android.design.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.rememberSystemReducedMotion

/** Short access: `Shiori.colors.accent`. */
object Shiori {
    val colors: ShioriColors
        @Composable @ReadOnlyComposable get() = LocalShioriColors.current
}

@Composable
fun ShioriTheme(
    dark: Boolean = isSystemInDarkTheme(),
    reducedMotion: Boolean = rememberSystemReducedMotion(),
    content: @Composable () -> Unit,
) {
    val colors = if (dark) DarkColors else LightColors
    val scheme = remember(dark) { colors.toMaterial() }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalShioriColors provides colors,
            LocalReducedMotion provides reducedMotion,
            LocalContentColor provides colors.text,
            LocalTextStyle provides ShioriType.body,
            LocalTextSelectionColors provides TextSelectionColors(colors.accent, colors.selectionBg),
            content = content,
        )
    }
}

/** The window background: `bg` with the rose glow in the top-left corner. */
@Composable
fun ShioriWindow(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = Shiori.colors
    Box(modifier.fillMaxSize().background(colors.bg).drawBehind { windowGlow(colors.glow) }, content = content)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.windowGlow(glow: Color) {
    // An ellipse: 460x380 on a phone, 760x520 unfolded.
    val wide = size.width >= 600.dp.toPx()
    val rx = (if (wide) 760 else 460).dp.toPx()
    val ry = (if (wide) 520 else 380).dp.toPx()
    scale(scaleX = 1f, scaleY = ry / rx, pivot = Offset.Zero) {
        drawCircle(
            brush = Brush.radialGradient(0f to glow, 0.7f to glow.copy(alpha = 0f), center = Offset.Zero, radius = rx),
            radius = rx,
            center = Offset.Zero,
        )
    }
}

/** Material parts (ripple, slider, sheet) follow the same tokens. */
private fun ShioriColors.toMaterial() = (if (isDark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = pillTint,
    onPrimaryContainer = onPillTint,
    secondary = accent,
    onSecondary = onAccent,
    secondaryContainer = pillTint,
    onSecondaryContainer = onPillTint,
    tertiary = accent,
    onTertiary = onAccent,
    background = bg,
    onBackground = text,
    surface = surface,
    onSurface = text,
    surfaceVariant = sunken,
    onSurfaceVariant = textMuted,
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = surface,
    surfaceContainerLow = surface,
    surfaceContainer = surface,
    surfaceContainerHigh = surface,
    surfaceContainerHighest = raised,
    error = accentText,
    onError = onAccent,
    outline = controlBorder,
    outlineVariant = divider,
    scrim = scrim,
)
