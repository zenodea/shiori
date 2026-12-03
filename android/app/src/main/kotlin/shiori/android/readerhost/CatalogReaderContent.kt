package shiori.android.readerhost

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import shiori.android.catalog.MangaCatalog
import shiori.android.catalog.forUser
import shiori.android.catalog.isSame
import shiori.android.catalog.numberText
import shiori.android.downloads.DownloadItem
import shiori.android.downloads.DownloadsFacade
import shiori.android.reader.ChapterState
import shiori.android.reader.ReaderChapter
import shiori.android.reader.ReaderContent
import shiori.android.reader.ReaderPage
import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page

internal class CatalogReaderContent(
    private val manga: Manga,
    private val catalog: MangaCatalog,
    private val downloads: DownloadsFacade,
) : ViewModel(), ReaderContent {
    private val source = MutableStateFlow<List<Chapter>?>(null)
    private val error = MutableStateFlow<String?>(null)

    override val mangaTitle: String = manga.title
    override val chaptersError: StateFlow<String?> = error.asStateFlow()
    override val chapters: StateFlow<List<ReaderChapter>?> =
        combine(source, downloads.library, downloads.items) { list, library, items ->
            // Sources list the newest chapter first; reading goes the other way.
            list?.asReversed()?.map { ReaderChapter(it.id, it.numberText(), it.name, chapterState(manga, it, library, items)) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        retryChapters()
    }

    override fun retryChapters() {
        viewModelScope.launch {
            error.value = null
            try {
                source.value = catalog.chapters(manga)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error.value = failure.forUser()
            }
        }
    }

    override suspend fun loadPages(chapterId: String): List<ReaderPage> {
        val chapter = checkNotNull(source.value?.firstOrNull { it.id == chapterId }) { "Unknown chapter" }
        return catalog.pages(manga, chapter).sortedBy { it.index }.map { ReaderPage(it.imageUrl) }
    }

    override suspend fun loadImage(page: ReaderPage): ByteArray = catalog.image(Page(0, page.key))

    override fun download(chapterIds: List<String>) {
        val ids = chapterIds.toSet()
        val chosen = source.value.orEmpty().filter { it.id in ids }.asReversed()
        if (chosen.isNotEmpty()) downloads.enqueue(manga, chosen)
    }

    override fun describe(error: Throwable): String = error.forUser()
}

/** Whether one chapter is saved, queued, being saved or missing. */
fun chapterState(manga: Manga, chapter: Chapter, library: LibraryState, items: List<DownloadItem>): ChapterState {
    val saved = library.manga.firstOrNull { it.manga.isSame(manga) }?.chapters.orEmpty()
    if (saved.any { it.chapter.id == chapter.id }) return ChapterState.Saved
    val item = items.firstOrNull { it.isActive && it.manga.isSame(manga) } ?: return ChapterState.Missing
    return when (chapter.id) {
        item.currentChapterId -> ChapterState.Downloading(item.currentChapterPercent)
        in item.queuedChapterIds -> ChapterState.Queued
        else -> ChapterState.Missing
    }
}
