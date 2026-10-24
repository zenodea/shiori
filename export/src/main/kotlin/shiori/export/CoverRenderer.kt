package shiori.export

import shiori.core.CoverLabelPosition
import shiori.core.KindleModel
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.text.BreakIterator
import java.util.Locale
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/** Shared by the on-screen preview and final EPUB (also the input to AZW3 conversion). */
class CoverRenderer(private val processor: ImageProcessor = ImageProcessor()) {
    fun prepare(
        bytes: ByteArray,
        model: KindleModel,
        cropPageMargins: Boolean,
        mangaCover: Boolean = true,
        rightToLeft: Boolean = true,
        splitSpreads: Boolean = true,
        quality: Float = 0.85f,
    ): EpubImagePage {
        val processed = processor.process(bytes, model, ImageProcessingOptions(
            splitSpreads = !mangaCover && splitSpreads,
            rightToLeft = rightToLeft,
            jpegQuality = quality,
            cropPageMargins = cropPageMargins,
        )).first()
        // Same full-screen canvas as the pages, so the label sits on the screen edge.
        val jpeg = processor.fillScreen(processed, model, quality)
        val image = ImageIO.read(ByteArrayInputStream(jpeg)) ?: error("Could not decode cover")
        return EpubImagePage(jpeg, image.width, image.height)
    }

    /** Only the cover gets a label. Never alter the original chapter page or source bytes. */
    fun label(
        cover: EpubImagePage,
        text: String?,
        quality: Float = 0.85f,
        position: CoverLabelPosition = CoverLabelPosition.LEFT,
    ): EpubImagePage {
        if (text.isNullOrBlank()) return cover
        val source = ImageIO.read(ByteArrayInputStream(cover.bytes)) ?: error("Could not decode cover")
        val image = BufferedImage(source.width, source.height,
            if (source.colorModel.numColorComponents == 1) BufferedImage.TYPE_BYTE_GRAY else BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.drawImage(source, 0, 0, null)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            when (position) {
                CoverLabelPosition.LEFT, CoverLabelPosition.RIGHT -> drawVertical(g, image, text, position == CoverLabelPosition.RIGHT)
                CoverLabelPosition.TOP, CoverLabelPosition.BOTTOM -> drawHorizontal(g, image, text, position == CoverLabelPosition.BOTTOM)
            }
        } finally {
            g.dispose()
        }
        return EpubImagePage(processor.encode(image, quality), image.width, image.height)
    }

    /** Upright glyphs stacked down a black strip on the left or right edge. */
    private fun drawVertical(g: Graphics2D, image: BufferedImage, text: String, right: Boolean) {
        val strip = (image.width * 0.16).roundToInt().coerceAtLeast(1)
        val left = if (right) image.width - strip else 0
        g.color = Color.BLACK
        g.fillRect(left, 0, strip, image.height)
        val glyphs = verticalGlyphs(text)
        if (glyphs.isEmpty()) return
        val slot = image.height * 0.88 / glyphs.size
        var size = minOf(strip * 0.72, slot * 0.75).coerceAtLeast(1.0).toFloat()
        var font = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size)
        // Fit the actual metrics as well as the character count (wide CJK/emoji included).
        while (size > 1f) {
            val metrics = g.getFontMetrics(font)
            if (metrics.height <= slot && glyphs.all { metrics.stringWidth(it) <= strip * 0.88 }) break
            size = (size * 0.9f).coerceAtLeast(1f)
            font = font.deriveFont(size)
        }
        g.font = font
        g.color = Color.WHITE
        val metrics = g.fontMetrics
        val start = (image.height - slot * glyphs.size) / 2
        glyphs.forEachIndexed { index, glyph ->
            val x = left + (strip - metrics.stringWidth(glyph)) / 2
            val baseline = start + slot * index + (slot - metrics.height) / 2 + metrics.ascent
            g.drawString(glyph, x.toFloat(), baseline.toFloat())
        }
    }

    /** One line of text centred in a black band across the top or bottom edge. */
    private fun drawHorizontal(g: Graphics2D, image: BufferedImage, text: String, bottom: Boolean) {
        val band = (image.height * 0.09).roundToInt().coerceAtLeast(1)
        val top = if (bottom) image.height - band else 0
        g.color = Color.BLACK
        g.fillRect(0, top, image.width, band)
        val line = text.replace(Regex("\\s+"), " ").trim()
        if (line.isEmpty()) return
        var size = (band * 0.6).coerceAtLeast(1.0).toFloat()
        var font = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size)
        while (size > 1f) {
            val metrics = g.getFontMetrics(font)
            if (metrics.height <= band * 0.9 && metrics.stringWidth(line) <= image.width * 0.9) break
            size = (size * 0.9f).coerceAtLeast(1f)
            font = font.deriveFont(size)
        }
        g.font = font
        g.color = Color.WHITE
        val metrics = g.fontMetrics
        val x = (image.width - metrics.stringWidth(line)) / 2
        val baseline = top + (band - metrics.height) / 2 + metrics.ascent
        g.drawString(line, x.toFloat(), baseline.toFloat())
    }
}

/** Keep combining marks attached; whitespace becomes a deliberate gap between words. */
internal fun verticalGlyphs(text: String): List<String> {
    val normalized = text.replace(Regex("\\s+"), " ").trim()
    val boundaries = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(normalized) }
    return buildList {
        var start = boundaries.first()
        var end = boundaries.next()
        while (end != BreakIterator.DONE) {
            add(normalized.substring(start, end))
            start = end
            end = boundaries.next()
        }
    }
}
