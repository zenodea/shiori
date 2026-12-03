package shiori.android.design.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import shiori.android.design.R

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

/** Manga titles and headings only. */
val Figtree = FontFamily(
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
)

/** Type of the Android mockups. Add `color` at the call site; numbers that change use [tabular]. */
object ShioriType {
    val screenTitle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 1.15.em, letterSpacing = (-0.02).em)
    val mangaTitleLarge = screenTitle.copy(fontSize = 30.sp, lineHeight = 1.12.em)
    val paneTitle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 1.3.em)
    val cardTitle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 1.25.em)
    val coverTitle = cardTitle.copy(fontSize = 15.sp)
    val body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 1.45.em)
    val input = body.copy(fontSize = 16.sp)
    val row = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 1.3.em)
    val button = row
    val label = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 1.3.em)
    val control = label.copy(fontSize = 14.sp)
    val meta = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 1.35.em)
    val small = meta.copy(fontSize = 12.sp)
    val nav = label.copy(fontSize = 12.sp)
    val badge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Bold, fontSize = 11.sp, fontFeatureSettings = "tnum")
}

/** Digits of equal width, for chapter numbers, counts and sizes. */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")
