package shiori.android.ui.manga

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import shiori.android.catalog.isSame
import shiori.android.catalog.numberText
import shiori.android.downloads.DownloadItem
import shiori.android.downloads.WaitReason
import shiori.android.reader.ChapterState
import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Source

/** A chapter as its row shows it. */
@Immutable
data class ChapterRow(
    val chapter: Chapter,
    val number: String,
    /** Set when the same number appears more than once, to tell the rows apart. */
    val scanlator: String?,
) {
    val id: String get() = chapter.id

    /** For TalkBack: "chapter 31", or the name when there is no number. */
    val spoken: String get() = if (number.isEmpty()) chapter.name else "chapter ${number.trimStart('0').ifEmpty { "0" }.let { if (it.startsWith('.')) "0$it" else it }}"
}

internal fun chapterRows(chapters: List<Chapter>): List<ChapterRow> {
    val unique = chapters.distinctBy { it.id }
    val counts = unique.filter { it.number >= 0 }.groupingBy { it.number }.eachCount()
    return unique.map { chapter ->
        ChapterRow(chapter, chapter.numberText(), chapter.scanlator?.takeIf { it.isNotBlank() && (counts[chapter.number] ?: 0) > 1 })
    }
}

/** The same answers as `chapterState`, for long lists: one lookup per chapter instead of a search. */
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

/** Which chapters are ticked. [order] is the list as it is shown. */
@Stable
class ChapterSelection(active: Boolean = false, ids: Set<String> = emptySet()) {
    var active by mutableStateOf(active)
        private set
    var ids by mutableStateOf(ids)
        private set
    private var anchor: String? = null

    fun start(id: String? = null) {
        active = true
        anchor = id
        ids = setOfNotNull(id)
    }

    fun toggle(id: String) {
        anchor = id
        ids = if (id in ids) ids - id else ids + id
    }

    /** Ticks everything between the last ticked row and this one. */
    fun extendTo(id: String, order: List<String>) {
        val from = order.indexOf(anchor)
        val to = order.indexOf(id)
        if (to < 0) return
        ids = if (from < 0) ids + id else ids + order.subList(minOf(from, to), maxOf(from, to) + 1)
        anchor = id
    }

    fun all(order: List<String>) {
        ids = order.toSet()
    }

    fun none() {
        ids = emptySet()
    }

    fun stop() {
        active = false
        anchor = null
        ids = emptySet()
    }

    companion object {
        private const val MAX_SAVED = 64 * 1024

        /** A very long selection is not worth the risk of an oversized saved state. */
        val Saver: Saver<ChapterSelection, Any> = Saver(
            save = { selection ->
                val ids = ArrayList(selection.ids)
                if (selection.active && ids.sumOf { it.length } <= MAX_SAVED) ids else null
            },
            restore = { saved -> ChapterSelection(active = true, ids = (saved as List<*>).filterIsInstance<String>().toSet()) },
        )
    }
}

/** "Aki Mori · Hoshi Scans" */
internal fun metaLine(manga: Manga, sources: List<Source>?): String =
    listOfNotNull(manga.author?.takeIf { it.isNotBlank() }, sources?.firstOrNull { it.id == manga.sourceId }?.name).joinToString(" · ")

internal fun chapterCount(count: Int): String = if (count == 1) "1 chapter" else "$count chapters"

internal fun WaitReason.text(): String = when (this) {
    WaitReason.WIFI -> "Waiting for Wi-Fi"
    WaitReason.NETWORK -> "Waiting for a connection"
    WaitReason.STORAGE -> "Waiting for free space"
}

/** Identifies a manga in lists and saved state; the id alone can repeat across sources. */
internal fun Manga.key(): String = "$sourceId\n$id\n$url"
