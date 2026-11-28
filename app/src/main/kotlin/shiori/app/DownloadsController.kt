package shiori.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import shiori.app.library.DownloadJob
import shiori.app.library.DownloadLibrary
import shiori.app.library.DownloadManager
import shiori.app.library.LibraryBackedEngine
import shiori.app.library.LibraryState
import shiori.app.library.SavedChapter
import shiori.app.ui.AppSection
import shiori.app.ui.ReaderRequest
import shiori.app.ui.RightPaneMode
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.WorkbenchUiState
import shiori.app.ui.reader.ReaderChapter
import shiori.app.ui.reader.ReaderSource
import shiori.core.Chapter
import shiori.core.ExportProgress
import shiori.core.ExportRequest
import shiori.core.ExportResult
import shiori.core.Exporter
import shiori.core.MangaSourceEngine
import shiori.core.Page
import java.awt.Desktop
import java.io.IOException
import java.nio.file.Files
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Downloads, the saved-manga shelf and the reader, shared by the real and the demo state holder.
 * It owns the [DownloadManager], mirrors the library and the download jobs into [state], and
 * handles the download, shelf and reader events.
 */
internal class DownloadsController(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<WorkbenchUiState>,
    /** The plain source engine, not a [LibraryBackedEngine]. */
    private val engine: MangaSourceEngine,
    val library: DownloadLibrary,
    /** Runs before a saved manga replaces the open one: stop a manga that is still opening, reset per-manga state. */
    private val onOpenManga: () -> Unit,
    private val openFolders: Boolean = true,
    /** Demo mode: every reader page is this image. */
    private val demoPage: (() -> ByteArray)? = null,
) {
    /** Reads saved chapters from disk and everything else from the source. Use it for anything that reads pages. */
    val libraryEngine: MangaSourceEngine = LibraryBackedEngine(engine, library)
    val downloads = DownloadManager(engine, library, scope)

    @Volatile
    var readerSource: ReaderSource? = null
        private set
    private var readerJob: Job? = null

    // One library-aware export per manga at a time, so one export cannot delete chapters another is reading.
    private val exportLocks = ConcurrentHashMap<String, Mutex>()
    // The "keep chapters" choice made when Export was pressed, by request instance.
    private val keepChoices: MutableMap<ExportRequest, Boolean> = Collections.synchronizedMap(IdentityHashMap<ExportRequest, Boolean>())
    private val chapterRemovals: MutableSet<Job> = ConcurrentHashMap.newKeySet<Job>()

    val hasActiveDownloads: Boolean get() = downloads.jobs.value.any(DownloadJob::isActive)

    init {
        scope.launch {
            downloads.jobs.collect { jobs -> state.update { it.copy(downloadJobs = jobs) } }
        }
        scope.launch {
            // Runs again when another manga is opened, so savedChapterIds follows the open manga.
            combine(library.state, state.map { it.selectedManga?.id }.distinctUntilChanged()) { libraryState, _ -> libraryState }
                .collect { libraryState -> state.update { it.withLibrary(libraryState) } }
        }
    }

    /** Returns false when the event is not one of the download, shelf or reader events. */
    fun handle(event: WorkbenchEvent): Boolean {
        when (event) {
            is WorkbenchEvent.SetSection -> {
                val enteringDownloads = event.section == AppSection.DOWNLOADS && state.value.section != AppSection.DOWNLOADS
                state.update { current ->
                    val leavingSavedManga = event.section == AppSection.BROWSE && current.openedSavedMangaId != null
                    (if (leavingSavedManga) current.withSavedMangaClosed() else current).copy(section = event.section)
                }
                // Folders may have been changed in Finder while the shelf was hidden.
                if (enteringDownloads) scope.launch(Dispatchers.IO) {
                    try {
                        library.rescan()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        System.err.println("Could not rescan the library: ${error.message}")
                    }
                }
            }
            is WorkbenchEvent.SetRightPaneMode -> state.update { it.copy(rightPaneMode = event.mode) }
            WorkbenchEvent.DownloadSelectedChapters -> downloadSelected()
            is WorkbenchEvent.CancelDownload -> downloads.cancel(event.jobId)
            is WorkbenchEvent.DismissDownload -> downloads.dismiss(event.jobId)
            is WorkbenchEvent.OpenReader -> openReader(event.mangaId, event.chapterId)
            WorkbenchEvent.CloseReader -> closeReader()
            is WorkbenchEvent.SelectShelfManga -> state.update { it.copy(shelfSelectedMangaId = event.mangaId) }
            is WorkbenchEvent.OpenSavedManga -> openSavedManga(event.mangaId)
            WorkbenchEvent.CloseSavedManga -> state.update { if (it.openedSavedMangaId == null) it else it.withSavedMangaClosed() }
            is WorkbenchEvent.RemoveSavedManga -> removeSavedManga(event.mangaId)
            is WorkbenchEvent.DownloadMissingChapters -> downloadMissing(event.mangaId)
            is WorkbenchEvent.DownloadChapters -> if (event.chapterIds.isNotEmpty()) downloadMissing(event.mangaId, event.chapterIds.toSet())
            is WorkbenchEvent.ShowMangaFolder -> showFolder(event.mangaId)
            else -> return false
        }
        return true
    }

    /**
     * Adds the library rules to an exporter. With "keep chapters" on, chapters that are not saved
     * yet are downloaded first and the export then reads them from disk. With it off, chapters
     * that were saved before the export are removed from the library once the export succeeds.
     * Exports of the same manga run one at a time.
     */
    fun libraryAware(exporter: Exporter): Exporter = object : Exporter {
        override suspend fun export(request: ExportRequest, progress: (ExportProgress) -> Unit): ExportResult {
            library.awaitLoaded()
            val keep = keepChoices[request] ?: state.value.keepChaptersAfterExport
            val mangaId = request.manga.id
            val lock = exportLocks.computeIfAbsent(mangaId) { Mutex() }
            lock.lock()
            var removalHoldsLock = false
            try {
                val savedBefore = request.chapters.filter { library.isSaved(request.manga, it) }.map(Chapter::id)
                if (keep && savedBefore.size < request.chapters.size) {
                    // ensureSaved stops the download it started when this export is cancelled.
                    downloads.ensureSaved(request.manga, request.chapters) { job ->
                        val current = (job.chaptersDone + 1).coerceAtMost(job.chapterTotal)
                        progress(ExportProgress(completed = 0, total = 0, message = "Downloading chapter $current of ${job.chapterTotal}", phase = "downloading"))
                    }
                }
                val result = exporter.export(request, progress)
                if (!keep && savedBefore.isNotEmpty()) {
                    // The export is final here. The removal runs outside it, so cancelling the export
                    // cannot turn a finished export into a cancelled one; it keeps the manga's lock.
                    val removal = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
                        try {
                            library.removeChapters(request.manga, savedBefore)
                        } catch (error: Exception) {
                            System.err.println("Could not remove the exported chapters: ${error.message}")
                        }
                    }
                    chapterRemovals += removal
                    // Runs even when the scope is already cancelled and the removal never starts.
                    removal.invokeOnCompletion {
                        chapterRemovals -= removal
                        lock.unlock()
                    }
                    removalHoldsLock = true
                    removal.start()
                }
                return result
            } finally {
                if (!removalHoldsLock) lock.unlock()
            }
        }
    }

    /** Records the "keep chapters" setting for [request] as it is now; call it when the user presses Export. */
    fun rememberKeepChoice(request: ExportRequest, keep: Boolean = state.value.keepChaptersAfterExport) {
        keepChoices[request] = keep
    }

    /** Call when the export job of [request] is dismissed and can no longer be retried. */
    fun forgetKeepChoice(request: ExportRequest) {
        keepChoices.remove(request)
    }

    /** Shows Browse, closing a saved manga opened from the shelf. Call it before a search starts. */
    fun showBrowse() {
        if (state.value.section != AppSection.BROWSE) handle(WorkbenchEvent.SetSection(AppSection.BROWSE))
    }

    fun cancelAll() {
        downloads.jobs.value.filter(DownloadJob::isActive).forEach { downloads.cancel(it.id) }
    }

    suspend fun cancelAllAndJoin() {
        downloads.cancelAllAndJoin()
        // Let chapter removals that already started finish, so quitting does not cut one short.
        chapterRemovals.toList().joinAll()
    }

    fun close() {
        readerJob?.cancel()
        cancelAll()
    }

    private fun downloadSelected() {
        val snapshot = state.value
        val manga = snapshot.selectedManga ?: return
        val chapters = snapshot.chapters.filter { it.id in snapshot.selectedChapterIds }.sortedWith(readingOrder)
        if (chapters.isEmpty()) return
        scope.launch {
            library.awaitLoaded()
            downloads.enqueue(manga, chapters)
        }
    }

    /** Queues the chapters of a manga that are not saved yet: all of them, or only those in [onlyIds]. */
    private fun downloadMissing(mangaId: String, onlyIds: Set<String>? = null) {
        scope.launch {
            try {
                library.awaitLoaded()
                val manga = library.savedManga(mangaId)?.manga
                    ?: state.value.selectedManga?.takeIf { it.id == mangaId }
                    ?: engine.details(mangaId)
                val chapters = engine.chapters(mangaId).filter { onlyIds == null || it.id in onlyIds }
                downloads.enqueue(manga, chapters.sortedWith(readingOrder))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                System.err.println("Could not download the missing chapters: ${error.message}")
            }
        }
    }

    private fun openSavedManga(mangaId: String) {
        val saved = library.savedManga(mangaId) ?: return
        onOpenManga()
        val chapters = saved.chapters.map(SavedChapter::asChapter)
        state.update {
            it.copy(
                section = AppSection.DOWNLOADS,
                selectedManga = saved.manga,
                chapters = chapters,
                chapterRevision = it.chapterRevision + 1,
                selectedChapterIds = chapters.mapTo(LinkedHashSet(), Chapter::id),
                savedChapterIds = chapters.mapTo(LinkedHashSet(), Chapter::id),
                openedSavedMangaId = mangaId,
                shelfSelectedMangaId = mangaId,
                rightPaneMode = RightPaneMode.EXPORT,
                loadingMangaId = null,
                isLoading = false,
                isLoadingSource = false,
                synopsisExpanded = false,
            )
        }
    }

    private fun removeSavedManga(mangaId: String) {
        scope.launch(Dispatchers.IO) {
            // Wait until the download has fully stopped, so a chapter it is committing cannot bring the manga back.
            downloads.cancelAndJoinManga(mangaId)
            library.removeManga(mangaId)
        }
    }

    private fun showFolder(mangaId: String?) {
        if (!openFolders) return
        val id = mangaId ?: state.value.selectedManga?.id
        scope.launch(Dispatchers.IO) {
            val directory = id?.let(library::folderFor) ?: library.root
            runCatching {
                Files.createDirectories(directory)
                if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(directory.toFile())
                else ProcessBuilder("xdg-open", directory.toString()).start()
            }.onFailure { error -> System.err.println("Could not open the manga folder: ${error.message}") }
        }
    }

    private fun openReader(mangaId: String, chapterId: String?) {
        readerJob?.cancel()
        readerJob = scope.launch {
            try {
                library.awaitLoaded()
                val snapshot = state.value
                val open = snapshot.selectedManga?.takeIf { it.id == mangaId }
                // A manga opened from the shelf lists only its saved chapters, so ask the source for the full list.
                val known = snapshot.chapters.takeIf { open != null && snapshot.openedSavedMangaId == null && it.isNotEmpty() }
                val chapters = (known ?: libraryEngine.chapters(mangaId)).sortedWith(readingOrder)
                val start = chapters.firstOrNull { it.id == chapterId } ?: chapters.firstOrNull() ?: return@launch
                val title = open?.title ?: library.savedManga(mangaId)?.manga?.title ?: libraryEngine.details(mangaId).title
                readerSource = LibraryReaderSource(title, mangaId, chapters)
                state.update { it.copy(reader = ReaderRequest(mangaId, start.id)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                System.err.println("Could not open the reader: ${error.message}")
            }
        }
    }

    private fun closeReader() {
        readerJob?.cancel()
        state.update { it.copy(reader = null) }
        readerSource = null
    }

    private inner class LibraryReaderSource(
        override val mangaTitle: String,
        mangaId: String,
        chapters: List<Chapter>,
    ) : ReaderSource {
        override val chapters: List<ReaderChapter> =
            chapters.map { ReaderChapter(it.id, it.number, it.name, saved = library.isSaved(mangaId, it.id)) }
        private val pages = ConcurrentHashMap<String, List<Page>>()

        private suspend fun pagesOf(chapterId: String): List<Page> =
            pages[chapterId] ?: libraryEngine.pages(chapterId).sortedBy(Page::index).also { if (it.isNotEmpty()) pages[chapterId] = it }

        override suspend fun pageCount(chapterId: String): Int = pagesOf(chapterId).size

        override suspend fun loadPage(chapterId: String, index: Int): ByteArray {
            demoPage?.let { return it() }
            val page = pagesOf(chapterId).getOrNull(index) ?: throw IOException("Page ${index + 1} does not exist.")
            return try {
                libraryEngine.fetchPageImage(page)
            } catch (error: IOException) {
                // The chapter may have been saved or removed since its pages were listed.
                pages.remove(chapterId)
                throw error
            }
        }
    }

    private fun WorkbenchUiState.withLibrary(libraryState: LibraryState): WorkbenchUiState {
        val open = selectedManga?.id?.let { id -> libraryState.manga.firstOrNull { it.manga.id == id } }
        val base = copy(
            library = libraryState,
            downloadedMangaCount = libraryState.manga.size,
            savedChapterIds = open?.chapters?.mapTo(LinkedHashSet()) { it.chapter.id } ?: emptySet(),
            shelfSelectedMangaId = shelfSelectedMangaId?.takeIf { id -> !libraryState.loaded || libraryState.manga.any { it.manga.id == id } },
        )
        val openedId = openedSavedMangaId ?: return base
        // Browse replaced the saved manga (a search, another source): it is no longer the opened one.
        if (selectedManga?.id != openedId) return base.copy(openedSavedMangaId = null)
        if (!libraryState.loaded) return base
        // Its chapters were removed: the list follows the disk, and an emptied manga closes.
        if (open == null) return base.withSavedMangaClosed()
        val savedIds = open.chapters.mapTo(LinkedHashSet()) { it.chapter.id }
        if (chapters.mapTo(HashSet(), Chapter::id) == savedIds) return base
        val current = chapters.associateBy(Chapter::id)
        return base.copy(
            chapters = open.chapters.map { current[it.chapter.id] ?: it.asChapter() },
            selectedChapterIds = selectedChapterIds.filterTo(LinkedHashSet()) { it in savedIds },
        )
    }

    private fun WorkbenchUiState.withSavedMangaClosed(): WorkbenchUiState = copy(
        openedSavedMangaId = null,
        selectedManga = null,
        chapters = emptyList(),
        selectedChapterIds = emptySet(),
        savedChapterIds = emptySet(),
    )

    private companion object {
        val readingOrder: Comparator<Chapter> = compareBy<Chapter> { it.number }.thenBy { it.uploadDate }
    }
}

private fun SavedChapter.asChapter(): Chapter = chapter.copy(pageCount = pageCount)
