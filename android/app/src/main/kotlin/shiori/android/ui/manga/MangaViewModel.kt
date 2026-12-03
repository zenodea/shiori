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
import shiori.android.catalog.forUser
import shiori.android.catalog.isSame
import shiori.android.catalog.readingOrder
import shiori.android.di.AppContainer
import shiori.android.downloads.DownloadItem
import shiori.android.reader.ChapterState
import shiori.android.readerhost.ChapterStates
import shiori.app.library.LibraryState
import shiori.app.library.SavedManga
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Source

/** What came from the source. */
internal data class LoadedManga(
    val manga: Manga,
    /** As the source lists them; null until it has answered. */
    val listed: List<Chapter>? = null,
    /** Why the last load failed; a sentence. */
    val failure: String? = null,
    val refreshing: Boolean = false,
)

@Immutable
internal data class MangaUi(
    val loaded: LoadedManga,
    /** The source's and the saved chapters, newest first; null until loaded. */
    val rows: List<ChapterRow>?,
    val saved: SavedManga?,
    val states: ChapterStates,
    val meta: String,
) {
    val manga: Manga get() = loaded.manga

    /** The source failed, so [rows] are only the chapters on the device. */
    val onlySaved: Boolean = loaded.listed == null && rows != null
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

internal class MangaViewModel(ref: MangaRef, private val container: AppContainer) : ViewModel() {
    private val manga = ref.toManga()
    private val downloads = container.downloads
    private val loaded = MutableStateFlow(LoadedManga(manga))
    private val rows = Rows()
    private var loading: Job? = null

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
        val rows = when {
            !library.loaded -> null
            loaded.listed != null -> rows.of(loaded.listed, saved)
            loaded.failure != null && saved != null -> rows.of(emptyList(), saved)
            else -> null
        }
        return MangaUi(loaded, rows, saved, ChapterStates(manga, library, items), metaLine(loaded.manga, sources))
    }

    fun refresh() {
        if (loading?.isActive == true) return
        loaded.update { it.copy(refreshing = true) }
        load()
    }

    private fun load() {
        loading = viewModelScope.launch {
            launch {
                attempt { container.catalog.details(manga) }.onSuccess { found -> loaded.update { it.copy(manga = found.keeping(manga)) } }
            }
            attempt { container.catalog.chapterList(manga) }
                .onSuccess { list ->
                    // What the source listed earlier says more than nothing.
                    loaded.update { if (list.failure == null) it.copy(listed = list.listed, failure = null) else it.copy(failure = list.failure.forUser()) }
                }
                .onFailure { error -> loaded.update { it.copy(failure = error.forUser()) } }
            loaded.update { it.copy(refreshing = false) }
        }
    }

    fun download(chapters: List<Chapter>) {
        if (chapters.isNotEmpty()) downloads.enqueue(loaded.value.manga, chapters)
    }

    fun cancel(chapterIds: Collection<String>) = downloads.cancelChapters(manga, chapterIds)

    // Leaving the screen does not stop a removal half-way.
    fun remove(chapterIds: Collection<String>) {
        viewModelScope.launch { withContext(NonCancellable) { attempt { downloads.removeChapters(manga, chapterIds) } } }
    }

    fun removeAll() {
        viewModelScope.launch { withContext(NonCancellable) { attempt { downloads.removeManga(manga) } } }
    }
}

/** Download progress changes the state many times a second, but not the rows. */
private class Rows {
    private var made: Triple<List<Chapter>, SavedManga?, List<ChapterRow>>? = null

    @Synchronized fun of(listed: List<Chapter>, saved: SavedManga?): List<ChapterRow> {
        made?.let { (forListed, forSaved, rows) -> if (forListed === listed && forSaved === saved) return rows }
        val chapters = readingOrder(listed, saved?.chapters.orEmpty().map { it.chapter })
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
