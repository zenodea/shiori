@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.ui.text.ExperimentalTextApi::class)

package shiori.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font as ResourceFont
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.shape.RoundedCornerShape
import java.awt.Font as AwtFont
import java.awt.GraphicsEnvironment

private val InterFamily = FontFamily("Inter")

/**
 * Figtree, the display font for manga titles and pane headings. Body text, labels and numbers stay Inter.
 * Loaded from the bundled files, because the static SemiBold file names its own family ("Figtree SemiBold").
 */
val FigtreeFamily: FontFamily = FontFamily(
    ResourceFont("fonts/Figtree-SemiBold.ttf", FontWeight.SemiBold),
    ResourceFont("fonts/Figtree-Bold.ttf", FontWeight.Bold),
)

fun registerInterFonts(classLoader: ClassLoader) {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    listOf(
        "Inter-Regular.ttf", "Inter-Medium.ttf", "Inter-SemiBold.ttf", "Inter-Bold.ttf",
        "Figtree-SemiBold.ttf", "Figtree-Bold.ttf",
    ).forEach { filename ->
        val stream = classLoader.getResourceAsStream("fonts/$filename") ?: return@forEach
        stream.use { input ->
            runCatching { AwtFont.createFont(AwtFont.TRUETYPE_FONT, input) }
                .onSuccess(environment::registerFont)
        }
    }
}

data class ShioriPalette(
    val bg: Color,
    val surface: Color,
    val surfaceBorder: Color,
    val sunken: Color,
    val raised: Color,
    val rowSelected: Color,
    val divider: Color,
    val controlBorder: Color,
    val text: Color,
    val text2: Color,
    val textMuted: Color,
    val textFaint: Color,
    val accent: Color,
    val onAccent: Color,
    val pillTint: Color,
    val pillTintText: Color,
    val pillStatus: Color,
    val pillStatusText: Color,
    val avatarTiles: List<Color>,
    val avatarLetters: List<Color>,
    val selectionBackground: Color,
    val selectionForeground: Color,
    val isDark: Boolean,
)

val LocalShioriPalette = staticCompositionLocalOf {
    lightPalette
}

private val rose = Color(0xFFB4436A)
private val onAccent = Color(0xFFFFF1F5)

private val lightPalette = ShioriPalette(
    bg = Color(0xFFF6EEE9),
    surface = Color(0xFFFFFAFB),
    surfaceBorder = Color(0xFFEADBDD),
    sunken = Color(0xFFF6EEE9),
    raised = Color(0xFFFFFAFB),
    rowSelected = Color(0xFFFFF1F5),
    divider = Color(0xFFF3E6E8),
    controlBorder = Color(0xFFE0C8CC),
    text = Color(0xFF3B2A30),
    text2 = Color(0xFF4F3B42),
    textMuted = Color(0xFF6B5359),
    textFaint = Color(0xFF6B5359),
    accent = rose,
    onAccent = onAccent,
    pillTint = Color(0xFFFADDE1),
    pillTintText = Color(0xFF3B2A30),
    pillStatus = Color(0xFFFCD5CE),
    pillStatusText = Color(0xFF3B2A30),
    avatarTiles = listOf(Color(0xFFFFCAD4), Color(0xFFFCD5CE), Color(0xFFEADBDD), Color(0xFFF6EEE9)),
    avatarLetters = listOf(Color(0xFF3B2A30)),
    selectionBackground = Color(0xFFFFCAD4),
    selectionForeground = Color(0xFF3B2A30),
    isDark = false,
)

private val darkPalette = ShioriPalette(
    bg = Color(0xFF160E11),
    surface = Color(0xFF21161A),
    surfaceBorder = Color(0xFF2E2025),
    sunken = Color(0xFF160E11),
    raised = Color(0xFF261A1F),
    rowSelected = Color(0xFF3A1F2A),
    divider = Color(0xFF2E2025),
    controlBorder = Color(0xFF3A2830),
    text = Color(0xFFFFF1F5),
    text2 = Color(0xFFE2CCD3),
    textMuted = Color(0xFFC9AEB6),
    textFaint = Color(0xFFB39AA2),
    accent = rose,
    onAccent = onAccent,
    pillTint = Color(0xFF3A1F2A),
    pillTintText = Color(0xFFFFCAD4),
    pillStatus = Color(0xFF3A1F2A),
    pillStatusText = Color(0xFFFFCAD4),
    avatarTiles = listOf(Color(0xFF3A2529), Color(0xFF33262B), Color(0xFF3A2A2B)),
    avatarLetters = listOf(Color(0xFFFFCAD4), Color(0xFFFCD5CE), Color(0xFFEADBDD), Color(0xFFF6EEE9)),
    selectionBackground = rose,
    selectionForeground = onAccent,
    isDark = true,
)

private val lightColors = lightColorScheme(
    primary = rose,
    onPrimary = onAccent,
    secondary = rose,
    onSecondary = onAccent,
    background = lightPalette.bg,
    onBackground = lightPalette.text,
    surface = lightPalette.surface,
    onSurface = lightPalette.text,
    surfaceVariant = lightPalette.raised,
    onSurfaceVariant = lightPalette.text2,
    outline = lightPalette.controlBorder,
    outlineVariant = lightPalette.divider,
)

private val darkColors = darkColorScheme(
    primary = rose,
    onPrimary = onAccent,
    secondary = rose,
    onSecondary = onAccent,
    background = darkPalette.bg,
    onBackground = darkPalette.text,
    surface = darkPalette.surface,
    onSurface = darkPalette.text,
    surfaceVariant = darkPalette.raised,
    onSurfaceVariant = darkPalette.text2,
    outline = darkPalette.controlBorder,
    outlineVariant = darkPalette.divider,
)

private val shioriTypography = Typography(
    titleLarge = TextStyle(fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 29.sp, letterSpacing = (-0.48).sp),
    titleMedium = TextStyle(fontFamily = FigtreeFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp, letterSpacing = (-0.17).sp),
    titleSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 21.sp, letterSpacing = (-0.08).sp),
    bodyMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp),
)

private val shioriShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun ShioriTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) darkPalette else lightPalette
    val textSelectionColors = TextSelectionColors(
        handleColor = palette.accent,
        backgroundColor = palette.selectionBackground,
    )
    CompositionLocalProvider(
        LocalShioriPalette provides palette,
        LocalTextSelectionColors provides textSelectionColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkColors else lightColors,
            typography = shioriTypography,
            shapes = shioriShapes,
            content = content,
        )
    }
}
