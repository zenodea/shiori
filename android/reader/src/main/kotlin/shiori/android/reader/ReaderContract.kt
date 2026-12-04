package shiori.android.reader

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Whether a chapter is on the device. */
sealed interface ChapterState {
    data object Saved : ChapterState
    data object Queued : ChapterState
    data class Downloading(val percent: Int) : ChapterState
    data object Missing : ChapterState
}

data class ReaderChapter(
    val id: String,
    /** As shown, e.g. "027" or "10.5". */
    val number: String,
    val title: String,
    val state: ChapterState,
    /** Who translated it. Shown when the same number is listed more than once. */
    val scanlator: String? = null,
)

/**
 * What helps after a failure, in place of trying again. [run] is called on the main thread in a
 * scope that outlives the screen; when it returns true, the reader tries again.
 */
class ReaderAction(val label: String, val run: suspend () -> Boolean)

/** One page. [key] is opaque to the reader; give it back to [ReaderContent.loadImage]. */
data class ReaderPage(val key: String)

/** What the reader shows. The app implements it; the reader knows nothing about sources or files. */
interface ReaderContent {
    val mangaTitle: String

    /**
     * In reading order, first chapter first. Null until loaded. Can be only the saved chapters when
     * the rest failed to load: then the chapter asked for may be missing, and [chaptersError] says why.
     */
    val chapters: StateFlow<List<ReaderChapter>?>

    /** Set when [chapters] could not be loaded; a sentence for the user. */
    val chaptersError: StateFlow<String?>

    /** Set together with [chaptersError] when something other than trying again helps. */
    val chaptersAction: StateFlow<ReaderAction?> get() = NoAction

    /** Loads [chapters] again after an error. */
    fun retryChapters()

    /** Grows whenever the network comes back: the reader then asks again for what it could not load. */
    val networkReturns: StateFlow<Int> get() = NoReturns

    /**
     * The chapter to open after this one, or before it; null at the ends. Not always the one beside
     * it in [chapters]: other scanlators' versions of the same number are skipped.
     */
    fun neighbour(chapterId: String, forward: Boolean): String? {
        val list = chapters.value ?: return null
        val index = list.indexOfFirst { it.id == chapterId }
        return if (index < 0) null else list.getOrNull(index + if (forward) 1 else -1)?.id
    }

    /** The reader shows this chapter now. [loadPages] is also called ahead of that. */
    fun opened(chapterId: String) {}

    /** These [pages] of [count], from 0, are on screen. Not for the pages a chapter opens with. */
    fun at(chapterId: String, pages: IntRange, count: Int) {}

    /** The pages of a chapter in reading order. Throws when they cannot be loaded. */
    suspend fun loadPages(chapterId: String): List<ReaderPage>

    /** The encoded image. Throws when it cannot be loaded. */
    suspend fun loadImage(page: ReaderPage): ByteArray

    /** Saves these chapters to the device. */
    fun download(chapterIds: List<String>)

    /** A sentence for the user about a failure of one of the calls above. */
    fun describe(error: Throwable): String

    /** What helps after a failure of [loadPages] or [loadImage]; null to offer another try. */
    fun actionFor(error: Throwable): ReaderAction? = null
}

private val NoReturns = MutableStateFlow(0)
private val NoAction = MutableStateFlow<ReaderAction?>(null)

data class ReaderSettings(
    val rightToLeft: Boolean = true,
    /** Two pages side by side when the window is wider than tall or unfolded. */
    val twoPagesWhenWide: Boolean = true,
    val volumeKeys: Boolean = true,
    val keepScreenOn: Boolean = true,
    /** Cuts the empty borders off pages. */
    val trimMargins: Boolean = false,
    /** What the mark of a saved chapter means, for TalkBack. */
    val savedLabel: String = "On this phone",
    /** One long strip that scrolls down, instead of pages that turn. */
    val strip: Boolean = false,
    val stripGaps: Boolean = false,
    /** Otherwise the strip is no wider than a phone on a wide screen. */
    val stripFullWidth: Boolean = false,
)

/**
 * Volume keys reach the activity, not Compose. While the reader is showing it sets [handler],
 * which gets `true` for volume up and returns whether it used the key; it clears it on leave.
 */
class VolumeKeys {
    var handler: ((up: Boolean) -> Boolean)? = null
}

val LocalVolumeKeys = staticCompositionLocalOf { VolumeKeys() }
