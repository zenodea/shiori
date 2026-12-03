package shiori.android.readerhost

import shiori.android.kept.ReadingPlace
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import shiori.android.catalog.MangaCatalog
import shiori.android.catalog.browserCheck
import shiori.android.catalog.chaptersOf
import shiori.android.catalog.forUser
import shiori.android.catalog.neighbour
import shiori.android.catalog.numberText
import shiori.android.downloads.DownloadsFacade
import shiori.android.reader.ReaderAction
import shiori.android.reader.ReaderChapter
import shiori.android.reader.ReaderContent
import shiori.android.reader.ReaderPage
import shiori.android.ui.browse.OPEN_BROWSER_CHECK
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError

internal class CatalogReaderContent(
    private val manga: Manga,
    private val catalog: MangaCatalog,
    private val downloads: DownloadsFacade,
    /** The chapter the reader starts with; null for the first one. */
    start: String? = null,
    override val networkReturns: StateFlow<Int> = MutableStateFlow(0),
    private val onPlace: (ReadingPlace) -> Unit = {},
) : ViewModel(), ReaderContent {
    private val listed = MutableStateFlow<List<Chapter>?>(null)
    private val _opened = MutableStateFlow(start)
    private val failure = MutableStateFlow<Throwable?>(null)
    private val error = MutableStateFlow<String?>(null)
    private val action = MutableStateFlow<ReaderAction?>(null)
    private val checks = Channel<EngineError.CloudflareChallenge>(Channel.CONFLATED)
    private var checkAnswer: CompletableDeferred<Boolean>? = null

    /** Browser checks to open now; say how each ended with [checked]. */
    val browserChecks: Flow<EngineError.CloudflareChallenge> = checks.receiveAsFlow()

    /** The chapter whose pages were asked for last; before that, the one to start with. */
    val opened: StateFlow<String?> = _opened.asStateFlow()

    /** First chapter first. Saved chapters do not wait for the source; an [opened] one that is not saved does, until that fails. */
    private val ordered: StateFlow<List<Chapter>?> =
        combine(listed, downloads.library, failure, _opened) { listed, library, failure, opened ->
            library.chaptersOf(manga, listed)
                ?.takeIf { chapters -> listed != null || opened == null || failure != null || chapters.any { it.id == opened } }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    override val mangaTitle: String = manga.title
    override val chaptersError: StateFlow<String?> = error.asStateFlow()
    override val chaptersAction: StateFlow<ReaderAction?> = action.asStateFlow()
    override val chapters: StateFlow<List<ReaderChapter>?> =
        combine(ordered, downloads.library, downloads.items) { chapters, library, items ->
            val states = ChapterStates(manga, library, items)
            chapters?.map { ReaderChapter(it.id, it.numberText(), it.name, states[it], it.scanlator) }
        }.conflate().flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        val known = catalog.knownChapters(manga)
        listed.value = known?.listed
        if (known?.isFresh != true) retryChapters()
    }

    override fun retryChapters() {
        viewModelScope.launch {
            failed(null)
            try {
                val answer = catalog.chapterList(manga)
                if (answer.failure == null) listed.value = answer.listed else failed(answer.failure)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed(failure)
            }
        }
    }

    /** The list known before is as good as no failure. */
    private fun failed(cause: Throwable?) {
        val shown = cause.takeIf { listed.value == null }
        // Before [failure]: the saved chapters it lets through come with their reason.
        error.value = shown?.forUser()
        action.value = shown?.let(::actionFor)
        failure.value = shown
    }

    override fun actionFor(error: Throwable): ReaderAction? =
        error.browserCheck()?.let { check -> ReaderAction(OPEN_BROWSER_CHECK) { open(check) } }

    private suspend fun open(check: EngineError.CloudflareChallenge): Boolean {
        checkAnswer?.let { return it.await() }
        val answer = CompletableDeferred<Boolean>()
        checkAnswer = answer
        checks.send(check)
        return answer.await()
    }

    fun checked(passed: Boolean) {
        checkAnswer?.complete(passed)
        checkAnswer = null
    }

    override fun neighbour(chapterId: String, forward: Boolean): String? = ordered.value?.neighbour(chapterId, forward)?.id

    override fun opened(chapterId: String) {
        _opened.value = chapterId
    }

    override fun at(chapterId: String, pages: IntRange, count: Int) {
        val chapters = ordered.value ?: return
        val index = chapters.indexOfFirst { it.id == chapterId }
        val chapter = chapters.getOrNull(index) ?: return
        fun Chapter.known() = number.takeIf { it.isFinite() && it >= 0 }
        onPlace(
            ReadingPlace(
                chapterId, chapter.name, chapter.known(), chapters.mapNotNull { it.known() }.maxOrNull(), index, chapters.size, pages.first, count,
                // While only the saved chapters are known there can be more.
                finished = listed.value != null && pages.last >= count - 1 && chapters.neighbour(chapterId, forward = true) == null,
                at = System.currentTimeMillis(),
            ),
        )
    }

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
