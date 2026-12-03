package shiori.android.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Test
import shiori.android.design.theme.DarkColors
import shiori.android.design.theme.LightColors
import kotlin.test.assertTrue

class ContrastTest {
    private fun ratio(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun `text pairs reach 4_5 to 1 in both themes`() {
        for (c in listOf(LightColors, DarkColors)) {
            val backgrounds = listOf(c.bg, c.surface, c.sunken, c.raised, c.rowSelected, c.readerBg, c.glow.compositeOver(c.bg))
            val pairs = backgrounds.flatMap { bg -> listOf(c.text, c.text2, c.textMuted).map { it to bg } } +
                listOf(c.onAccent to c.accent, c.onPillTint to c.pillTint, c.textFaint to c.surface, c.accentText to c.surface, c.accentText to c.rowSelected) +
                c.avatars.map { (bg, letter) -> letter to bg }
            for ((text, bg) in pairs) {
                assertTrue(ratio(text, bg) >= 4.5f, "${if (c.isDark) "dark" else "light"}: $text on $bg is ${ratio(text, bg)}")
            }
        }
    }
}
