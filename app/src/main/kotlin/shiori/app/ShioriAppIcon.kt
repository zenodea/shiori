package shiori.app

import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.InputStream
import javax.imageio.ImageIO

internal data class ShioriAppIcon(
    val painter: Painter,
    val taskbarImage: BufferedImage,
)

internal fun renderShioriAppIcon(
    resource: InputStream = object {}.javaClass.getResourceAsStream("/icon/shiori-icon.svg")
        ?: error("Missing SVG resource: /icon/shiori-icon.svg"),
    size: Int = 256,
): ShioriAppIcon {
    require(size > 0)
    val svgData = Data.makeFromBytes(resource.use(InputStream::readBytes))
    val dom = SVGDOM(svgData)
    val surface = Surface.makeRasterN32Premul(size, size)
    try {
        // The SVG has explicit 512×512 dimensions. setContainerSize alone does not
        // override those, so drawing into a 256px surface used to clip three quarters.
        // Leave a little transparent breathing room for the Dock's icon mask.
        surface.canvas.clear(0x00000000)
        dom.setContainerSize(512f, 512f)
        val padding = size / 16f
        surface.canvas.translate(padding, padding)
        surface.canvas.scale((size - 2 * padding) / 512f, (size - 2 * padding) / 512f)
        dom.render(surface.canvas)
        val snapshot = surface.makeImageSnapshot()
        try {
            val pngData = snapshot.encodeToData(EncodedImageFormat.PNG)
                ?: error("Could not render the Shiori SVG icon to PNG")
            val png = try {
                pngData.bytes
            } finally {
                pngData.close()
            }
            val taskbarImage = ImageIO.read(ByteArrayInputStream(png))
                ?: error("Could not decode the rendered Shiori PNG icon")
            val skiaImage = SkiaImage.makeFromEncoded(png)
            return ShioriAppIcon(
                painter = BitmapPainter(skiaImage.toComposeImageBitmap()),
                taskbarImage = taskbarImage,
            )
        } finally {
            snapshot.close()
        }
    } finally {
        dom.close()
        svgData.close()
        surface.close()
    }
}
