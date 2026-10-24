package shiori.export

import shiori.core.Chapter
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A device-prepared JPEG page, including its viewport dimensions. */
data class EpubImagePage(
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
)

data class EpubChapter(
    val chapter: Chapter,
    val pages: List<EpubImagePage>,
)

data class EpubMetadata(
    val title: String,
    val series: String,
    val creator: String,
    val language: String = "ja",
    val partIndex: Int = 1,
    val coverImage: EpubImagePage? = null,
)

fun interface EpubWriter {
    fun build(target: Path, metadata: EpubMetadata, chapters: List<EpubChapter>, rightToLeft: Boolean)
}

/** Produces an EPUB 3 fixed-layout image book. */
class EpubBuilder : EpubWriter {
    override fun build(target: Path, metadata: EpubMetadata, chapters: List<EpubChapter>, rightToLeft: Boolean) {
        require(chapters.isNotEmpty() && chapters.any { it.pages.isNotEmpty() }) { "An EPUB must contain at least one page" }
        Files.createDirectories(target.toAbsolutePath().parent)
        val pages = chapters.flatMap { chapter -> chapter.pages.map { chapter.chapter to it } }
        val cover = metadata.coverImage ?: pages.first().second
        ZipOutputStream(Files.newOutputStream(target)).use { zip ->
            putStored(zip, "mimetype", "application/epub+zip".toByteArray(Charsets.US_ASCII))
            putDeflated(zip, "META-INF/container.xml", containerXml().toByteArray(Charsets.UTF_8))
            putDeflated(zip, "OEBPS/content.opf", contentOpf(metadata, pages, chapters, rightToLeft).toByteArray(Charsets.UTF_8))
            putDeflated(zip, "OEBPS/nav.xhtml", navXhtml(chapters).toByteArray(Charsets.UTF_8))

            putDeflated(zip, "OEBPS/cover.xhtml", pageXhtml("images/cover-image.jpg", cover.width, cover.height, "cover"))
            putStored(zip, "OEBPS/images/cover-image.jpg", cover.bytes)
            pages.forEachIndexed { index, (_, page) ->
                val name = pageName(index + 1)
                putDeflated(zip, "OEBPS/$name.xhtml", pageXhtml("images/$name.jpg", page.width, page.height, "page"))
                putStored(zip, "OEBPS/images/$name.jpg", page.bytes)
            }
        }
    }

    private fun containerXml() = """<?xml version="1.0" encoding="UTF-8"?>
        <container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0">
          <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
        </container>""".trimIndent()

    private fun contentOpf(
        metadata: EpubMetadata,
        pages: List<Pair<Chapter, EpubImagePage>>,
        chapters: List<EpubChapter>,
        rtl: Boolean,
    ): String {
        val escapedTitle = xml(metadata.title)
        val escapedSeries = xml(metadata.series)
        val escapedCreator = xml(metadata.creator)
        val escapedLanguage = xml(metadata.language)
        val manifest = buildString {
            appendLine("<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>")
            appendLine("<item id=\"cover-page\" href=\"cover.xhtml\" media-type=\"application/xhtml+xml\"/>")
            appendLine("<item id=\"cover-image\" href=\"images/cover-image.jpg\" media-type=\"image/jpeg\" properties=\"cover-image\"/>")
            pages.forEachIndexed { index, (_, page) ->
                val name = pageName(index + 1)
                appendLine("<item id=\"image-${index + 1}\" href=\"images/$name.jpg\" media-type=\"image/jpeg\"/>")
                appendLine("<item id=\"page-${index + 1}\" href=\"$name.xhtml\" media-type=\"application/xhtml+xml\"/>")
            }
        }
        val spine = buildString {
            appendLine("<itemref idref=\"cover-page\"/>")
            pages.indices.forEach { appendLine("<itemref idref=\"page-${it + 1}\"/>") }
        }
        val progression = if (rtl) " page-progression-direction=\"rtl\"" else ""
        // The Kindle fixed-layout metadata KindleGen reads. Calibre ignores it, so KindleDocType also writes the EXTH flags.
        val screen = pages.firstOrNull()?.second
        val kindleFixedLayout = listOfNotNull(
            "<meta name=\"fixed-layout\" content=\"true\"/>",
            screen?.let { "<meta name=\"original-resolution\" content=\"${it.width}x${it.height}\"/>" },
            "<meta name=\"book-type\" content=\"comic\"/>",
            if (rtl) "<meta name=\"primary-writing-mode\" content=\"horizontal-rl\"/>" else null,
            "<meta name=\"zero-gutter\" content=\"true\"/>",
            "<meta name=\"zero-margin\" content=\"true\"/>",
            "<meta name=\"orientation-lock\" content=\"portrait\"/>",
            "<meta name=\"region-mag\" content=\"false\"/>",
        ).joinToString("")
        val identifier = UUID.nameUUIDFromBytes("${metadata.title}|${metadata.partIndex}".toByteArray(Charsets.UTF_8))
        val modified = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()
        return """<?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:calibre="http://calibre.kovidgoyal.net/2009/metadata" version="3.0" unique-identifier="book-id">
              <metadata xmlns:rendition="http://www.idpf.org/vocab/rendition/#">
                <dc:identifier id="book-id">urn:uuid:$identifier</dc:identifier>
                <dc:title>$escapedTitle</dc:title><dc:creator>$escapedCreator</dc:creator><dc:language>$escapedLanguage</dc:language>
                <meta property="dcterms:modified">$modified</meta>
                <meta property="rendition:layout">pre-paginated</meta>
                <meta property="rendition:orientation">portrait</meta>
                <meta property="belongs-to-collection" id="series">$escapedSeries</meta>
                <meta refines="#series" property="collection-type">series</meta>
                <meta refines="#series" property="group-position">${metadata.partIndex}</meta>
                <meta name="calibre:series" content="$escapedSeries"/>
                <meta name="calibre:series_index" content="${metadata.partIndex}"/>
                $kindleFixedLayout
              </metadata>
              <manifest>$manifest</manifest>
              <spine$progression>$spine</spine>
            </package>""".trimIndent()
    }

    private fun navXhtml(chapters: List<EpubChapter>): String {
        val items = chapters.mapIndexed { index, chapter ->
            val pageIndex = chapters.take(index).sumOf { it.pages.size } + 1
            "<li><a href=\"${pageName(pageIndex)}.xhtml\">${xml(chapter.chapter.name.ifBlank { "Chapter ${chapter.chapter.number}" })}</a></li>"
        }.joinToString("\n")
        return """<?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="en">
              <head><title>Contents</title></head><body><nav epub:type="toc" id="toc"><h1>Contents</h1><ol>$items</ol></nav></body>
            </html>""".trimIndent()
    }

    /**
     * Kindle fixed-layout page markup: the image at its exact pixel size inside a plain block. Percentage
     * sizes with object-fit made the Kindle centre each page in a box taller than the screen, pushing it down.
     */
    private fun pageXhtml(imageHref: String, width: Int, height: Int, alt: String): ByteArray =
        """<?xml version="1.0" encoding="UTF-8"?>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
              <head><title>${xml(alt)}</title><meta name="viewport" content="width=$width, height=$height"/><style>@page{margin:0;}body{display:block;margin:0;padding:0;}</style></head>
              <body epub:type="${if (alt == "cover") "cover" else "bodymatter"}"><div style="text-align:center;top:0.0%;"><img width="$width" height="$height" src="$imageHref" alt="${xml(alt)}"/></div></body>
            </html>""".trimIndent().toByteArray(Charsets.UTF_8)

    private fun pageName(index: Int) = "page-${index.toString().padStart(5, '0')}"

    private fun xml(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

    private fun putStored(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        val entry = ZipEntry(name)
        entry.method = ZipEntry.STORED
        entry.size = bytes.size.toLong()
        entry.compressedSize = bytes.size.toLong()
        entry.crc = CRC32().apply { update(bytes) }.value
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    private fun putDeflated(zip: ZipOutputStream, name: String, bytes: ByteArray) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(bytes)
        zip.closeEntry()
    }
}
