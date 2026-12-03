package shiori.android.readerhost

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import shiori.android.catalog.ChapterList
import shiori.android.catalog.MangaCatalog
import shiori.android.catalog.forUser
import shiori.android.catalog.isSame
import shiori.android.catalog.neighbour
import shiori.android.catalog.numberText
import shiori.android.catalog.readingOrder
import shiori.android.downloads.DownloadsFacade
import shiori.android.reader.ReaderChapter
import shiori.android.reader.ReaderContent
import shiori.android.reader.ReaderPage
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page

internal class CatalogReaderContent(
    private val manga: Manga,
    private val catalog: MangaCatalog,
    private val downloads: DownloadsFacade,
) : ViewModel(), ReaderContent {
    private val list = MutableStateFlow<ChapterList?>(null)
    private val error = MutableStateFlow<String?>(null)

    /** First chapter first; null until the source has answered and the library is known. */
    private val ordered: StateFlow<List<Chapter>?> =
        combine(list, downloads.library) { list, library ->
            if (list == null || !library.loaded) return@combine null
            readingOrder(list.listed, library.manga.firstOrNull { it.manga.isSame(manga) }?.chapters.orEmpty().map { it.chapter })
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    override val mangaTitle: String = manga.title
    override val chaptersError: StateFlow<String?> = error.asStateFlow()
    override val chapters: StateFlow<List<ReaderChapter>?> =
        combine(ordered, downloads.library, downloads.items) { chapters, library, items ->
            val states = ChapterStates(manga, library, items)
            chapters?.map { ReaderChapter(it.id, it.numberText(), it.name, states[it]) }
        }.conflate().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        retryChapters()
    }

    override fun retryChapters() {
        viewModelScope.launch {
            error.value = null
            try {
                list.value = catalog.chapterList(manga)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error.value = failure.forUser()
            }
        }
    }

    override fun neighbour(chapterId: String, forward: Boolean): String? = ordered.value?.neighbour(chapterId, forward)?.id

    override suspend fun loadPages(chapterId: String): List<ReaderPage> {
        val chapter = checkNotNull(ordered.value?.firstOrNull { it.id == chapterId }) { "Unknown chapter" }
        return catalog.pages(manga, chapter).sortedBy { it.index }.map { ReaderPage(it.imageUrl) }
    }

    override suspend fun loadImage(page: ReaderPage): ByteArray = catalog.image(Page(0, page.key))

    override fun download(chapterIds: List<String>) {
        val ids = chapterIds.toSet()
        val chosen = ordered.value.orEmpty().filter { it.id in ids }
        if (chosen.isNotEmpty()) downloads.enqueue(manga, chosen)
    }

    override fun describe(error: Throwable): String = error.forUser()
}
