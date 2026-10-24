package shiori.export

import shiori.core.KindleModel
import java.awt.Color
import java.awt.Font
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
        val jpeg = processor.process(bytes, model, ImageProcessingOptions(
            splitSpreads = !mangaCover && splitSpreads,
            rightToLeft = rightToLeft,
            jpegQuality = quality,
            cropPageMargins = cropPageMargins,
        )).first()
        val image = ImageIO.read(ByteArrayInputStream(jpeg)) ?: error("Could not decode cover")
        return EpubImagePage(jpeg, image.width, image.height)
    }

    /** Only the cover gets a label. Never alter the original chapter page or source bytes. */
    fun label(cover: EpubImagePage, text: String?, quality: Float = 0.85f): EpubImagePage {
        if (text.isNullOrBlank()) return cover
        val source = ImageIO.read(ByteArrayInputStream(cover.bytes)) ?: error("Could not decode cover")
        val image = BufferedImage(source.width, source.height,
            if (source.colorModel.numColorComponents == 1) BufferedImage.TYPE_BYTE_GRAY else BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            g.drawImage(source, 0, 0, null)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            val strip = (image.width * 0.16).roundToInt().coerceAtLeast(1)
            g.color = Color.BLACK
            g.fillRect(0, 0, strip, image.height)
            val glyphs = verticalGlyphs(text)
            if (glyphs.isNotEmpty()) {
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
                    val x = (strip - metrics.stringWidth(glyph)) / 2
                    val baseline = start + slot * index + (slot - metrics.height) / 2 + metrics.ascent
                    g.drawString(glyph, x.toFloat(), baseline.toFloat())
                }
            }
        } finally {
            g.dispose()
        }
        return EpubImagePage(processor.encode(image, quality), image.width, image.height)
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
