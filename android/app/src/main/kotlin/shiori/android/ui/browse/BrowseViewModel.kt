package shiori.android.ui.browse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import shiori.core.Manga
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.SourcePage
import shiori.engine.SourcesFacade

enum class Listing { POPULAR, LATEST }

/** What to list. A [query] wins over [listing]. */
data class BrowseRequest(val sourceId: String, val listing: Listing, val query: String = "") {
    val key: String get() = "$sourceId|$listing|$query"
}

data class BrowseState(
    /** What [items] answer; stays the old one until the new answer is in. */
    val shown: BrowseRequest? = null,
    val items: List<Manga> = emptyList(),
    val nextPage: Int? = null,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: Throwable? = null,
    /** When [error] happened, on the wall clock. */
    val failedAt: Long = 0,
    val moreError: Throwable? = null,
)

class BrowseViewModel(private val sources: SourcesFacade, private val awaitCovers: suspend () -> Unit = {}) : ViewModel() {
    private val mutableState = MutableStateFlow(BrowseState())
    val state: StateFlow<BrowseState> = mutableState.asStateFlow()

    private var requested: BrowseRequest? = null
    private var job: Job? = null

    /** Chapter counts by manga id; null when the source would not say. */
    val counts = mutableStateMapOf<String, Int?>()
    private val countPermits = Semaphore(2)

    /** After a failure that is not the manga's: for a while that grows, or until the next list loads. */
    var countsPaused by mutableStateOf(false)
        private set
    private var countsResume: Job? = null
    private var countsBreak = FIRST_BREAK_MS

    fun show(request: BrowseRequest) {
        if (request != requested) load(request)
    }

    fun retry() {
        requested?.let(::load)
    }

    private fun load(request: BrowseRequest) {
        val newSource = requested?.sourceId != request.sourceId
        requested = request
        job?.cancel()
        mutableState.update {
            if (newSource || it.error != null) BrowseState(loading = true) else it.copy(loading = true, loadingMore = false, moreError = null)
        }
        job = viewModelScope.launch {
            if (request.query.isNotEmpty()) delay(SEARCH_DEBOUNCE_MS)
            mutableState.value = try {
                val page = fetch(request, 1)
                resumeCounts()
                // What a source refused earlier it may answer now.
                counts.entries.removeAll { it.value == null }
                BrowseState(request, page.results.distinctBy { it.id }, nextPage = if (page.hasNextPage) 2 else null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                BrowseState(request, error = failure, failedAt = System.currentTimeMillis())
            }
        }
    }

    fun loadMore() {
        val current = mutableState.value
        val request = current.shown ?: return
        val page = current.nextPage ?: return
        if (current.loading || current.loadingMore || request != requested) return
        mutableState.update { it.copy(loadingMore = true, moreError = null) }
        job = viewModelScope.launch {
            try {
                val next = fetch(request, page)
                mutableState.update {
                    val items = (it.items + next.results).distinctBy { manga -> manga.id }
                    // A source that repeats itself has no more to give.
                    val more = next.hasNextPage && items.size > it.items.size
                    it.copy(items = items, nextPage = if (more) page + 1 else null, loadingMore = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutableState.update { it.copy(loadingMore = false, moreError = failure) }
            }
        }
    }

    private suspend fun fetch(request: BrowseRequest, page: Int): SourcePage<Manga> = when {
        request.query.isNotEmpty() -> sources.searchPage(request.sourceId, request.query, page)
        request.listing == Listing.LATEST -> sources.latestPage(request.sourceId, page)
        else -> sources.popularPage(request.sourceId, page)
    }

    /** Call while the card shows; cancelled, it asks again the next time. Saved chapters would be the wrong count. */
    suspend fun loadCount(manga: Manga) {
        if (manga.id in counts || countsPaused) return
        countPermits.withPermit {
            // A count costs several requests of the few a source allows, so the covers on screen come first.
            delay(COUNT_DELAY_MS)
            awaitCovers()
            if (manga.id in counts || countsPaused) return
            try {
                counts[manga.id] = sources.chapters(manga.id).size
                countsBreak = FIRST_BREAK_MS
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val engine = failure as? EngineException
                when (engine?.error) {
                    EngineError.RateLimited -> pauseCounts(maxOf(countsBreak, engine.retryAfter?.toMillis() ?: RATE_LIMIT_MS))
                    EngineError.NetworkUnavailable -> pauseCounts(countsBreak)
                    // Only the user can end this one; then the list loads again.
                    is EngineError.CloudflareChallenge -> pauseCounts(null)
                    else -> counts[manga.id] = null
                }
            }
        }
    }

    private fun pauseCounts(millis: Long?) {
        countsPaused = true
        countsResume?.cancel()
        countsResume = millis?.let {
            viewModelScope.launch {
                delay(it)
                countsPaused = false
            }
        }
        countsBreak = minOf(countsBreak * 2, LAST_BREAK_MS)
    }

    private fun resumeCounts() {
        countsResume?.cancel()
        countsPaused = false
        countsBreak = FIRST_BREAK_MS
    }

    private companion object {
        const val FIRST_BREAK_MS = 5_000L
        const val LAST_BREAK_MS = 120_000L
        const val RATE_LIMIT_MS = 30_000L
        const val SEARCH_DEBOUNCE_MS = 250L
        const val COUNT_DELAY_MS = 300L
    }
}
