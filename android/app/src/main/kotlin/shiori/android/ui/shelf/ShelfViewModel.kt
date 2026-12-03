package shiori.android.ui.shelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import shiori.android.catalog.MangaCatalog
import shiori.android.ui.manga.key
import shiori.core.Manga

/** How many chapters the source lists, for the manga selected on a wide window. */
internal class ShelfViewModel(private val catalog: MangaCatalog) : ViewModel() {
    private val _listed = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

    /** Chapter ids by manga key. Nothing while loading or offline. */
    val listed: StateFlow<Map<String, Set<String>>> = _listed.asStateFlow()
    private val asked = HashSet<String>()

    fun need(manga: Manga) {
        val key = manga.key()
        if (!asked.add(key)) return
        viewModelScope.launch {
            try {
                val list = catalog.chapterList(manga)
                if (list.failure == null) {
                    _listed.update { it + (key to list.chapters.mapTo(HashSet()) { chapter -> chapter.id }) }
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
    }
}
