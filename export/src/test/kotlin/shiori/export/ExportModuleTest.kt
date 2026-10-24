package shiori.export

import kotlinx.coroutines.runBlocking
import shiori.core.Chapter
import shiori.core.ExportRequest
import shiori.core.ExportRoute
import shiori.core.KindlePresets
import shiori.core.Manga
import shiori.core.Page
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ExportModuleTest {
    private val grayscaleModel = KindlePresets.default
    private val colorModel = KindlePresets.all.first { it.family.contains("Colorsoft") }

    @Test
    fun `processor fits portrait, splits spread right first and preserves Colorsoft color`() {
        val portrait = solidImage(1000, 1600, Color.WHITE)
        val fitted = ImageIO.read(ByteArrayInputStream(ImageProcessor().process(png(portrait), grayscaleModel).single()))
        assertTrue(fitted.width <= grayscaleModel.widthPx)
        assertTrue(fitted.height <= grayscaleModel.heightPx)
        assertEquals(1, fitted.colorModel.numColorComponents)
        val grayPixel = Color(fitted.getRGB(fitted.width / 2, fitted.height / 2))
        assertEquals(grayPixel.red, grayPixel.green)
        assertEquals(grayPixel.green, grayPixel.blue)

        val spread = BufferedImage(1600, 900, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().also { graphics ->
                graphics.color = Color.RED
                graphics.fillRect(0, 0, width / 2, height)
                graphics.color = Color.BLUE
                graphics.fillRect(width / 2, 0, width - width / 2, height)
                graphics.dispose()
            }
        }
        val split = ImageProcessor().process(png(spread), colorModel)
        assertEquals(2, split.size)
        val firstPixel = ImageIO.read(ByteArrayInputStream(split.first())).getRGB(100, 100)
        val lastPixel = ImageIO.read(ByteArrayInputStream(split.last())).getRGB(100, 100)
        assertTrue(Color(firstPixel).blue > Color(firstPixel).red, "right-hand blue panel should be first")
        assertTrue(Color(lastPixel).red > Color(lastPixel).blue, "left-hand red panel should be second")

        val colored = ImageProcessor().process(png(spread), colorModel).first()
        val colorImage = ImageIO.read(ByteArrayInputStream(colored))
        assertEquals(3, colorImage.colorModel.numColorComponents)
        assertTrue(Color(colorImage.getRGB(100, 100)).blue > Color(colorImage.getRGB(100, 100)).red)
        val preview = ImageProcessor().previewPage(png(spread), colorModel)
        assertTrue(preview.contentEquals(colored))
    }

    @Test
    fun `builder writes fixed layout EPUB with stored images and chapter nav`() {
        val processor = ImageProcessor()
        val portrait = png(solidImage(500, 800, Color(90, 110, 130)))
        val spread = png(BufferedImage(1600, 900, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().also { graphics ->
                graphics.color = Color.WHITE
                graphics.fillRect(0, 0, width, height)
                graphics.dispose()
            }
        })
        val colorPage = png(solidImage(700, 1000, Color(190, 35, 90)))
        val pageBytes = processor.process(portrait, grayscaleModel) +
            processor.process(spread, grayscaleModel) +
            processor.process(colorPage, colorModel)
        val pages = pageBytes.map { bytes ->
            val image = ImageIO.read(ByteArrayInputStream(bytes))
            EpubImagePage(bytes, image.width, image.height)
        }
        assertEquals(4, pages.size, "one of three source images is a spread and adds one page")
        val chapters = listOf(EpubChapter(chapter(1.0, pageCount = 3), pages))
        val sample = Path.of("build", "sample", "synthetic-manga.epub")
        EpubBuilder().build(
            sample,
            EpubMetadata("Sample Series — Part 01", "Sample Series", "Test Author", partIndex = 1),
            chapters,
            rightToLeft = true,
        )

        ZipFile(sample.toFile()).use { zip ->
            val entries = zip.entries().asSequence().toList()
            assertEquals("mimetype", entries.first().name)
            assertEquals(ZipEntry.STORED, entries.first().method)
            assertEquals("application/epub+zip", zip.getInputStream(entries.first()).bufferedReader().readText())
            assertNotNull(zip.getEntry("META-INF/container.xml"))
            val opf = zip.getInputStream(zip.getEntry("OEBPS/content.opf")).bufferedReader().readText()
            assertTrue(opf.contains("page-progression-direction=\"rtl\""))
            assertTrue(opf.contains("rendition:layout\">pre-paginated"))
            assertTrue(opf.contains("rendition:orientation\">portrait"))
            assertTrue(opf.contains("belongs-to-collection"))
            assertTrue(opf.contains("group-position"))
            assertTrue(opf.contains("calibre:series_index"))
            val nav = zip.getInputStream(zip.getEntry("OEBPS/nav.xhtml")).bufferedReader().readText()
            assertTrue(nav.contains("Chapter 1"))
            val pageEntries = entries.filter { it.name.startsWith("OEBPS/page-") && it.name.endsWith(".xhtml") }
            assertEquals(4, pageEntries.size, "the source pages plus one split-spread page are in the spine")
            assertNotNull(zip.getEntry("OEBPS/cover.xhtml"))
            assertEquals(ZipEntry.STORED, zip.getEntry("OEBPS/images/cover-image.jpg").method)
            val embeddedColor = ImageIO.read(zip.getInputStream(zip.getEntry("OEBPS/images/page-00004.jpg")))
            assertEquals(3, embeddedColor.colorModel.numColorComponents)
            val firstXhtml = zip.getInputStream(zip.getEntry(pageEntries.first().name)).bufferedReader().readText()
            assertTrue(firstXhtml.contains("name=\"viewport\" content=\"width=${pages.first().width}, height=${pages.first().height}"))
            entries.filter { it.name.endsWith(".xml") || it.name.endsWith(".xhtml") }.forEach { entry ->
                zip.getInputStream(entry).use { xml ->
                    javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml)
                }
            }
        }
    }

    @Test
    fun `filename formats decimals, sanitizes and de-dupes`() {
        val selection = listOf(chapter(1.0), chapter(10.5))
        assertEquals(
            "One- Piece — Part 01 — Chapters 001–010.5",
            FileNameFormatter.baseName("One/ Piece", 1, selection, selection),
        )
        val directory = Files.createTempDirectory("shiori-name-test")
        try {
            val first = FileNameFormatter.uniquePath(directory, "Book.epub")
            Files.createFile(first)
            assertEquals(directory.resolve("Book (2).epub"), FileNameFormatter.uniquePath(directory, "Book.epub"))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `send to kindle re-splits oversized multi-chapter part at chapter boundaries`() = runBlocking {
        val directory = Files.createTempDirectory("shiori-cap-test")
        try {
            val fakeWriter = EpubWriter { target, _, chapters, _ ->
                val size = if (chapters.size > 1) 200 else 60
                Files.write(target, ByteArray(size) { 1 })
            }
            val selected = listOf(chapter(1.0, pageCount = 1), chapter(2.0, pageCount = 1))
            val sourcePages = selected.associate { it.id to Page(0, "https://example.invalid/${it.id}.jpg") }
            val exporter = KindleExporter(
                pageProvider = PageProvider { sourcePages[it.id]?.let(::listOf) ?: emptyList() },
                pageFetcher = PageFetcher { png(solidImage(200, 300, Color.WHITE)) },
                epubWriter = fakeWriter,
                sendToKindleMaxBytes = 100,
            )
            val result = exporter.export(request(selected, directory), {})
            assertEquals(2, result.files.size)
            assertTrue(result.files.all { Files.size(it) == 60L })
            assertTrue(result.warnings.single().message.contains("re-split at chapter boundaries"))
            assertEquals(2, result.writtenFiles.size)
            assertEquals("Series — Part 01 — Chapters 001–001.epub", result.files.first().fileName.toString())
            assertEquals("Series — Part 02 — Chapters 002–002.epub", result.files.last().fileName.toString())
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `calibre reports not installed on this machine and profiles match device families`() {
        assertIs<CalibreStatus.NotInstalled>(CalibreConverter().isAvailable())
        assertEquals("kindle", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "kindle-original-2007" }))
        assertEquals("kindle_pw", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "paperwhite-1-2012" }))
        assertEquals("kindle_pw3", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "paperwhite-3-2015" }))
        assertEquals("kindle_voyage", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "voyage-2014" }))
        assertEquals("kindle_oasis", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "oasis-2019" }))
        assertEquals("kindle_scribe", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "scribe-2022" }))
        assertEquals("tablet", CalibreProfiles.profileFor(colorModel))
    }

    private fun request(chapters: List<Chapter>, directory: Path) = ExportRequest(
        manga = Manga("manga", "source", "Series", author = "Author", url = "https://example.invalid/series"),
        chapters = chapters,
        route = ExportRoute.SEND_TO_KINDLE,
        chaptersPerFile = 10,
        outputDirectory = directory,
    )

    private fun chapter(number: Double, pageCount: Int? = null): Chapter = Chapter(
        id = "ch-$number",
        mangaId = "manga",
        number = number,
        name = if (number % 1 == 0.0) "Chapter ${number.toInt()}" else "Chapter $number",
        pageCount = pageCount,
        uploadDate = Instant.parse("2025-01-01T00:00:00Z"),
    )

    private fun solidImage(width: Int, height: Int, color: Color) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        createGraphics().also { graphics ->
            graphics.color = color
            graphics.fillRect(0, 0, width, height)
            graphics.dispose()
        }
    }

    private fun png(image: BufferedImage): ByteArray = ByteArrayOutputStream().use { bytes ->
        ImageIO.write(image, "png", bytes)
        bytes.toByteArray()
    }
}
