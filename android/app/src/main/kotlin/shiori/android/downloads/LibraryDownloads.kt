package shiori.android.downloads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import shiori.android.catalog.isSame
import shiori.app.library.DownloadJob
import shiori.app.library.DownloadLibrary
import shiori.app.library.DownloadManager
import shiori.app.library.LibraryBackedEngine
import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.SourcesFacade

/**
 * Downloads while the process lives. Still to come, from the downloads crewmate: the foreground
 * service, Wi-Fi only, waiting for network or space, and resuming after process death.
 */
class LibraryDownloads(
    sources: SourcesFacade,
    private val store: DownloadLibrary,
    scope: CoroutineScope,
) : DownloadsFacade {
    private val manager = DownloadManager(sources, store, scope, sources::fetchCover)
    private val reader = LibraryBackedEngine(sources, store)
    private val requested = HashMap<String, List<Chapter>>()

    override val library: StateFlow<LibraryState> = store.state
    override val items: StateFlow<List<DownloadItem>> =
        manager.jobs.map { jobs -> jobs.map { it.toItem() } }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun enqueue(manga: Manga, chapters: List<Chapter>) {
        val job = manager.enqueue(manga, chapters) ?: return
        synchronized(requested) { requested[job.id] = requested[job.id].orEmpty() + chapters }
    }

    override fun cancel(itemId: String) = manager.cancel(itemId)

    // STUB, must not be released: stops the whole job. Replaced by the downloads branch.
    override fun cancelChapters(manga: Manga, chapterIds: Collection<String>) {
        val ids = chapterIds.toSet()
        manager.jobs.value
            .filter { job -> job.isActive && job.manga.isSame(manga) && (job.currentChapterId in ids || job.queuedChapterIds.any { it in ids }) }
            .forEach { manager.cancel(it.id) }
    }

    override fun retry(itemId: String) {
        val job = manager.jobs.value.firstOrNull { it.id == itemId && !it.isActive } ?: return
        val chapters = synchronized(requested) { requested.remove(itemId) } ?: return
        manager.dismiss(itemId)
        enqueue(job.manga, chapters)
    }

    override fun dismiss(itemId: String) = manager.dismiss(itemId)

    override fun dismissFinished() = manager.dismissFinished()

    override suspend fun removeChapters(manga: Manga, chapterIds: Collection<String>) =
        withContext(Dispatchers.IO) { store.removeChapters(manga, chapterIds) }

    override suspend fun removeManga(manga: Manga) {
        manager.cancelAndJoinManga(manga)
        withContext(Dispatchers.IO) { store.removeManga(manga) }
    }

    override suspend fun savedPages(manga: Manga, chapter: Chapter): List<Page>? {
        store.awaitLoaded()
        return withContext(Dispatchers.IO) { store.localPages(manga, chapter) }
    }

    override suspend fun readSavedPage(page: Page): ByteArray = reader.fetchPageImage(page)
}

internal fun DownloadJob.toItem(): DownloadItem {
    val chapterPart = if (currentPageCount > 0) currentPage.toFloat() / currentPageCount else 0f
    val done = if (isActive) chaptersDone + chapterPart else chaptersDone.toFloat()
    return DownloadItem(
        id = id,
        manga = manga,
        status = status,
        chapterTotal = chapterTotal,
        chaptersDone = chaptersDone,
        progress = if (chapterTotal > 0) (done / chapterTotal).coerceIn(0f, 1f) else 0f,
        currentChapterId = currentChapterId.takeIf { isActive },
        currentChapterPercent = (chapterPart * 100).toInt(),
        queuedChapterIds = if (isActive) queuedChapterIds else emptySet(),
        error = error,
    )
}
