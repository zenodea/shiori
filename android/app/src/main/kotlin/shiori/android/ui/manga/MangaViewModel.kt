package shiori.android.ui.manga

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import shiori.android.catalog.MangaRef
import shiori.android.catalog.browserCheck
import shiori.android.catalog.chaptersOf
import shiori.android.catalog.forUser
import shiori.android.catalog.isSame
import shiori.android.di.AppContainer
import shiori.android.downloads.DownloadItem
import shiori.android.reader.ChapterState
import shiori.android.readerhost.ChapterStates
import shiori.app.library.LibraryState
import shiori.app.library.SavedManga
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Source
import shiori.engine.EngineError

/** What came from the source. */
internal data class LoadedManga(
    val details: Manga? = null,
    /** As the source lists them; null until it has answered. */
    val listed: List<Chapter>? = null,
    /** Why the last load failed; a sentence. */
    val failure: String? = null,
    /** What ends that failure: the site's browser check, then a refresh. */
    val browserCheck: EngineError.CloudflareChallenge? = null,
    val refreshing: Boolean = false,
)

@Immutable
internal data class MangaUi(
    val loaded: LoadedManga,
    val manga: Manga,
    /** The saved chapters at once, then the source's too; newest first. Null while there are none to show. */
    val rows: List<ChapterRow>?,
    val saved: SavedManga?,
    val states: ChapterStates,
    val meta: String,
) {
    /** The source has not answered, or failed: [rows] are only the chapters on the device. */
    val onlySaved: Boolean = loaded.listed == null && rows != null

    /** The source's chapters are still to come. */
    val waiting: Boolean = onlySaved && loaded.failure == null

    /** Where reading starts; null when not known yet. While the source fails, a chapter that opens without it. */
    val first: String? get() = (rows?.lastOrNull { loaded.failure == null || states[it.chapter] == ChapterState.Saved } ?: rows?.lastOrNull())?.id
    val order: List<String> = rows.orEmpty().map { it.id }

    /** In reading order, so the first chapter is saved first. */
    val missing: List<Chapter> = chaptersThat { it == ChapterState.Missing }
    val savedCount: Int = if (rows == null || onlySaved) saved?.chapters.orEmpty().size else chaptersThat { it == ChapterState.Saved }.size
    val activeCount: Int = chaptersThat { it == ChapterState.Queued || it is ChapterState.Downloading }.size

    /** Nothing can be read: no chapters, or none could be loaded. */
    val nothingToRead: Boolean = rows?.isEmpty() ?: (loaded.failure != null)

    fun chaptersThat(ids: Set<String>? = null, state: (ChapterState) -> Boolean): List<Chapter> =
        rows.orEmpty().asReversed().mapNotNull { row -> row.chapter.takeIf { (ids == null || it.id in ids) && state(states[it]) } }
}

internal class MangaViewModel(private val ref: MangaRef, private val container: AppContainer) : ViewModel() {
    private val manga = ref.toManga()
    private val downloads = container.downloads
    private val loaded = MutableStateFlow(LoadedManga())
    private val rows = Rows(manga)
    private var loading: Job? = null
    private var loadingDetails: Job? = null

    val ui: StateFlow<MangaUi> =
        combine(loaded, downloads.library, downloads.items, container.sources.installedSources, ::ui)
            .conflate()
            .flowOn(Dispatchers.Default)
            .stateIn(
                viewModelScope,
                SharingStarted.WhileSubscribed(5_000),
                ui(loaded.value, downloads.library.value, downloads.items.value, container.sources.installedSources.value),
            )

    init {
        load()
    }

    private fun ui(loaded: LoadedManga, library: LibraryState, items: List<DownloadItem>, sources: List<Source>?): MangaUi {
        val saved = library.manga.firstOrNull { it.manga.isSame(manga) }
        val shown = (loaded.details ?: saved?.manga)?.keeping(manga) ?: manga
        return MangaUi(loaded, shown, rows.of(library, saved, loaded.listed), saved, ChapterStates(manga, library, items), metaLine(shown, sources))
    }

    fun refresh() {
        loaded.update { it.copy(refreshing = true) }
        if (loading?.isActive != true) load()
    }

    private fun load() {
        // On its own: details that never come must not keep the chapters from being asked for again.
        loadingDetails?.cancel()
        loadingDetails = viewModelScope.launch {
            attempt { container.catalog.details(manga) }.onSuccess { found -> loaded.update { it.copy(details = found) } }
        }
        loading = viewModelScope.launch {
            attempt { container.catalog.chapterList(manga) }
                .onSuccess { list ->
                    // What the source listed earlier says more than nothing.
                    loaded.update { if (list.failure == null) it.copy(listed = list.listed, failure = null, browserCheck = null) else it.failed(list.failure) }
                }
                .onFailure { error -> loaded.update { it.failed(error) } }
            loaded.update { it.copy(refreshing = false) }
        }
    }

    fun download(chapters: List<Chapter>) {
        if (chapters.isNotEmpty()) downloads.enqueue(ui.value.manga, chapters)
    }

    fun cancel(chapterIds: Collection<String>) = downloads.cancelChapters(manga, chapterIds)

    // Leaving the screen does not stop a removal half-way.
    fun remove(chapterIds: Collection<String>) {
        viewModelScope.launch { withContext(NonCancellable) { attempt { downloads.removeChapters(manga, chapterIds) } } }
    }

    /** What is on the device goes too, because that always belongs to the library. */
    fun leaveLibrary() {
        viewModelScope.launch {
            withContext(NonCancellable) { attempt { downloads.removeManga(manga) }.onSuccess { container.shelf.remove(ref) } }
        }
    }

    fun removeAll() {
        viewModelScope.launch { withContext(NonCancellable) { attempt { downloads.removeManga(manga) } } }
    }
}

private fun LoadedManga.failed(error: Throwable) = copy(failure = error.forUser(), browserCheck = error.browserCheck())

/** Download progress changes the state many times a second, but not the rows. */
private class Rows(private val manga: Manga) {
    private var made: Triple<List<Chapter>?, SavedManga?, List<ChapterRow>>? = null

    @Synchronized fun of(library: LibraryState, saved: SavedManga?, listed: List<Chapter>?): List<ChapterRow>? {
        made?.let { (forListed, forSaved, rows) -> if (forListed === listed && forSaved === saved && library.loaded) return rows }
        val chapters = library.chaptersOf(manga, listed) ?: return null
        return chapterRows(chapters.asReversed()).also { made = Triple(listed, saved, it) }
    }
}

private inline fun <T> attempt(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }

/** Details may leave things out, and must never turn this into another manga. */
private fun Manga.keeping(known: Manga): Manga = copy(
    id = known.id,
    sourceId = known.sourceId,
    url = known.url,
    title = title.ifBlank { known.title },
    author = author ?: known.author,
    coverUrl = coverUrl ?: known.coverUrl,
)
