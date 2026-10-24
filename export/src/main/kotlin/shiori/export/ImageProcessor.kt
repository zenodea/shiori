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
import kotlin.math.floor
import kotlin.math.roundToInt

/** Options that affect the page image presented to a Kindle. */
data class ImageProcessingOptions(
    val splitSpreads: Boolean = true,
    val rightToLeft: Boolean = true,
    val jpegQuality: Float = 0.85f,
    val cropPageMargins: Boolean = true,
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
        return panels.map { panel -> encode(prepare(panel, model, options.cropPageMargins), options.jpegQuality) }
    }

    fun previewPage(bytes: ByteArray, model: KindleModel, options: ImageProcessingOptions = ImageProcessingOptions()): ByteArray =
        process(bytes, model, options).first()

    private fun splitSpread(image: BufferedImage, rightToLeft: Boolean): List<BufferedImage> {
        val midpoint = image.width / 2
        val left = image.getSubimage(0, 0, midpoint, image.height)
        val right = image.getSubimage(midpoint, 0, image.width - midpoint, image.height)
        return if (rightToLeft) listOf(right, left) else listOf(left, right)
    }

    private fun prepare(source: BufferedImage, model: KindleModel, cropPageMargins: Boolean): BufferedImage {
        val page = if (cropPageMargins) cropUniformMargins(source) else source
        val scale = minOf(model.widthPx.toDouble() / page.width, model.heightPx.toDouble() / page.height)
        val width = maxOf(1, (page.width * scale).roundToInt().coerceAtMost(model.widthPx))
        val height = maxOf(1, (page.height * scale).roundToInt().coerceAtMost(model.heightPx))
        val type = if (model.color) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_BYTE_GRAY
        val result = BufferedImage(width, height, type)
        val graphics = result.createGraphics()
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        graphics.color = java.awt.Color.WHITE
        graphics.fillRect(0, 0, width, height)
        graphics.drawImage(page, 0, 0, width, height, null)
        graphics.dispose()
        return result
    }

    private fun cropUniformMargins(source: BufferedImage): BufferedImage {
        val maxHorizontalCrop = floor(source.width * MAX_MARGIN_FRACTION).toInt()
        val maxVerticalCrop = floor(source.height * MAX_MARGIN_FRACTION).toInt()
        val left = safeCrop(trimUniformLines(source, horizontal = false, fromEnd = false, maxLines = maxHorizontalCrop))
        val right = safeCrop(trimUniformLines(source, horizontal = false, fromEnd = true, maxLines = maxHorizontalCrop))
        val top = safeCrop(trimUniformLines(source, horizontal = true, fromEnd = false, maxLines = maxVerticalCrop))
        val bottom = safeCrop(trimUniformLines(source, horizontal = true, fromEnd = true, maxLines = maxVerticalCrop))
        val x = left.coerceAtMost(source.width - 1)
        val y = top.coerceAtMost(source.height - 1)
        val width = (source.width - left - right).coerceAtLeast(1)
        val height = (source.height - top - bottom).coerceAtLeast(1)
        return if (x == 0 && y == 0 && width == source.width && height == source.height) source
        else source.getSubimage(x, y, width, height)
    }

    private fun trimUniformLines(
        image: BufferedImage,
        horizontal: Boolean,
        fromEnd: Boolean,
        maxLines: Int,
    ): Int {
        val dimension = if (horizontal) image.height else image.width
        val length = if (horizontal) image.width else image.height
        var lines = 0
        while (lines < maxLines) {
            val coordinate = if (fromEnd) dimension - lines - 1 else lines
            var nearWhite = 0
            var nearBlack = 0
            for (offset in 0 until length) {
                val x = if (horizontal) offset else coordinate
                val y = if (horizontal) coordinate else offset
                val pixel = image.getRGB(x, y)
                val red = (pixel ushr 16) and 0xff
                val green = (pixel ushr 8) and 0xff
                val blue = pixel and 0xff
                val luminance = (2126 * red + 7152 * green + 722 * blue) / 10_000
                if (luminance > NEAR_WHITE_THRESHOLD) nearWhite++
                if (luminance < NEAR_BLACK_THRESHOLD) nearBlack++
            }
            val uniformRatio = maxOf(nearWhite, nearBlack).toDouble() / length
            if (uniformRatio < UNIFORM_LINE_RATIO) break
            lines++
        }
        return lines
    }

    private fun safeCrop(uniformLines: Int): Int = (uniformLines - MARGIN_SAFETY_PIXELS).coerceAtLeast(0)

    /**
     * Centres a processed page on a canvas exactly the size of the Kindle screen. Fixed-layout Kindle books
     * expect every page at the book's original resolution; narrower pages are otherwise laid out off-centre
     * with a white gap at the top. Pages already at the screen size are returned unchanged.
     */
    fun fillScreen(jpeg: ByteArray, model: KindleModel, quality: Float): ByteArray {
        val page = ImageIO.read(ByteArrayInputStream(jpeg)) ?: throw IllegalArgumentException("Could not decode processed page")
        if (page.width == model.widthPx && page.height == model.heightPx) return jpeg
        val type = if (model.color) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_BYTE_GRAY
        val canvas = BufferedImage(model.widthPx, model.heightPx, type)
        val graphics = canvas.createGraphics()
        try {
            graphics.color = java.awt.Color.WHITE
            graphics.fillRect(0, 0, canvas.width, canvas.height)
            graphics.drawImage(page, (canvas.width - page.width) / 2, (canvas.height - page.height) / 2, null)
        } finally {
            graphics.dispose()
        }
        return encode(canvas, quality)
    }

    internal fun encode(image: BufferedImage, quality: Float): ByteArray {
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

    private companion object {
        const val NEAR_WHITE_THRESHOLD = 245
        const val NEAR_BLACK_THRESHOLD = 10
        const val UNIFORM_LINE_RATIO = 0.985
        const val MAX_MARGIN_FRACTION = 0.15
        const val MARGIN_SAFETY_PIXELS = 2
    }
}
