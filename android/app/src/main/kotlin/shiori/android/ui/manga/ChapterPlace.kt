package shiori.android.ui.manga

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.Saver

/**
 * Keeps the chapter at the top of the list there when rows are added above it. The list does that
 * itself for a row, but not while its first item is the heading, and after process death it only
 * knows how many rows there were above, which may not be back yet.
 */
internal class ChapterPlace(private val list: LazyListState, private var wanted: Pair<String, Int>? = null) {
    private var shown: List<ChapterRow>? = null

    /** Call with the rows before they are laid out; [before] items are above them, [complete] when no more will come. */
    fun keep(rows: List<ChapterRow>, before: Int, complete: Boolean) {
        val previous = shown
        shown = rows
        if (previous === rows && wanted == null) return
        if (list.isScrollInProgress) {
            wanted = null
            return
        }
        val (id, offset) = wanted ?: top().takeIf { previous != null && list.firstVisibleItemIndex == 1 } ?: return
        val index = rows.indexOfFirst { it.id == id }
        if (index >= 0) list.requestScrollToItem(before + index, -offset)
        if (index >= 0 || complete) wanted = null
    }

    /** The first row on screen and where it is; null while the list is not scrolled. */
    private fun top(): Pair<String, Int>? {
        if (list.firstVisibleItemIndex == 0 || (list.firstVisibleItemIndex == 1 && list.firstVisibleItemScrollOffset == 0)) return null
        return list.layoutInfo.visibleItemsInfo.firstOrNull { it.contentType == "row" }?.let { (it.key as String) to it.offset }
    }

    companion object {
        fun saver(list: LazyListState): Saver<ChapterPlace, Any> = Saver(
            save = { place -> (place.wanted ?: place.top())?.let { (id, offset) -> arrayListOf(id, offset) } },
            restore = { saved -> (saved as List<*>).let { ChapterPlace(list, (it[0] as String) to (it[1] as Int)) } },
        )
    }
}
