package shiori.export

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import java.util.Collections
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicInteger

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
    fun `crop margins then upscale page to Kindle screen size`() {
        val page = BufferedImage(728, 1040, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().also { graphics ->
                graphics.color = Color.WHITE
                graphics.fillRect(0, 0, width, height)
                graphics.color = Color(150, 150, 150)
                graphics.fillRect(40, 40, width - 80, height - 80)
                graphics.dispose()
            }
        }
        val processed = ImageProcessor().process(
            png(page),
            grayscaleModel,
            ImageProcessingOptions(splitSpreads = false, cropPageMargins = true),
        ).single().let { ImageIO.read(ByteArrayInputStream(it)) }

        assertTrue(processed.width <= grayscaleModel.widthPx)
        assertTrue(processed.height <= grayscaleModel.heightPx)
        assertTrue(processed.width == grayscaleModel.widthPx || processed.height == grayscaleModel.heightPx)
        assertEquals(grayscaleModel.heightPx, processed.height, "this portrait scan should fill the device height")
        assertTrue(processed.width.toDouble() / processed.height < 0.69, "the 40px scan borders should be removed before fitting")
        assertTrue(Color(processed.getRGB(processed.width / 2, processed.height / 2)).red < 245, "the cropped scan artwork should remain visible")

        val uncropped = ImageProcessor().process(
            png(page),
            grayscaleModel,
            ImageProcessingOptions(splitSpreads = false, cropPageMargins = false),
        ).single().let { ImageIO.read(ByteArrayInputStream(it)) }
        assertTrue(uncropped.width > processed.width, "the margin toggle off state should preserve source borders")
    }

    @Test
    fun `near-black scan borders are also cropped`() {
        val page = BufferedImage(728, 1040, BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().also { graphics ->
                graphics.color = Color(5, 5, 5)
                graphics.fillRect(0, 0, width, height)
                graphics.color = Color(170, 170, 170)
                graphics.fillRect(40, 40, width - 80, height - 80)
                graphics.dispose()
            }
        }
        val processed = ImageProcessor().process(
            png(page),
            grayscaleModel,
            ImageProcessingOptions(splitSpreads = false, cropPageMargins = true),
        ).single().let { ImageIO.read(ByteArrayInputStream(it)) }
        assertEquals(grayscaleModel.heightPx, processed.height)
        assertTrue(processed.width.toDouble() / processed.height < 0.69, "near-black outer bands should be cropped")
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
            assertTrue(firstXhtml.contains("<img width=\"${pages.first().width}\" height=\"${pages.first().height}\""), "pages use exact pixel sizes")
            assertTrue(!firstXhtml.contains("object-fit") && !firstXhtml.contains("100%"), "no percentage sizing, which pushes pages down on Kindle")
            val parser = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                .newDocumentBuilder()
            val body = parser.parse(ByteArrayInputStream(firstXhtml.toByteArray()))
                .getElementsByTagNameNS("http://www.w3.org/1999/xhtml", "body").item(0)
            val bodyElements = (0 until body.childNodes.length).map(body.childNodes::item)
                .filter { it.nodeType == org.w3c.dom.Node.ELEMENT_NODE }
            assertEquals(1, bodyElements.size, "each EPUB page body should contain only its image block")
            assertEquals("div", bodyElements.single().localName)
            assertEquals("img", (bodyElements.single() as org.w3c.dom.Element).getElementsByTagNameNS("http://www.w3.org/1999/xhtml", "img").item(0)?.localName)
            assertTrue(body.textContent.isBlank(), "EPUB page bodies should not contain reflowable text")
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
    fun `calibre uses zero margins for USB output`() {
        val args = buildCalibreArguments(
            prefix = listOf("ebook-convert"),
            epub = Path.of("input.epub"),
            azw3 = Path.of("output.azw3"),
            model = grayscaleModel,
        )
        listOf("--margin-top", "--margin-bottom", "--margin-left", "--margin-right").forEach { option ->
            val index = args.indexOf(option)
            assertTrue(index >= 0, "$option should be passed to Calibre")
            assertEquals("0", args[index + 1], "$option should disable Calibre's page margin")
        }
    }

    @Test
    fun `calibre profiles match device families`() {
        assertEquals("kindle", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "kindle-original-2007" }))
        assertEquals("kindle_pw", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "paperwhite-1-2012" }))
        assertEquals("kindle_pw3", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "paperwhite-3-2015" }))
        assertEquals("kindle_voyage", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "voyage-2014" }))
        assertEquals("kindle_oasis", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "oasis-2019" }))
        assertEquals("kindle_scribe", CalibreProfiles.profileFor(KindlePresets.all.first { it.id == "scribe-2022" }))
        assertEquals("tablet", CalibreProfiles.profileFor(colorModel))
    }

    @Test
    fun `null page counts resolve totals with monotonic progress and preserve parallel output order`() = runBlocking {
        val chaptersA = listOf(chapter(1.0), chapter(2.0))
        val chaptersB = listOf(chapter(3.0), chapter(4.0))
        val allChapters = chaptersA + chaptersB
        val pagesByChapter = allChapters.associate { chapter ->
            chapter.id to (3 downTo 0).map { index -> Page(index, "https://example.invalid/${chapter.id}/$index.jpg") }
        }
        val activeRequests = AtomicInteger()
        val maximumRequests = AtomicInteger()
        val outputLevels = Collections.synchronizedMap(mutableMapOf<String, List<Int>>())
        val fetcher = PageFetcher { page ->
            val active = activeRequests.incrementAndGet()
            maximumRequests.updateAndGet { maxOf(it, active) }
            try {
                delay(ThreadLocalRandom.current().nextLong(5L, 60L))
                val pageIndex = page.imageUrl.substringAfterLast('/').substringBefore('.').toInt()
                val level = listOf(30, 90, 150, 210)[pageIndex]
                png(solidImage(180, 260, Color(level, level, level)))
            } finally {
                activeRequests.decrementAndGet()
            }
        }
        val exporter = { series: String ->
            KindleExporter(
                pageProvider = PageProvider { chapter -> pagesByChapter.getValue(chapter.id) },
                pageFetcher = fetcher,
                imageProcessor = ImageProcessor(),
                epubWriter = EpubWriter { target, metadata, chapters, _ ->
                    outputLevels[metadata.series] = chapters.flatMap { it.pages }.map { page ->
                        val image = ImageIO.read(ByteArrayInputStream(page.bytes))
                        Color(image.getRGB(image.width / 2, image.height / 2)).red
                    }
                    Files.write(target, byteArrayOf(1, 2, 3))
                },
            )
        }
        val progressA = Collections.synchronizedList(mutableListOf<shiori.core.ExportProgress>())
        val progressB = Collections.synchronizedList(mutableListOf<shiori.core.ExportProgress>())
        val directoryA = Files.createTempDirectory("shiori-parallel-a")
        val directoryB = Files.createTempDirectory("shiori-parallel-b")
        try {
            coroutineScope {
                val first = async { exporter("Series A").export(request(chaptersA, directoryA, "Series A", colorModel)) { progressA += it } }
                val second = async { exporter("Series B").export(request(chaptersB, directoryB, "Series B", colorModel)) { progressB += it } }
                first.await()
                second.await()
            }
            assertTrue(maximumRequests.get() > 1, "page requests should overlap")
            assertTrue(maximumRequests.get() <= MAX_CONCURRENT_PAGE_REQUESTS, "shared page request gate should cap both jobs")
            val expectedLevels = listOf(30, 90, 150, 210, 30, 90, 150, 210)
            listOf("Series A" to progressA, "Series B" to progressB).forEach { (series, updates) ->
                assertEquals(expectedLevels.size, outputLevels.getValue(series).size)
                outputLevels.getValue(series).zip(expectedLevels).forEach { (actual, expected) ->
                    assertTrue(kotlin.math.abs(actual - expected) < 25, "$series page order changed: $actual vs $expected")
                }
                val processed = updates.filter { it.phase == "processing" }
                assertEquals((1..8).toList(), processed.map { it.completed })
                assertTrue(processed.dropLast(1).all { it.completed < it.total })
                assertEquals(8, processed.last().total)
                val completed = updates.map { it.completed }
                assertTrue(completed.zipWithNext().all { (before, after) -> after >= before }, "progress must be monotonic")
                val expectedChapterIds = (if (series == "Series A") chaptersA else chaptersB).map { it.id }.toSet()
                assertEquals(expectedChapterIds, updates.mapNotNull { it.chapterId }.toSet())
                // Page lists resolve per part, so the total converges to the resolved count instead of being known up front.
                assertEquals(8, updates.last().total, "null pageCount must converge to the resolved page total")
            }
        } finally {
            directoryA.toFile().deleteRecursively()
            directoryB.toFile().deleteRecursively()
        }
    }

    @Test
    fun `rate limited page fetch respects Retry After before retrying`() = runBlocking {
        val directory = Files.createTempDirectory("shiori-retry-after")
        val attempts = AtomicInteger()
        val exporter = KindleExporter(
            pageProvider = PageProvider { listOf(Page(0, "https://example.invalid/rate-limited.jpg")) },
            pageFetcher = PageFetcher { page ->
                if (attempts.incrementAndGet() == 1) throw PageFetchException("HTTP 429", retryAfterMillis = 80, rateLimited = true)
                png(solidImage(180, 260, Color.WHITE))
            },
            epubWriter = EpubWriter { target, _, _, _ -> Files.write(target, byteArrayOf(1)) },
        )
        try {
            val startedAt = System.nanoTime()
            exporter.export(request(listOf(chapter(1.0)), directory), {})
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            assertEquals(2, attempts.get())
            assertTrue(elapsedMs >= 60, "Retry-After delay should be observed; elapsed ${elapsedMs}ms")
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `cancelling export cancels all in flight page fetches`() = runBlocking {
        val directory = Files.createTempDirectory("shiori-cancel-test")
        val started = CompletableDeferred<Unit>()
        val active = AtomicInteger()
        val cancelled = AtomicInteger()
        val exporter = KindleExporter(
            pageProvider = PageProvider { chapter -> (0 until 12).map { Page(it, "https://example.invalid/${chapter.id}/$it.jpg") } },
            pageFetcher = PageFetcher {
                active.incrementAndGet()
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    active.decrementAndGet()
                    cancelled.incrementAndGet()
                }
            },
            epubWriter = EpubWriter { target, _, _, _ -> Files.write(target, byteArrayOf(1)) },
        )
        try {
            val job = launch { exporter.export(request(listOf(chapter(1.0)), directory), {}) }
            withTimeout(5_000) { started.await() }
            job.cancelAndJoin()
            assertEquals(0, active.get())
            assertTrue(cancelled.get() > 0)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `page fetch retries with backoff and surfaces a clear final error`() = runBlocking {
        val directory = Files.createTempDirectory("shiori-retry-test")
        val attempts = AtomicInteger()
        try {
            val exporter = KindleExporter(
                pageProvider = PageProvider { listOf(Page(0, "https://example.invalid/fail.jpg")) },
                pageFetcher = PageFetcher { attempts.incrementAndGet(); throw IllegalStateException("connection reset") },
                epubWriter = EpubWriter { target, _, _, _ -> Files.write(target, byteArrayOf(1)) },
            )
            val error = assertFailsWith<IllegalStateException> { exporter.export(request(listOf(chapter(1.0)), directory), {}) }
            assertEquals(4, attempts.get(), "one initial request plus three retries")
            assertTrue(error.message.orEmpty().contains("Chapter 1, page 1 failed after 4 attempts"))
            assertTrue(error.message.orEmpty().contains("connection reset"))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `failed or cancelled multipart export removes only its own finalized files before retry`() = runBlocking {
        for (cancel in listOf(false, true)) for (preexisting in listOf(false, true)) {
            val directory = Files.createTempDirectory("shiori-partial-retry")
            val selected = listOf(chapter(1.0), chapter(2.0))
            val exportRequest = request(selected, directory).copy(chaptersPerFile = 1)
            val firstName = FileNameFormatter.baseName(exportRequest.bookTitle, 1, listOf(selected.first()), selected) + ".epub"
            val existing = directory.resolve(firstName)
            val unrelated = directory.resolve("unrelated.txt")
            Files.writeString(unrelated, "leave me alone")
            if (preexisting) Files.writeString(existing, "earlier successful export")
            var fail = true
            val exporter = KindleExporter(
                pageProvider = PageProvider { listOf(Page(0, "https://example.invalid/page")) },
                pageFetcher = PageFetcher { png(solidImage(100, 160, Color.GRAY)) },
                epubWriter = EpubWriter { target, metadata, _, _ ->
                    if (fail && metadata.partIndex == 2) {
                        if (cancel) throw kotlinx.coroutines.CancellationException("synthetic failure")
                        else error("synthetic failure")
                    }
                    Files.write(target, byteArrayOf(1, 2, 3))
                },
            )
            try {
                assertEquals("synthetic failure", assertFailsWith<Exception> { exporter.export(exportRequest, {}) }.message)
                assertEquals(if (preexisting) setOf(existing, unrelated) else setOf(unrelated), Files.list(directory).use { it.toList().toSet() })
                if (preexisting) assertEquals("earlier successful export", Files.readString(existing))
                fail = false
                val result = exporter.export(exportRequest, {})
                assertEquals(2, result.files.size)
                assertEquals(if (preexisting) firstName.removeSuffix(".epub") + " (2).epub" else firstName, result.files.first().fileName.toString())
                assertFalse(result.files.last().fileName.toString().contains("(2)"))
                assertEquals("leave me alone", Files.readString(unrelated))
            } finally { directory.toFile().deleteRecursively() }
        }
    }

    private fun request(
        chapters: List<Chapter>,
        directory: Path,
        title: String = "Series",
        model: shiori.core.KindleModel = grayscaleModel,
    ) = ExportRequest(
        manga = Manga("manga-${title.lowercase().replace(' ', '-')}", "source", title, author = "Author", url = "https://example.invalid/series"),
        chapters = chapters,
        route = ExportRoute.SEND_TO_KINDLE,
        chaptersPerFile = 10,
        outputDirectory = directory,
        kindleModel = model,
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
