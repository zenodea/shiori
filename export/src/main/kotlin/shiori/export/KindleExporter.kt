package shiori.export

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import shiori.core.Chapter
import shiori.core.ExportPlan
import shiori.core.ExportProgress
import shiori.core.ExportRequest
import shiori.core.ExportResult
import shiori.core.ExportedFile
import shiori.core.Exporter
import shiori.core.ExportRoute
import shiori.core.ExportWarning
import shiori.core.Page
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import java.io.ByteArrayInputStream

fun interface PageFetcher {
    suspend fun fetch(page: Page): ByteArray
}

class PageFetchException(
    message: String,
    cause: Throwable? = null,
    val retryAfterMillis: Long? = null,
    val rateLimited: Boolean = false,
) : Exception(message, cause)

const val MAX_CONCURRENT_PAGE_REQUESTS = 6
private const val DEFAULT_PAGES_PER_CHAPTER = 20

private object PageRequestGate {
    val semaphore = Semaphore(MAX_CONCURRENT_PAGE_REQUESTS)
}

/** Resolves a chapter to the ordered page descriptors that the engine exposes. */
fun interface PageProvider {
    suspend fun pages(chapter: Chapter): List<Page>
}

/** Exports fixed-layout EPUBs for Send to Kindle or Calibre-generated AZW3 for USB. */
class KindleExporter(
    private val pageProvider: PageProvider,
    private val pageFetcher: PageFetcher,
    private val imageProcessor: ImageProcessor = ImageProcessor(),
    private val epubWriter: EpubWriter = EpubBuilder(),
    private val calibre: CalibreConverter = CalibreConverter(),
    private val sendToKindleMaxBytes: Long = SEND_TO_KINDLE_MAX_BYTES,
) : Exporter {
    init {
        require(sendToKindleMaxBytes > 0) { "sendToKindleMaxBytes must be positive" }
    }

    private data class RawPage(val page: Page, val bytes: ByteArray, val processedPages: List<EpubImagePage>)
    private data class RawChapter(val chapter: Chapter, val pages: List<RawPage>)

    override suspend fun export(request: ExportRequest, progress: (ExportProgress) -> Unit): ExportResult {
        require(request.chapters.isNotEmpty()) { "Select at least one chapter to export" }
        require(request.chaptersPerFile > 0) { "chaptersPerFile must be greater than zero" }
        if (request.route == ExportRoute.USB) {
            val status = calibre.isAvailable()
            if (status !is CalibreStatus.Available) {
                throw IllegalStateException((status as CalibreStatus.NotInstalled).helpText)
            }
        }

        Files.createDirectories(request.outputDirectory)
        val selected = request.chapters
        val initialGroups = ExportPlan.planParts(selected, request.chaptersPerFile).map { it.chapters }
        val initialPartCount = initialGroups.size
        // Page lists are resolved per part, just before that part downloads, with the next part's lists
        // prefetched in the background. Resolving every chapter up front made large selections sit idle
        // for minutes on slow sources before the first page was fetched.
        val resolverJob = SupervisorJob(currentCoroutineContext()[Job])
        val resolverScope = CoroutineScope(currentCoroutineContext() + resolverJob)
        val pageLists = mutableMapOf<String, Deferred<List<Page>>>()
        val resolvedCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
        fun pagesFor(chapter: Chapter): Deferred<List<Page>> = synchronized(pageLists) {
            pageLists.getOrPut(chapter.id) {
                resolverScope.async {
                    val pages = PageRequestGate.semaphore.withPermit { pageProvider.pages(chapter) }.sortedBy(Page::index)
                    if (pages.isEmpty()) throw IllegalStateException("Chapter ${chapter.name} has no pages")
                    resolvedCounts[chapter.id] = pages.size
                    pages
                }
            }
        }
        /** Resolved page counts plus an estimate for chapters not resolved yet. */
        fun estimatedTotal(): Int {
            val known = resolvedCounts.values
            val average = if (known.isEmpty()) DEFAULT_PAGES_PER_CHAPTER else known.sum() / known.size
            return selected.sumOf { chapter -> resolvedCounts[chapter.id] ?: chapter.pageCount ?: average }
        }
        initialGroups.firstOrNull()?.forEach(::pagesFor)
        val warnings = mutableListOf<ExportWarning>()
        val writtenFiles = mutableListOf<ExportedFile>()
        // Only paths successfully moved into place by this attempt belong to this export.
        val finalPaths = mutableListOf<Path>()
        var completedPages = 0
        val progressLock = Any()
        val rawByChapterId = mutableMapOf<String, RawChapter>()
        val groups = initialGroups.toMutableList()
        var rawCover: ByteArray? = null

        try {
            val coverUrl = request.manga.coverUrl?.takeIf { it.isNotBlank() }
            if (coverUrl != null) {
                progress(ExportProgress(0, estimatedTotal(), "Fetching manga cover", phase = "fetching", partIndex = 1, partCount = initialPartCount))
                try {
                    rawCover = fetchPageWithRetry(Page(index = -1, imageUrl = coverUrl), "Manga cover")
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    warnings += ExportWarning("Manga cover could not be fetched; the first chapter page is used as the EPUB cover.")
                }
            }

            var groupIndex = 0
            while (groupIndex < groups.size) {
                currentCoroutineContext().ensureActive()
                val chapterGroup = groups[groupIndex]
                val partIndex = groupIndex + 1
                val chaptersToFetch = chapterGroup.filterNot { rawByChapterId.containsKey(it.id) }
                chaptersToFetch.forEach(::pagesFor)
                groups.getOrNull(groupIndex + 1)?.forEach(::pagesFor)
                val fetchedChapters = coroutineScope {
                    chaptersToFetch.map { chapter ->
                        async {
                            val pages = pagesFor(chapter).await()
                            val fetched = coroutineScope {
                                pages.mapIndexed { pageIndex, page ->
                                    async(Dispatchers.Default) {
                                        currentCoroutineContext().ensureActive()
                                        val bytes = fetchPageWithRetry(page, "${chapter.name}, page ${pageIndex + 1}")
                                        val processed = withContext(Dispatchers.Default) {
                                            processPage(bytes, request, request.jpegQuality.coerceIn(0.60f, 1.0f))
                                        }
                                        synchronized(progressLock) {
                                            completedPages++
                                            progress(ExportProgress(
                                                completed = completedPages,
                                                total = maxOf(estimatedTotal(), completedPages),
                                                message = "Processed ${chapter.name}, page ${pageIndex + 1}/${pages.size}",
                                                phase = "processing",
                                                partIndex = partIndex,
                                                partCount = groups.size,
                                                chapterName = chapter.name,
                                                page = pageIndex + 1,
                                                pageCount = pages.size,
                                                chapterId = chapter.id,
                                            ))
                                        }
                                        RawPage(page, bytes, processed)
                                    }
                                }.awaitAll()
                            }
                            chapter.id to RawChapter(chapter, fetched)
                        }
                    }.awaitAll()
                }
                rawByChapterId.putAll(fetchedChapters.toMap())
                val quality = request.jpegQuality.coerceIn(0.60f, 1.0f)
                var attemptQuality = quality
                var tempEpub: Path? = null
                var target: Path? = null
                var outputTemp: Path? = null
                try {
                    val rawChapters = chapterGroup.map { rawByChapterId.getValue(it.id) }
                    val prepared = rawChapters.map { rawChapter ->
                        EpubChapter(rawChapter.chapter, rawChapter.pages.flatMap(RawPage::processedPages))
                    }
                    val safeBaseName = FileNameFormatter.baseName(request.bookTitle, request.appearance.partNumber(partIndex), chapterGroup, selected)
                    val extension = if (request.route == ExportRoute.USB) "azw3" else "epub"
                    target = FileNameFormatter.uniquePath(request.outputDirectory, "$safeBaseName.$extension")
                    tempEpub = Files.createTempFile(request.outputDirectory, ".shiori-", ".epub")
                    var metadata = EpubMetadata(
                        title = "${request.bookTitle} — Part ${request.appearance.partNumber(partIndex).toString().padStart(2, '0')}",
                        series = request.bookTitle,
                        creator = request.manga.author?.takeIf { it.isNotBlank() } ?: "Shiori",
                        partIndex = request.appearance.partNumber(partIndex),
                        coverImage = preparePartCover(rawCover, prepared, request, partIndex, chapterGroup, attemptQuality),
                    )
                    progress(ExportProgress(
                        completed = completedPages,
                        total = maxOf(estimatedTotal(), completedPages),
                        message = "Building $safeBaseName.epub (estimated ${SizeCapPolicy.estimate(prepared, metadata.coverImage)} bytes)",
                        phase = "building",
                        partIndex = partIndex,
                        partCount = groups.size,
                    ))
                    epubWriter.build(tempEpub, metadata, prepared, request.rightToLeft)
                    currentCoroutineContext().ensureActive()
                    var actualSize = Files.size(tempEpub)

                    if (request.route == ExportRoute.SEND_TO_KINDLE && actualSize > sendToKindleMaxBytes && chapterGroup.size > 1) {
                        Files.deleteIfExists(tempEpub)
                        warnings += ExportWarning(
                            "Part $partIndex exceeded the Send to Kindle size cap and was re-split at chapter boundaries into ${chapterGroup.size} files.",
                        )
                        groups.removeAt(groupIndex)
                        groups.addAll(groupIndex, chapterGroup.map { listOf(it) })
                        // The increased part count is propagated immediately; reprocess the new first single-chapter group next.
                        progress(ExportProgress(
                            completed = completedPages,
                            total = maxOf(estimatedTotal(), completedPages),
                            message = "Re-splitting oversized part at chapter boundaries",
                            phase = "building",
                            partIndex = partIndex,
                            partCount = groups.size,
                        ))
                        continue
                    }

                    if (request.route == ExportRoute.SEND_TO_KINDLE && actualSize > sendToKindleMaxBytes) {
                        val chapter = chapterGroup.single()
                        val qualitySteps = listOf(0.80f, 0.75f, 0.70f, 0.65f, 0.60f).filter { it < attemptQuality }
                        for (nextQuality in qualitySteps) {
                            Files.deleteIfExists(tempEpub)
                            attemptQuality = nextQuality
                            val reduced = prepareChapters(listOf(rawByChapterId.getValue(chapter.id)), request, nextQuality) { c, page, count ->
                                progress(ExportProgress(
                                    completed = completedPages,
                                    total = maxOf(estimatedTotal(), completedPages),
                                    message = "Re-encoding ${c.name} at ${qualityPercent(nextQuality)}% JPEG quality",
                                    phase = "processing",
                                    partIndex = partIndex,
                                    partCount = groups.size,
                                    chapterName = c.name,
                                    page = page,
                                    pageCount = count,
                                    chapterId = c.id,
                                ))
                            }
                            metadata = metadata.copy(coverImage = preparePartCover(rawCover, reduced, request, partIndex, chapterGroup, nextQuality))
                            epubWriter.build(tempEpub, metadata, reduced, request.rightToLeft)
                            currentCoroutineContext().ensureActive()
                            actualSize = Files.size(tempEpub)
                            if (actualSize <= sendToKindleMaxBytes) break
                        }
                        warnings += ExportWarning(
                            if (actualSize <= sendToKindleMaxBytes) {
                                "Chapter ${chapter.name} exceeded the Send to Kindle size cap; images were re-encoded at ${qualityPercent(attemptQuality)}% JPEG quality."
                            } else {
                                "Chapter ${chapter.name} still exceeds the Send to Kindle size cap (${actualSize} bytes) after re-encoding at 60% JPEG quality."
                            },
                            chapterName = chapter.name,
                        )
                    }

                    if (request.route == ExportRoute.SEND_TO_KINDLE) {
                        finalPaths.add(Files.move(tempEpub, target))
                        tempEpub = null
                    } else {
                        outputTemp = Files.createTempFile(request.outputDirectory, ".shiori-", ".azw3")
                        Files.deleteIfExists(outputTemp)
                        progress(ExportProgress(
                            completed = completedPages,
                            total = maxOf(estimatedTotal(), completedPages),
                            message = "Converting $safeBaseName to AZW3 with Calibre",
                            phase = "converting",
                            partIndex = partIndex,
                            partCount = groups.size,
                        ))
                        calibre.convert(tempEpub, outputTemp, request.kindleModel) { line ->
                            progress(ExportProgress(
                                completed = completedPages,
                                total = maxOf(estimatedTotal(), completedPages),
                                message = line,
                                phase = "converting",
                                partIndex = partIndex,
                                partCount = groups.size,
                            ))
                        }
                        currentCoroutineContext().ensureActive()
                        finalPaths.add(Files.move(outputTemp, target))
                        outputTemp = null
                        Files.deleteIfExists(tempEpub)
                        tempEpub = null
                    }
                    writtenFiles += ExportedFile(target, Files.size(target))
                    progress(ExportProgress(
                        completed = completedPages,
                        total = maxOf(estimatedTotal(), completedPages),
                        message = "Wrote ${target.fileName}",
                        phase = "complete",
                        partIndex = partIndex,
                        partCount = groups.size,
                    ))
                    chapterGroup.forEach { rawByChapterId.remove(it.id) }
                    groupIndex++
                } catch (error: Throwable) {
                    listOfNotNull(tempEpub, outputTemp).forEach { path ->
                        runCatching { Files.deleteIfExists(path) }.exceptionOrNull()?.let(error::addSuppressed)
                    }
                    throw error
                }
            }
            return ExportResult(finalPaths, warnings, writtenFiles)
        } catch (error: Throwable) {
            // A failed/cancelled job exposes no usable result. Roll back its finalized parts so a
            // retry does not leave duplicate (2) files; never remove pre-existing sibling exports.
            finalPaths.forEach { path ->
                runCatching { Files.deleteIfExists(path) }.exceptionOrNull()?.let(error::addSuppressed)
            }
            throw error
        } finally {
            resolverJob.cancel()
        }
    }

    private suspend fun fetchPageWithRetry(page: Page, description: String): ByteArray {
        var lastError: Exception? = null
        for (attempt in 0..MAX_PAGE_FETCH_RETRIES) {
            currentCoroutineContext().ensureActive()
            try {
                return PageRequestGate.semaphore.withPermit { pageFetcher.fetch(page) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                lastError = error
                if (attempt == MAX_PAGE_FETCH_RETRIES) break
                val fetchError = error as? PageFetchException
                val baseDelayMillis = if (fetchError?.rateLimited == true) RATE_LIMIT_BACKOFF_MS else FETCH_BACKOFF_MS
                val delayMillis = fetchError?.retryAfterMillis ?: (baseDelayMillis * (1L shl attempt))
                delay(delayMillis.coerceAtLeast(0L))
            }
        }
        val reason = lastError?.message?.takeIf(String::isNotBlank) ?: "unknown network error"
        throw IllegalStateException("$description failed after ${MAX_PAGE_FETCH_RETRIES + 1} attempts: $reason", lastError)
    }

    private fun processPage(bytes: ByteArray, request: ExportRequest, quality: Float): List<EpubImagePage> =
        imageProcessor.process(
            bytes,
            request.kindleModel,
            ImageProcessingOptions(
                splitSpreads = request.splitSpreads,
                rightToLeft = request.rightToLeft,
                jpegQuality = quality,
                cropPageMargins = request.cropPageMargins,
            ),
        ).map { processed ->
            val jpeg = imageProcessor.fillScreen(processed, request.kindleModel, quality)
            val decoded = ImageIO.read(ByteArrayInputStream(jpeg))
                ?: throw IllegalStateException("Could not decode processed JPEG")
            EpubImagePage(jpeg, decoded.width, decoded.height)
        }

    private fun prepareChapters(
        chapters: List<RawChapter>,
        request: ExportRequest,
        quality: Float,
        onPage: (Chapter, Int, Int) -> Unit,
    ): List<EpubChapter> = chapters.map { rawChapter ->
        val pages = rawChapter.pages.flatMapIndexed { index, rawPage ->
            onPage(rawChapter.chapter, index + 1, rawChapter.pages.size)
            processPage(rawPage.bytes, request, quality)
        }
        EpubChapter(rawChapter.chapter, pages)
    }

    private fun preparePartCover(
        rawCover: ByteArray?,
        chapters: List<EpubChapter>,
        request: ExportRequest,
        partIndex: Int,
        chapterGroup: List<Chapter>,
        quality: Float,
    ): EpubImagePage {
        val renderer = CoverRenderer(imageProcessor)
        val cover = rawCover?.let {
            renderer.prepare(it, request.kindleModel, request.cropPageMargins,
                rightToLeft = request.rightToLeft, quality = quality)
        } ?: chapters.first().pages.first()
        return renderer.label(cover, request.appearance.labelFor(partIndex, chapterGroup), quality, request.appearance.coverLabelPosition)
    }

    private fun qualityPercent(quality: Float) = (quality * 100).toInt()
}

/** Stable naming helper shared with the preview/export UI. */
object FileNameFormatter {
    fun baseName(series: String, partIndex: Int, chapters: List<Chapter>, selection: List<Chapter>): String {
        require(chapters.isNotEmpty()) { "Cannot format a filename for an empty chapter group" }
        val numberWidth = maxOf(3, selection.map { integerDigits(chapterLabel(it.number)) }.maxOrNull() ?: 1)
        val first = paddedChapter(chapters.first().number, numberWidth)
        val last = paddedChapter(chapters.last().number, numberWidth)
        val seriesName = truncateUtf8(sanitize(series).ifBlank { "Manga" }, 120)
        return "$seriesName — Part ${partIndex.toString().padStart(2, '0')} — Chapters $first–$last"
    }

    fun sanitize(value: String): String = shiori.core.sanitizeExportText(value)
        .replace(Regex("[\\u0000-\\u001F<>:\"/\\\\|?*]"), "-")
        .trim()
        .trimStart('.', ' ')
        .trimEnd('.', ' ')

    fun uniquePath(directory: Path, fileName: String): Path {
        val candidate = directory.resolve(fileName)
        if (!Files.exists(candidate)) return candidate
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot < 0) fileName else fileName.substring(0, dot)
        val ext = if (dot < 0) "" else fileName.substring(dot)
        var suffix = 2
        while (true) {
            val path = directory.resolve("$stem ($suffix)$ext")
            if (!Files.exists(path)) return path
            suffix++
        }
    }

    private fun truncateUtf8(value: String, maxBytes: Int): String = buildString {
        var bytes = 0
        for (point in value.codePoints().toArray()) {
            val character = String(Character.toChars(point))
            val length = character.toByteArray(Charsets.UTF_8).size
            if (bytes + length > maxBytes) break
            append(character)
            bytes += length
        }
    }

    private fun paddedChapter(value: Double, width: Int): String {
        val label = chapterLabel(value)
        val match = Regex("^(-?)(\\d+)(.*)$").matchEntire(label) ?: return label
        return match.groupValues[1] + match.groupValues[2].padStart(width, '0') + match.groupValues[3]
    }

    private fun chapterLabel(value: Double): String =
        if (value.isFinite()) BigDecimal.valueOf(value).stripTrailingZeros().toPlainString() else value.toString()

    private fun integerDigits(label: String): Int = label.removePrefix("-").substringBefore('.').length
}

object SizeCapPolicy {
    /**
     * Estimates EPUB bytes from already-compressed JPEG sizes plus package, XHTML and ZIP overhead.
     * The result is a planning aid only; the exporter always verifies Files.size after writing.
     */
    fun estimate(chapters: List<EpubChapter>, coverImage: EpubImagePage? = null): Long {
        val pages = chapters.sumOf { it.pages.size }
        val imageBytes = chapters.flatMap { it.pages }.sumOf { it.bytes.size.toLong() }
        return imageBytes + (coverImage?.bytes?.size?.toLong() ?: 0L) + 96L * 1024 + pages * 512L
    }
}

// Send to Kindle's commonly recalled ~200 MB limit is not verified; target 190 MiB for headroom.
const val SEND_TO_KINDLE_MAX_BYTES: Long = 190L * 1024L * 1024L
private const val MAX_PAGE_FETCH_RETRIES = 3
private const val FETCH_BACKOFF_MS = 250L
private const val RATE_LIMIT_BACKOFF_MS = 1_000L
