package shiori.android.downloads

import kotlinx.coroutines.flow.StateFlow
import shiori.app.library.DownloadStatus
import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError

/** Why a queued download is not running. WIFI also when there is no network at all and only Wi-Fi may be used. */
enum class WaitReason { WIFI, NETWORK, STORAGE }

/** One row in Activity: everything queued for one manga. */
data class DownloadItem(
    val id: String,
    val manga: Manga,
    val status: DownloadStatus,
    val chapterTotal: Int,
    val chaptersDone: Int = 0,
    /** Whole job, 0..1. */
    val progress: Float = 0f,
    val currentChapterId: String? = null,
    /** Percent of the current chapter. */
    val currentChapterPercent: Int = 0,
    val queuedChapterIds: Set<String> = emptySet(),
    /** Set only while [status] is QUEUED. */
    val waitingFor: WaitReason? = null,
    /** A sentence for the user when [status] is FAILED. */
    val error: String? = null,
    /** The chapters this item has saved. */
    val savedChapterIds: Set<String> = emptySet(),
    /** Set when [status] is FAILED and only the user can help: the site's browser check, then a retry. */
    val browserCheck: EngineError.CloudflareChallenge? = null,
) {
    val isActive: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING
}

/** Saving chapters to the device, and reading what is saved. Safe to call from the UI thread. */
interface DownloadsFacade {
    /** What is on the device. `loaded` is false until the first scan has finished. */
    val library: StateFlow<LibraryState>

    /** Queued, running and finished downloads of this session, oldest first. */
    val items: StateFlow<List<DownloadItem>>

    /** Queues the chapters that are not saved or queued yet. */
    fun enqueue(manga: Manga, chapters: List<Chapter>)

    fun cancel(itemId: String)

    /** Cancels only these queued or running chapters; the rest of the manga's item goes on. */
    fun cancelChapters(manga: Manga, chapterIds: Collection<String>)

    /** Queues a failed item's missing chapters again. */
    fun retry(itemId: String)

    /** Removes a finished item from [items]; what it saved stays. */
    fun dismiss(itemId: String)

    fun dismissFinished()

    suspend fun removeChapters(manga: Manga, chapterIds: Collection<String>)

    /** Stops the manga's downloads, then deletes everything saved for it. */
    suspend fun removeManga(manga: Manga)

    /** The saved pages, or null when the chapter is not on the device. */
    suspend fun savedPages(manga: Manga, chapter: Chapter): List<Page>?

    /** Reads a page returned by [savedPages]. */
    suspend fun readSavedPage(page: Page): ByteArray
}
