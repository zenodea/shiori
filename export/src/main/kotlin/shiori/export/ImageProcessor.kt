package shiori.export

import shiori.core.KindleModel
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

/** Options that affect the page image presented to a Kindle. */
data class ImageProcessingOptions(
    val splitSpreads: Boolean = true,
    val rightToLeft: Boolean = true,
    val jpegQuality: Float = 0.85f,
) {
    init {
        require(jpegQuality in 0.0f..1.0f) { "jpegQuality must be between 0 and 1" }
    }
}

/** Decodes source bytes, prepares device-sized pages and returns JPEG bytes. */
class ImageProcessor {
    fun process(bytes: ByteArray, model: KindleModel, options: ImageProcessingOptions = ImageProcessingOptions()): List<ByteArray> {
        val image = ImageIO.read(ByteArrayInputStream(bytes))
            ?: throw IllegalArgumentException("Unsupported or corrupt image data")
        val panels = if (options.splitSpreads && image.width > image.height) splitSpread(image, options.rightToLeft) else listOf(image)
        return panels.map { panel -> encode(prepare(panel, model), options.jpegQuality) }
    }

    fun previewPage(bytes: ByteArray, model: KindleModel, options: ImageProcessingOptions = ImageProcessingOptions()): ByteArray =
        process(bytes, model, options).first()

    private fun splitSpread(image: BufferedImage, rightToLeft: Boolean): List<BufferedImage> {
        val midpoint = image.width / 2
        val left = image.getSubimage(0, 0, midpoint, image.height)
        val right = image.getSubimage(midpoint, 0, image.width - midpoint, image.height)
        return if (rightToLeft) listOf(right, left) else listOf(left, right)
    }

    private fun prepare(source: BufferedImage, model: KindleModel): BufferedImage {
        val scaleToFit = minOf(model.widthPx.toDouble() / source.width, model.heightPx.toDouble() / source.height)
        // Avoid softening normal artwork. Only enlarge genuinely tiny scans, and cap enlargement at 2x.
        val scale = when {
            scaleToFit <= 1.0 -> scaleToFit
            source.width < model.widthPx * 0.5 && source.height < model.heightPx * 0.5 -> minOf(scaleToFit, 2.0)
            else -> 1.0
        }
        val width = maxOf(1, (source.width * scale).toInt())
        val height = maxOf(1, (source.height * scale).toInt())
        val type = if (model.color) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_BYTE_GRAY
        val result = BufferedImage(width, height, type)
        val graphics = result.createGraphics()
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        if (model.color) {
            graphics.color = java.awt.Color.WHITE
            graphics.fillRect(0, 0, width, height)
        }
        graphics.drawImage(source, 0, 0, width, height, null)
        graphics.dispose()
        return result
    }

    private fun encode(image: BufferedImage, quality: Float): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").asSequence().firstOrNull()
            ?: error("No JPEG ImageIO writer is installed")
        val output = ByteArrayOutputStream()
        try {
            MemoryCacheImageOutputStream(output).use { imageOutput ->
                writer.output = imageOutput
                val parameters = writer.defaultWriteParam
                if (parameters.canWriteCompressed()) {
                    parameters.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    parameters.compressionQuality = quality
                }
                writer.write(null, IIOImage(image, null, null), parameters)
                imageOutput.flush()
            }
        } finally {
            writer.dispose()
        }
        return output.toByteArray()
    }
}
