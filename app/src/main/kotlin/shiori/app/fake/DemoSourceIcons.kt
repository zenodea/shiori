package shiori.app.fake

import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.Polygon
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Demo-mode source icons: drawn lookalikes, not the sources' real logos; never used for real sources. */
internal fun demoSourceIconBytes(iconUrl: String): ByteArray? {
    val draw: (Graphics2D) -> Unit = when (iconUrl.removePrefix("fake://icon/")) {
        "mangadex" -> ::drawCat
        "mangafox" -> ::drawFox
        "weebcentral" -> ::drawW
        else -> return null
    }
    val image = BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        draw(g)
    } finally { g.dispose() }
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}

// The UI crops icons by 1.4x, so the artwork stays inside the central ~65%.
private const val ICON_SIZE = 112
private val INK = Color(42, 26, 31)

private fun polygon(vararg points: Int) = Polygon(
    IntArray(points.size / 2) { points[it * 2] },
    IntArray(points.size / 2) { points[it * 2 + 1] },
    points.size / 2,
)

private fun Graphics2D.background(color: Color) {
    this.color = color
    fillRect(0, 0, ICON_SIZE, ICON_SIZE)
}

private fun Graphics2D.circle(cx: Int, cy: Int, r: Int) = fillOval(cx - r, cy - r, r * 2, r * 2)

private fun drawCat(g: Graphics2D) {
    g.background(Color(255, 103, 64))
    g.color = Color.WHITE
    g.fillPolygon(polygon(30, 32, 38, 62, 52, 46))
    g.fillPolygon(polygon(82, 32, 74, 62, 60, 46))
    g.circle(56, 62, 23)
    g.color = INK
    g.circle(48, 60, 4)
    g.circle(64, 60, 4)
    g.color = Color(255, 103, 64)
    g.fillPolygon(polygon(52, 68, 60, 68, 56, 72))
}

private fun drawFox(g: Graphics2D) {
    g.background(Color(255, 246, 236))
    g.color = Color(240, 122, 42)
    g.fillPolygon(polygon(32, 28, 48, 48, 36, 56))
    g.fillPolygon(polygon(80, 28, 64, 48, 76, 56))
    g.fillPolygon(polygon(30, 46, 82, 46, 74, 64, 56, 84, 38, 64))
    g.color = Color.WHITE
    g.fillPolygon(polygon(36, 60, 54, 66, 56, 84))
    g.fillPolygon(polygon(76, 60, 58, 66, 56, 84))
    g.color = INK
    g.circle(47, 56, 3)
    g.circle(65, 56, 3)
    g.circle(56, 81, 4)
}

private fun drawW(g: Graphics2D) {
    g.background(Color(75, 42, 123))
    g.color = Color.WHITE
    g.font = Font(Font.SANS_SERIF, Font.BOLD, 52)
    val metrics = g.fontMetrics
    val x = (ICON_SIZE - metrics.stringWidth("W")) / 2
    val y = (ICON_SIZE - metrics.height) / 2 + metrics.ascent
    g.drawString("W", x, y)
}
