package shiori.app

import java.io.File
import javax.imageio.ImageIO

/** Build-only command: render the same padded vector as the window/Dock icon. */
internal fun writePackagingIcons(directory: File) {
    val iconset = File(directory, "Shiori.iconset").apply { mkdirs() }
    val images = listOf(16, 32, 64, 128, 256, 512, 1024).associateWith { size ->
        renderShioriAppIcon(size = size).taskbarImage
    }
    for (size in listOf(16, 32, 128, 256, 512)) {
        ImageIO.write(images.getValue(size), "png", File(iconset, "icon_${size}x$size.png"))
        ImageIO.write(images.getValue(size * 2), "png", File(iconset, "icon_${size}x$size@2x.png"))
    }
    ImageIO.write(images.getValue(512), "png", File(directory, "shiori.png"))
}
