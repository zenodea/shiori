package shiori.export

import kotlinx.coroutines.runBlocking
import shiori.core.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import kotlin.test.*

class ExportAppearanceTest {
    private val chapters = (1..3).map { Chapter("$it", "m", it.toDouble(), "Chapter $it") }
    private val manga = Manga("m", "s", "Original", url = "manga", coverUrl = "cover")
    private val source = ByteArrayOutputStream().also { output ->
        val image = BufferedImage(300, 430, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        g.color = Color(170, 140, 120); g.fillRect(0, 0, 300, 430); g.dispose()
        ImageIO.write(image, "png", output)
    }.toByteArray()

    @Test fun `labels opt in expand per final group and allow custom or blank text`() {
        assertNull(ExportAppearance().labelFor(1, chapters))
        val settings = ExportAppearance(coverLabelEnabled = true, coverLabelTemplate = "Part {part} Ch {chapters}")
        assertEquals("Part 02 Ch 1–3", settings.labelFor(2, chapters))
        assertEquals("Part 04 Ch 3", settings.labelFor(4, chapters.takeLast(1)))
        assertEquals("My label", settings.copy(coverLabelTemplate = "My label").labelFor(1, chapters))
        assertNull(settings.copy(coverLabelTemplate = "  ").labelFor(1, chapters))
        assertEquals("Original", settings.copy(title = "  ").resolvedTitle("Original"))
        assertEquals("Edited", settings.copy(title = " Edited ").resolvedTitle("Original"))
    }

    @Test fun `renderer uses upright graphemes and disabling preserves original bytes`() {
        assertEquals(listOf("A", " ", "e\u0301", "本"), verticalGlyphs("A e\u0301本"))
        val renderer = CoverRenderer()
        val base = renderer.prepare(source, KindlePresets.default, cropPageMargins = false)
        assertSame(base, renderer.label(base, null))
        val labelled = renderer.label(base, "PART 01")
        assertEquals(base.width, labelled.width)
        assertEquals(base.height, labelled.height)
        assertFalse(base.bytes.contentEquals(labelled.bytes))
        val original = ImageIO.read(base.bytes.inputStream())
        val image = ImageIO.read(labelled.bytes.inputStream())
        assertTrue(Color(image.getRGB(5, 5)).red < 40, "High-contrast left strip")
        assertTrue(kotlin.math.abs(Color(image.getRGB(image.width - 10, 10)).red - Color(original.getRGB(image.width - 10, 10)).red) <= 3, "Artwork outside strip retained")
        val whiteRows = (0 until image.height).count { y -> (1 until (image.width * 0.16).toInt()).any { x -> Color(image.getRGB(x, y)).red > 220 } }
        assertTrue(whiteRows > 100, "Upright letters spread vertically, rather than one horizontal line")
        assertContentEquals(base.bytes, renderer.label(base, "").bytes)
    }

    @Test fun `exports custom metadata names and unique covers matching preview without altering pages`() = runBlocking {
        val directory = Files.createTempDirectory("cover-export-test")
        try {
            val appearance = ExportAppearance("My <Book> / Title", true)
            val request = ExportRequest(manga, chapters.take(2), ExportRoute.SEND_TO_KINDLE, 1, directory, cropPageMargins = false, appearance = appearance)
            val exporter = KindleExporter(PageProvider { listOf(Page(0, it.id)) }, PageFetcher { source })
            val result = exporter.export(request) {}
            assertEquals(2, result.files.size)
            val renderer = CoverRenderer()
            val base = renderer.prepare(source, request.kindleModel, false)
            result.files.forEachIndexed { index, path ->
                assertTrue(path.fileName.toString().startsWith("My -Book- - Title — Part 0${index + 1}"))
                ZipFile(path.toFile()).use { zip ->
                    fun bytes(name: String) = zip.getInputStream(zip.getEntry(name)).use { it.readBytes() }
                    val opf = bytes("OEBPS/content.opf").decodeToString()
                    assertTrue(opf.contains("<dc:title>My &lt;Book&gt; / Title — Part 0${index + 1}</dc:title>"))
                    assertTrue(opf.contains("My &lt;Book&gt; / Title</meta>"))
                    assertTrue(bytes("OEBPS/cover.xhtml").decodeToString().contains("src=\"images/cover-image.jpg\""))
                    assertContentEquals(renderer.label(base, "Part 0${index + 1}").bytes, bytes("OEBPS/images/cover-image.jpg"))
                    assertContentEquals(base.bytes, bytes("OEBPS/images/page-00001.jpg"), "Original chapter page remains unlabelled")
                }
            }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun `fallback cover gets label and size cap regenerates final part numbering`() = runBlocking {
        val directory = Files.createTempDirectory("cover-resplit-test")
        try {
            val observed = mutableListOf<Pair<EpubMetadata, List<EpubChapter>>>()
            val writer = EpubWriter { path, metadata, pages, _ ->
                observed += metadata to pages
                Files.write(path, ByteArray(if (pages.size > 1) 101 else 20))
            }
            val exporter = KindleExporter(PageProvider { listOf(Page(0, it.id)) }, PageFetcher { source }, epubWriter = writer, sendToKindleMaxBytes = 100)
            exporter.export(ExportRequest(manga.copy(coverUrl = null), chapters, ExportRoute.SEND_TO_KINDLE, 3, directory,
                cropPageMargins = false, appearance = ExportAppearance(coverLabelEnabled = true, coverLabelTemplate = "{part}: {chapters}"))) {}
            assertEquals(4, observed.size, "Initial group plus three final groups")
            observed.drop(1).forEachIndexed { i, (metadata, pages) ->
                assertEquals(i + 1, metadata.partIndex)
                assertEquals(1, pages.size)
                assertContentEquals(CoverRenderer().label(pages.single().pages.single(), "0${i + 1}: ${i + 1}").bytes, metadata.coverImage!!.bytes)
            }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "SHIORI_CALIBRE_AUDIT", matches = "1")
    fun `installed Calibre carries the edited title and labelled cover into AZW3`() = runBlocking<Unit> {
        val calibre = assertIs<CalibreStatus.Available>(CalibreConverter().isAvailable())
        val directory = Files.createTempDirectory("cover-calibre-audit")
        try {
            val request = ExportRequest(manga, chapters.take(1), ExportRoute.USB, 1, directory,
                cropPageMargins = false, appearance = ExportAppearance("Cover audit", true))
            val result = KindleExporter(PageProvider { listOf(Page(0, it.id)) }, PageFetcher { source }).export(request) {}
            val book = result.files.single()
            val coverPath = directory.resolve("extracted-cover.jpg")
            val metaTool = java.nio.file.Path.of(calibre.path).parent.resolve("ebook-meta")
            val process = ProcessBuilder(metaTool.toString(), book.toString(), "--get-cover", coverPath.toString()).redirectErrorStream(true).start()
            val log = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), log)
            assertTrue(log.contains("Cover audit — Part 01"), log)
            val cover = ImageIO.read(coverPath.toFile())
            assertNotNull(cover)
            assertTrue(Color(cover.getRGB(3, 3)).red < 40, "Cover label strip survives conversion")
            val glyphRows = (0 until cover.height).count { y -> (1 until (cover.width * 0.16).toInt()).any { x -> Color(cover.getRGB(x, y)).red > 220 } }
            assertTrue(glyphRows > 100, "Stacked label survives conversion")
            System.getenv("SHIORI_EXPORT_ARTIFACTS")?.let { location ->
                val artifacts = Files.createDirectories(java.nio.file.Path.of(location))
                Files.copy(book, artifacts.resolve(book.fileName), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                Files.copy(coverPath, artifacts.resolve(coverPath.fileName), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun `unicode limits preserve supplementary characters and discard lone surrogates`() {
        val emoji = "\uD83D\uDE00"
        val cjk = "\uD840\uDC00"
        val title = "a".repeat(119) + emoji + "too long"
        val limited = sanitizeExportText(title, ExportAppearance.MAX_TITLE_LENGTH)
        assertEquals("a".repeat(119) + emoji, limited)
        assertEquals(120, limited.codePointCount(0, limited.length))
        assertEquals("x".repeat(79) + cjk, sanitizeExportText("x".repeat(79) + cjk + "z", ExportAppearance.MAX_LABEL_LENGTH))
        assertEquals("Book", ExportAppearance(title = "\uD83DBook\uDC00").resolvedTitle("Original"))
        assertEquals("Book", FileNameFormatter.sanitize("\uD83DBook\uDC00"))
        val path = FileNameFormatter.uniquePath(java.nio.file.Path.of("/tmp"), FileNameFormatter.baseName("\uD83DBook\uDC00", 1, chapters, chapters) + ".epub")
        assertEquals("Book — Part 01 — Chapters 001–003.epub", path.fileName.toString())
    }

    @Test fun `dot-prefixed titles cannot create hidden export files`() {
        assertEquals("hack--Sign", FileNameFormatter.sanitize(" .hack//Sign"))
        assertEquals("book", FileNameFormatter.sanitize("... . book. "))
        assertTrue(FileNameFormatter.baseName("...", 1, chapters, chapters).startsWith("Manga —"))
        assertFalse(FileNameFormatter.baseName(".hack//Sign", 1, chapters, chapters).startsWith('.'))
    }

    @Test fun `custom multibyte filenames stay within filesystem limits`() {
        val name = FileNameFormatter.baseName("漫画".repeat(60), 1, chapters, chapters) + ".epub"
        assertTrue(name.toByteArray().size < 255)
        assertFalse(name.contains('\uFFFD'))
        assertTrue(name.endsWith("Chapters 001–003.epub"))
    }
}
