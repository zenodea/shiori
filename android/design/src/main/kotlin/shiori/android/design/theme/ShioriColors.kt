package shiori.android.design.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Color tokens of DESIGN.md §3, plus the few values only the Android mockups use. */
@Immutable
data class ShioriColors(
    val isDark: Boolean,
    val bg: Color,
    /** The soft rose light in the window's top-left corner. */
    val glow: Color,
    val surface: Color,
    /** Hairline around a surface in dark mode; transparent in light mode, where a shadow does the job. */
    val surfaceBorder: Color,
    val sunken: Color,
    val raised: Color,
    val rowSelected: Color,
    val divider: Color,
    val fieldBorder: Color,
    val controlBorder: Color,
    val text: Color,
    val text2: Color,
    val textMuted: Color,
    /** 12sp and larger only. */
    val textFaint: Color,
    /** Filled buttons, checkboxes, selected items. Never use plum or brown for these. */
    val accent: Color,
    val onAccent: Color,
    /** Text buttons, checks and "on this phone" lines: rose in light, pink in dark. */
    val accentText: Color,
    val accentPressed: Color,
    val pillTint: Color,
    val onPillTint: Color,
    val track: Color,
    val switchOff: Color,
    val overlay: Color,
    val scrim: Color,
    val sheetHandle: Color,
    /** Behind the reader's pages. */
    val readerBg: Color,
    val selectionBg: Color,
    val selectionText: Color,
    /** Letter tiles: background to letter color. Pick with [avatar]. */
    val avatars: List<Pair<Color, Color>>,
) {
    fun avatar(key: String): Pair<Color, Color> = avatars[key.hashCode().mod(avatars.size)]
}

private val Rose = Color(0xFFB4436A)
private val Plum = Color(0xFF3B2A30)
private val Blush = Color(0xFFFFF1F5)
private val Pink = Color(0xFFFFCAD4)

val LightColors = ShioriColors(
    isDark = false,
    bg = Color(0xFFF6EEE9),
    glow = Pink.copy(alpha = 0.50f),
    surface = Color(0xFFFFFAFB),
    surfaceBorder = Color.Transparent,
    sunken = Color(0xFFF6EEE9),
    raised = Color(0xFFFFFAFB),
    rowSelected = Blush,
    divider = Color(0xFFF3E6E8),
    fieldBorder = Color(0xFFE0C8CC),
    controlBorder = Color(0xFFE0C8CC),
    text = Plum,
    text2 = Color(0xFF4F3B42),
    textMuted = Color(0xFF6B5359),
    textFaint = Color(0xFF6B5359),
    accent = Rose,
    onAccent = Blush,
    accentText = Rose,
    accentPressed = Color(0xFF8F3354),
    pillTint = Color(0xFFFADDE1),
    onPillTint = Plum,
    track = Color(0xFFE0C8CC),
    switchOff = Color(0xFFA88C95),
    overlay = Color(0xFFFFFAFB).copy(alpha = 0.94f),
    scrim = Plum.copy(alpha = 0.45f),
    sheetHandle = Color(0xFFE0C8CC),
    readerBg = Color(0xFFF1E6E2),
    selectionBg = Pink,
    selectionText = Plum,
    avatars = listOf(
        Pink to Plum,
        Color(0xFFFCD5CE) to Plum,
        Color(0xFFEADBDD) to Plum,
        Color(0xFFF6EEE9) to Plum,
    ),
)

val DarkColors = ShioriColors(
    isDark = true,
    bg = Color(0xFF160E11),
    glow = Rose.copy(alpha = 0.16f),
    surface = Color(0xFF21161A),
    surfaceBorder = Color(0xFF2E2025),
    sunken = Color(0xFF160E11),
    raised = Color(0xFF261A1F),
    rowSelected = Color(0xFF3A1F2A),
    divider = Color(0xFF2E2025),
    fieldBorder = Color(0xFF33232A),
    controlBorder = Color(0xFF3A2830),
    text = Blush,
    text2 = Color(0xFFE2CCD3),
    textMuted = Color(0xFFC9AEB6),
    textFaint = Color(0xFFB39AA2),
    accent = Rose,
    onAccent = Blush,
    accentText = Pink,
    accentPressed = Color(0xFF8F3354),
    pillTint = Color(0xFF3A1F2A),
    onPillTint = Pink,
    track = Color(0xFF3A2830),
    switchOff = Color(0xFF4A3840),
    overlay = Color(0xFF160E11).copy(alpha = 0.88f),
    scrim = Color(0xFF0A0507).copy(alpha = 0.62f),
    sheetHandle = Color(0xFF5A444C),
    readerBg = Color(0xFF130B0E),
    selectionBg = Rose,
    selectionText = Blush,
    avatars = listOf(
        Color(0xFF3A2529) to Color(0xFFFCD5CE),
        Color(0xFF33262B) to Color(0xFFEADBDD),
        Color(0xFF3A2A2B) to Pink,
    ),
)

val LocalShioriColors = staticCompositionLocalOf { DarkColors }
