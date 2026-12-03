package shiori.android.readerhost

import androidx.compose.runtime.Immutable
import shiori.android.catalog.isSame
import shiori.android.downloads.DownloadItem
import shiori.android.downloads.WaitReason
import shiori.android.reader.ChapterState
import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.Manga

/** Which chapters of one manga are saved, queued, being saved or missing. One lookup per chapter. */
@Immutable
class ChapterStates(manga: Manga, library: LibraryState, items: List<DownloadItem>) {
    private val saved = library.manga.firstOrNull { it.manga.isSame(manga) }?.chapters.orEmpty().mapTo(HashSet()) { it.chapter.id }
    private val item = items.firstOrNull { it.isActive && it.manga.isSame(manga) }

    val waitingFor: WaitReason? get() = item?.waitingFor

    operator fun get(chapter: Chapter): ChapterState = when {
        chapter.id in saved -> ChapterState.Saved
        item == null -> ChapterState.Missing
        chapter.id == item.currentChapterId -> ChapterState.Downloading(item.currentChapterPercent)
        chapter.id in item.queuedChapterIds -> ChapterState.Queued
        else -> ChapterState.Missing
    }
}

/** For a single chapter. Lists use [ChapterStates]. */
fun chapterState(manga: Manga, chapter: Chapter, library: LibraryState, items: List<DownloadItem>): ChapterState =
    ChapterStates(manga, library, items)[chapter]
