package shiori.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Line icons drawn on a 24×24 grid with round caps and joins, taken from the mockups'
 * SVG paths. Draw them with [ShioriIcon], which tints them.
 */
object ShioriIcons {
    /** Builds a line icon from SVG path data on a 24×24 grid. Arc flags must be space-separated. */
    fun stroked(name: String, pathData: String, strokeWidth: Float = 1.9f): ImageVector =
        ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = addPathNodes(pathData),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = strokeWidth,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    private const val CHECK = "M5 12.5l4.5 4.5L19 7.5"
    private const val CHEVRON_DOWN = "M6 9l6 6 6-6"
    private const val CHEVRON_LEFT = "M15 6l-6 6 6 6"
    private const val CHEVRON_RIGHT = "M9 6l6 6-6 6"

    fun check(strokeWidth: Float = 2.6f): ImageVector = stroked("Check", CHECK, strokeWidth)
    fun chevronDown(strokeWidth: Float = 2.2f): ImageVector = stroked("ChevronDown", CHEVRON_DOWN, strokeWidth)
    fun chevronLeft(strokeWidth: Float = 2.2f): ImageVector = stroked("ChevronLeft", CHEVRON_LEFT, strokeWidth)
    fun chevronRight(strokeWidth: Float = 2.2f): ImageVector = stroked("ChevronRight", CHEVRON_RIGHT, strokeWidth)

    /** Tray with a down arrow: the top bar's Activity button. */
    val Activity: ImageVector by lazy {
        stroked("Activity", "M12 4v10M8 10l4 4 4-4M5 16v2a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-2")
    }

    /** Two sliders: the top bar's Settings button. */
    val Sliders: ImageVector by lazy {
        stroked(
            "Sliders",
            "M4 7h10M18 7h2M4 17h4M12 17h8" +
                "M14 7a2 2 0 1 0 4 0a2 2 0 1 0 -4 0" +
                "M8 17a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        )
    }
    val Check: ImageVector by lazy { check() }
    val ChevronDown: ImageVector by lazy { chevronDown() }
    val ChevronLeft: ImageVector by lazy { chevronLeft() }
    val ChevronRight: ImageVector by lazy { chevronRight() }

    /** Arrow down onto a line. */
    val Download: ImageVector by lazy { stroked("Download", "M12 4v11M7 10l5 5 5-5M5 20h14", 2.2f) }
    val OpenBook: ImageVector by lazy {
        stroked("OpenBook", "M12 6c-2-1.5-4.5-2-8-2v14c3.5 0 6 .5 8 2 2-1.5 4.5-2 8-2V4c-3.5 0-6 .5-8 2zM12 6v14", 2f)
    }
    val Folder: ImageVector by lazy {
        stroked("Folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    }

    /** A bin: lid, handle and a body with two lines. */
    val Trash: ImageVector by lazy {
        stroked(
            "Trash",
            "M4 7h16" +
                "M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2" +
                "M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12" +
                "M10 11v6M14 11v6",
        )
    }
    val Close: ImageVector by lazy { stroked("Close", "M6 6l12 12M18 6L6 18", 2.2f) }

    /** Four corner brackets. */
    val Fullscreen: ImageVector by lazy { stroked("Fullscreen", "M9 4H4v5M15 4h5v5M9 20H4v-5M15 20h5v-5", 2f) }
    val Monitor: ImageVector by lazy {
        stroked("Monitor", "M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM8 20h8M12 16v4", 2f)
    }
    val Sun: ImageVector by lazy {
        stroked(
            "Sun",
            "M8 12a4 4 0 1 0 8 0a4 4 0 1 0 -8 0" +
                "M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5L19 19M5 19l1.5-1.5M17.5 6.5L19 5",
            2f,
        )
    }
    val Moon: ImageVector by lazy { stroked("Moon", "M20 14.5A8 8 0 0 1 9.5 4a8 8 0 1 0 10.5 10.5z", 2f) }
}

/** Draws [icon] at [size], tinted with [tint] (the surrounding content color by default). */
@Composable
fun ShioriIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = LocalContentColor.current,
    contentDescription: String? = null,
) {
    Image(
        painter = rememberVectorPainter(icon),
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint),
    )
}
