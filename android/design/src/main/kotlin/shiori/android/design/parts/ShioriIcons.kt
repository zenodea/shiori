package shiori.android.design.parts

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The line icons of the mockups, 24x24. Tint them with `Icon(tint = ...)`. */
object ShioriIcons {
    val Shelf = icon("Shelf", 2f, "M5 4h4v16H5zM9 4h4v16H9zM14 5.5l3.8-1 3.7 15-3.8 1z")
    val Home = icon("Home", 2f, "M4 11l8-7 8 7M6 9.5V20h12V9.5M10 20v-5h4v5")
    val Bell = icon("Bell", 2f, "M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 21h4")
    val Flower = icon("Flower", 1.9f, "M8.40 5.76A4.03 4.03 0 0 1 15.60 5.76A4.03 4.03 0 0 1 19.20 12.00A4.03 4.03 0 0 1 15.60 18.24A4.03 4.03 0 0 1 8.40 18.24A4.03 4.03 0 0 1 4.80 12.00A4.03 4.03 0 0 1 8.40 5.76z", "M9 12.2l2.1 2.1L15 10.2")
    val Strip = icon("Strip", 2f, "M7 3h10v18H7zM12 7.5v8.500M9 13l3 3 3-3")
    val Compass = icon("Compass", 2f, circle(12f, 12f, 9f), "M15.5 8.5l-2 5-5 2 2-5z")
    val Activity = icon("Activity", 2f, "M12 4v10M8 10l4 4 4-4M5 16v2a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-2")
    val Sliders = icon("Sliders", 1.9f, "M4 7h10M18 7h2M4 17h4M12 17h8", circle(16f, 7f, 2f), circle(10f, 17f, 2f))
    val Filter = icon("Filter", 2f, "M4 7h16M7 12h10M10 17h4")
    val Search = icon("Search", 2f, circle(11f, 11f, 7f), "M20 20l-3.5-3.5")
    val Plus = icon("Plus", 2.2f, "M12 5v14M5 12h14")
    val Back = icon("Back", 2.2f, "M15 5l-7 7 7 7")
    val Forward = icon("Forward", 2.2f, "M9 5l7 7-7 7")
    val Down = icon("Down", 2.4f, "M6 9l6 6 6-6")
    val Close = icon("Close", 2.2f, "M6 6l12 12M18 6L6 18")
    val Check = icon("Check", 2.6f, "M5 12.5l4.5 4.5L19 7.5")
    val Download = icon("Download", 2f, "M12 4v11M7 10l5 5 5-5M5 20h14")
    val Trash = icon("Trash", 1.9f, "M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5")
    val Book = icon("Book", 2f, "M12 6c-2-1.5-4.5-2-8-2v14c3.5 0 6 .5 8 2 2-1.5 4.5-2 8-2V4c-3.5 0-6 .5-8 2zM12 6v14")
    val Retry = icon("Retry", 2f, "M20 12a8 8 0 1 1-2.5-5.8M20 4v4h-4")
    val Warning = icon("Warning", 2f, "M12 4L2.5 20h19zM12 10v4M12 17v.1")

    val Eye = icon("Eye", 1.9f, "M2.5 12c2.2-4.2 5.4-6.5 9.5-6.5s7.3 2.3 9.500 6.5c-2.2 4.2-5.4 6.5-9.500 6.5s-7.3-2.3-9.500-6.5z", circle(12f, 12f, 2.8f))
    val EyeOff = icon("EyeOff", 1.9f, "M2.5 12c2.2-4.2 5.4-6.5 9.5-6.5s7.3 2.3 9.500 6.5c-2.2 4.2-5.4 6.5-9.500 6.5s-7.3-2.3-9.500-6.5z", circle(12f, 12f, 2.8f), "M4 20L20 4")

    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"

    private fun icon(name: String, stroke: Float, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach {
                addPath(
                    pathData = addPathNodes(it),
                    pathFillType = PathFillType.NonZero,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = stroke,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
