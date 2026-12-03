package shiori.android.ui.shelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import shiori.android.catalog.MangaCatalog
import shiori.android.ui.manga.key
import shiori.core.Chapter
import shiori.core.Manga

/** Which chapters the source lists, for the manga selected on a wide window. */
internal class ShelfViewModel(private val catalog: MangaCatalog) : ViewModel() {
    private val _listed = MutableStateFlow<Map<String, List<Chapter>>>(emptyMap())

    /** The source's chapters by manga key. Nothing while loading or offline. */
    val listed: StateFlow<Map<String, List<Chapter>>> = _listed.asStateFlow()
    private class Asked(val returns: Int, val job: Job)
    private val asked = HashMap<String, Asked>()

    /** Loads them if that has not been done. Asks again when the network came back since: [returns] counts that. */
    fun need(manga: Manga, returns: Int): Job? {
        val key = manga.key()
        if (key in _listed.value || asked[key]?.returns == returns) return asked[key]?.job
        asked.remove(key)?.job?.cancel()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val list = catalog.chapterList(manga)
                if (list.failure == null) {
                    _listed.update { it + (key to list.listed) }
                } else {
                    asked -= key
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Only the count is missing; selecting the manga again asks again.
                asked -= key
            }
        }
        asked[key] = Asked(returns, job)
        job.start()
        return job
    }

    /** One after the other: sources allow few requests. */
    suspend fun needAll(manga: List<Manga>, returns: Int) = manga.forEach { need(it, returns)?.join() }
}
