package shiori.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.loadSvgPainter

@Composable
fun rememberShioriIconPainter(): Painter {
    val density = LocalDensity.current
    return remember(density) {
        val stream = object {}.javaClass.getResourceAsStream("/icon/shiori-icon.svg")
            ?: error("Missing SVG resource: /icon/shiori-icon.svg")
        stream.use { loadSvgPainter(it, density) }
    }
}
