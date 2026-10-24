package shiori.app.fake

import java.awt.Color
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** Demo-mode manga cover (a free-licence illustration bundled for screenshots); never used for real sources. */
internal fun demoCoverBytes(): ByteArray =
    object {}.javaClass.getResourceAsStream("/demo/cover.jpg")?.use { it.readBytes() } ?: drawnDemoCoverBytes()

/** Fallback drawing when the bundled demo cover is unavailable. */
private fun drawnDemoCoverBytes(): ByteArray {
    val image = BufferedImage(536, 724, BufferedImage.TYPE_INT_RGB)
    val g = image.createGraphics()
    try {
        g.paint = GradientPaint(0f, 0f, Color(244, 205, 184), 536f, 724f, Color(60, 44, 80))
        g.fillRect(0, 0, image.width, image.height)
        g.color = Color(255, 235, 201)
        g.fillOval(210, 85, 170, 170)
        g.color = Color(47, 38, 59)
        for (i in 0..6) g.fillRect(i * 95 - 20, 450 - (i % 3) * 60, 85, 350)
    } finally { g.dispose() }
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}
