package shiori.android.fake

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import shiori.android.catalog.isSame
import shiori.android.downloads.DownloadItem
import shiori.android.downloads.DownloadsFacade
import shiori.android.downloads.WaitReason
import shiori.app.library.DownloadStatus
import shiori.app.library.LibraryState
import shiori.app.library.SavedChapter
import shiori.app.library.SavedManga
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import java.io.File

/** [DownloadsFacade] in memory. Set [library] and [items] directly; [enqueue] only queues. */
class FakeDownloads(manga: List<SavedManga> = emptyList(), items: List<DownloadItem> = emptyList()) : DownloadsFacade {
    override val library = MutableStateFlow(LibraryState(manga, loaded = true))
    override val items = MutableStateFlow(items)
    private var nextId = 0

    override fun enqueue(manga: Manga, chapters: List<Chapter>) {
        val saved = library.value.manga.firstOrNull { it.manga.isSame(manga) }?.chapters.orEmpty().map { it.chapter.id }.toSet()
        val missing = chapters.map { it.id }.filterNot { it in saved }.toSet()
        if (missing.isEmpty()) return
        val active = items.value.firstOrNull { it.isActive && it.manga.isSame(manga) }
        if (active != null) {
            val added = missing - active.queuedChapterIds - setOfNotNull(active.currentChapterId)
            change(active.id) { it.copy(chapterTotal = it.chapterTotal + added.size, queuedChapterIds = it.queuedChapterIds + added) }
        } else {
            items.update { it + DownloadItem("new-${nextId++}", manga, DownloadStatus.QUEUED, missing.size, queuedChapterIds = missing) }
        }
    }

    /** Marks chapters as saved, as if their download had finished. */
    fun save(manga: Manga, chapters: List<Chapter>) = library.update { state ->
        val existing = state.manga.firstOrNull { it.manga.isSame(manga) }
        val all = (existing?.chapters.orEmpty() + chapters.map { SavedChapter(it, 23, 9_400_000, it.name) }).distinctBy { it.chapter.id }
        val saved = SavedManga(manga, null, all.sortedBy { it.chapter.number }, all.sumOf { it.sizeBytes }, File("/demo", manga.title).toPath())
        state.copy(manga = (state.manga.filterNot { it.manga.isSame(manga) } + saved).sortedBy { it.manga.title })
    }

    override fun cancel(itemId: String) = change(itemId) { it.copy(status = DownloadStatus.CANCELLED, currentChapterId = null, queuedChapterIds = emptySet()) }
    override fun cancelChapters(manga: Manga, chapterIds: Collection<String>) {
        val active = items.value.firstOrNull { it.isActive && it.manga.isSame(manga) } ?: return
        val ids = chapterIds.toSet()
        val left = active.queuedChapterIds - ids
        if (left.isEmpty() && (active.currentChapterId == null || active.currentChapterId in ids)) return cancel(active.id)
        val stopped = active.queuedChapterIds.size - left.size + if (active.currentChapterId in ids) 1 else 0
        change(active.id) {
            it.copy(
                chapterTotal = it.chapterTotal - stopped,
                queuedChapterIds = left,
                currentChapterId = it.currentChapterId.takeUnless { id -> id in ids },
            )
        }
    }

    override fun retry(itemId: String) = change(itemId) { it.copy(status = DownloadStatus.QUEUED, error = null) }
    override fun dismiss(itemId: String) = items.update { list -> list.filterNot { it.id == itemId && !it.isActive } }
    override fun dismissFinished() = items.update { list -> list.filter { it.isActive } }

    override suspend fun removeChapters(manga: Manga, chapterIds: Collection<String>) = library.update { state ->
        state.copy(
            manga = state.manga.mapNotNull { saved ->
                if (!saved.manga.isSame(manga)) return@mapNotNull saved
                val kept = saved.chapters.filterNot { it.chapter.id in chapterIds }
                if (kept.isEmpty()) null else saved.copy(chapters = kept, sizeBytes = kept.sumOf { it.sizeBytes })
            },
        )
    }

    override suspend fun removeManga(manga: Manga) = library.update { state -> state.copy(manga = state.manga.filterNot { it.manga.isSame(manga) }) }
    override suspend fun savedPages(manga: Manga, chapter: Chapter): List<Page>? = null
    override suspend fun readSavedPage(page: Page): ByteArray = error("Nothing is on disk")

    private fun change(id: String, block: (DownloadItem) -> DownloadItem) =
        items.update { list -> list.map { if (it.id == id) block(it) else it } }

    companion object {
        /** The state of the Activity and Downloaded mockups. */
        fun demo() = FakeDownloads(
            manga = Demo.savedManga(),
            items = listOf(
                DownloadItem(
                    "letters", Demo.letters, DownloadStatus.RUNNING, chapterTotal = 12, chaptersDone = 6, progress = 0.58f,
                    currentChapterId = "${Demo.letters.id}:23", currentChapterPercent = 40,
                    queuedChapterIds = (24..28).map { "${Demo.letters.id}:$it" }.toSet(),
                ),
                DownloadItem(
                    "harbor", Demo.harbor, DownloadStatus.RUNNING, chapterTotal = 1, progress = 0.64f,
                    currentChapterId = "${Demo.harbor.id}:31", currentChapterPercent = 64,
                ),
                DownloadItem("engine", Demo.engine, DownloadStatus.QUEUED, chapterTotal = 12, waitingFor = WaitReason.WIFI),
                DownloadItem("starlings", Demo.starlings, DownloadStatus.COMPLETE, chapterTotal = 14, chaptersDone = 14, progress = 1f),
                DownloadItem("market", Demo.market, DownloadStatus.COMPLETE, chapterTotal = 18, chaptersDone = 18, progress = 1f),
            ),
        )
    }
}
