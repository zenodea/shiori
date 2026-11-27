@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package shiori.app.ui.reader

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import org.jetbrains.skia.Image as SkiaImage

/** Where the reader gets its chapters and pages from. Chapters are in reading order (ascending). */
interface ReaderSource {
    val mangaTitle: String
    val chapters: List<ReaderChapter>
    suspend fun pageCount(chapterId: String): Int
    suspend fun loadPage(chapterId: String, index: Int): ByteArray
}

data class ReaderChapter(
    val id: String,
    val number: Double,
    val name: String,
    val saved: Boolean,
)

data class ReaderSettings(
    val twoPages: Boolean = false,
    val rightToLeft: Boolean = true,
)

/** "027" for whole numbers, "027.5" for split chapters. */
internal fun formatChapterNumber(number: Double): String {
    val whole = number.toLong()
    val wholeText = whole.toString().padStart(3, '0')
    if (number == whole.toDouble()) return wholeText
    val fraction = number.toBigDecimal().stripTrailingZeros().toPlainString().substringAfter('.', "")
    return if (fraction.isEmpty()) wholeText else "$wholeText.$fraction"
}

internal fun chapterLabel(chapter: ReaderChapter): String =
    chapter.name.ifBlank { "Chapter ${formatChapterNumber(chapter.number).trimStart('0').ifEmpty { "0" }}" }

internal sealed interface ChapterLoad {
    data object Loading : ChapterLoad
    data object Failed : ChapterLoad
    data class Ready(val pageCount: Int) : ChapterLoad
}

/** Decoded pages kept in memory, most recently used last. Decoding runs off the UI thread. */
internal class ReaderPageCache(private val source: ReaderSource, private val maxEntries: Int = 8) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val entries = LinkedHashMap<String, Deferred<ImageBitmap>>(16, 0.75f, true)

    fun peek(chapterId: String, index: Int): ImageBitmap? {
        val entry = synchronized(entries) { entries[key(chapterId, index)] } ?: return null
        if (!entry.isCompleted) return null
        return runCatching { entry.getCompleted() }.getOrNull()
    }

    suspend fun get(chapterId: String, index: Int): ImageBitmap = entry(chapterId, index).await()

    fun preload(chapterId: String, index: Int) {
        entry(chapterId, index)
    }

    fun close() = scope.cancel()

    private fun entry(chapterId: String, index: Int): Deferred<ImageBitmap> = synchronized(entries) {
        val key = key(chapterId, index)
        val existing = entries[key]
        // A failed load is dropped so Retry starts a fresh one.
        if (existing != null && !(existing.isCompleted && existing.getCompletionExceptionOrNull() != null)) {
            return@synchronized existing
        }
        val created = scope.async { decode(source.loadPage(chapterId, index)) }
        entries[key] = created
        val eldest = entries.entries.iterator()
        while (entries.size > maxEntries && eldest.hasNext()) {
            eldest.next()
            eldest.remove()
        }
        created
    }

    private fun decode(bytes: ByteArray): ImageBitmap {
        val image = SkiaImage.makeFromEncoded(bytes)
        try {
            return image.toComposeImageBitmap()
        } finally {
            image.close()
        }
    }

    private fun key(chapterId: String, index: Int) = "$chapterId\n$index"
}

/** Everything the reader remembers: which chapter, which page, and how to move between them. */
@Stable
class ReaderState internal constructor(
    val source: ReaderSource,
    initialChapterId: String,
    settings: ReaderSettings,
) {
    internal val cache = ReaderPageCache(source)

    var settings by mutableStateOf(settings)
        internal set
    var chapterId by mutableStateOf(
        source.chapters.firstOrNull { it.id == initialChapterId }?.id ?: source.chapters.firstOrNull()?.id ?: initialChapterId,
    )
        private set
    var pageIndex by mutableStateOf(0)
        private set
    internal var chapterLoad: ChapterLoad by mutableStateOf(ChapterLoad.Loading)
        private set
    internal var chapterAttempt by mutableStateOf(0)
        private set
    internal var menuOpen by mutableStateOf(false)
    internal var menuClosedAtMillis = 0L
    private var landOnLastPage = false

    val chapter: ReaderChapter? get() = source.chapters.firstOrNull { it.id == chapterId }
    val pageCount: Int? get() = (chapterLoad as? ChapterLoad.Ready)?.pageCount

    /** Zero-based pages on screen, in reading order: one page, or two when a spread is showing. */
    val shownPages: List<Int>
        get() {
            val count = pageCount ?: return emptyList()
            if (count <= 0) return emptyList()
            val index = pageIndex.coerceIn(0, count - 1)
            if (!settings.twoPages) return listOf(index)
            val start = spreadStart(index)
            return if (start == 0 || start + 1 >= count) listOf(start) else listOf(start, start + 1)
        }

    /** The first page stands alone, then pages pair up as 1-2, 3-4 and so on. */
    private fun spreadStart(index: Int): Int = when {
        !settings.twoPages || index <= 0 -> index.coerceAtLeast(0)
        index % 2 == 1 -> index
        else -> index - 1
    }

    fun openChapter(id: String) = openChapter(id, lastPage = false)

    private fun openChapter(id: String, lastPage: Boolean) {
        if (id == chapterId && chapterLoad is ChapterLoad.Ready) {
            goToPage(if (lastPage) Int.MAX_VALUE else 0)
            return
        }
        if (id == chapterId && chapterLoad is ChapterLoad.Failed) {
            // The chapter id does not change, so only a retry runs the load again.
            landOnLastPage = lastPage
            retryChapter()
            return
        }
        landOnLastPage = lastPage
        pageIndex = 0
        chapterLoad = ChapterLoad.Loading
        chapterId = id
    }

    fun retryChapter() {
        chapterLoad = ChapterLoad.Loading
        chapterAttempt++
    }

    internal suspend fun loadChapter() {
        val id = chapterId
        chapterLoad = ChapterLoad.Loading
        val loaded = try {
            ChapterLoad.Ready(source.pageCount(id).coerceAtLeast(0))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            ChapterLoad.Failed
        }
        if (loaded is ChapterLoad.Ready) {
            pageIndex = if (landOnLastPage) spreadStart((loaded.pageCount - 1).coerceAtLeast(0)) else 0
            landOnLastPage = false
        }
        chapterLoad = loaded
    }

    fun goToPage(index: Int) {
        val count = pageCount ?: return
        if (count <= 0) return
        pageIndex = spreadStart(index.coerceIn(0, count - 1))
    }

    fun nextPage() {
        val count = pageCount ?: return
        val last = shownPages.lastOrNull()
        if (last == null || last + 1 >= count) {
            neighbourChapter(1)?.let { openChapter(it.id, lastPage = false) }
        } else {
            pageIndex = last + 1
        }
    }

    fun previousPage() {
        if (pageCount == null) return
        val first = shownPages.firstOrNull()
        if (first == null || first <= 0) {
            neighbourChapter(-1)?.let { openChapter(it.id, lastPage = true) }
        } else {
            pageIndex = spreadStart(first - 1)
        }
    }

    private fun neighbourChapter(step: Int): ReaderChapter? {
        val position = source.chapters.indexOfFirst { it.id == chapterId }
        if (position < 0) return null
        return source.chapters.getOrNull(position + step)
    }

    /** Warms the cache for the two pages after the ones on screen. */
    internal fun preloadAhead() {
        val count = pageCount ?: return
        val last = shownPages.lastOrNull() ?: return
        for (index in last + 1..minOf(last + 2, count - 1)) cache.preload(chapterId, index)
    }

    /**
     * Reader shortcuts. Returns true when the key was used.
     * Arrows follow the reading direction; F toggles fullscreen; Esc leaves fullscreen, or closes.
     */
    fun handleKey(event: KeyEvent, fullscreen: Boolean, onToggleFullscreen: () -> Unit, onClose: () -> Unit): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (event.isMetaPressed || event.isCtrlPressed || event.isAltPressed) return false
        if (menuOpen) return false
        val rightToLeft = settings.rightToLeft
        when (event.key) {
            Key.DirectionLeft -> if (rightToLeft) nextPage() else previousPage()
            Key.DirectionRight -> if (rightToLeft) previousPage() else nextPage()
            Key.Spacebar, Key.PageDown -> nextPage()
            Key.PageUp -> previousPage()
            Key.MoveHome -> goToPage(0)
            Key.MoveEnd -> goToPage(Int.MAX_VALUE)
            Key.F -> onToggleFullscreen()
            Key.Escape -> when {
                // The same Esc press that closed the chapter menu must not also close the reader.
                System.currentTimeMillis() - menuClosedAtMillis < MENU_CLOSE_GUARD_MILLIS -> Unit
                fullscreen -> onToggleFullscreen()
                else -> onClose()
            }
            else -> return false
        }
        return true
    }

    internal fun close() = cache.close()

    internal companion object {
        const val MENU_CLOSE_GUARD_MILLIS = 200L
    }
}

/** Creates the reader state and frees its page cache when the caller leaves the screen. */
@Composable
fun rememberReaderState(source: ReaderSource, initialChapterId: String, settings: ReaderSettings): ReaderState {
    val state = remember(source, initialChapterId) { ReaderState(source, initialChapterId, settings) }
    state.settings = settings
    DisposableEffect(state) {
        onDispose { state.close() }
    }
    return state
}
