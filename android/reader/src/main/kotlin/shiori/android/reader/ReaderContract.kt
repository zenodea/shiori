package shiori.android.reader

import androidx.compose.runtime.staticCompositionLocalOf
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
)

/** One page. [key] is opaque to the reader; give it back to [ReaderContent.loadImage]. */
data class ReaderPage(val key: String)

/** What the reader shows. The app implements it; the reader knows nothing about sources or files. */
interface ReaderContent {
    val mangaTitle: String

    /** In reading order, first chapter first. Null until loaded. */
    val chapters: StateFlow<List<ReaderChapter>?>

    /** Set when [chapters] could not be loaded; a sentence for the user. */
    val chaptersError: StateFlow<String?>

    /** Loads [chapters] again after an error. */
    fun retryChapters()

    /**
     * The chapter to open after this one, or before it; null at the ends. Not always the one beside
     * it in [chapters]: other scanlators' versions of the same number are skipped.
     */
    fun neighbour(chapterId: String, forward: Boolean): String? {
        val list = chapters.value ?: return null
        val index = list.indexOfFirst { it.id == chapterId }
        return if (index < 0) null else list.getOrNull(index + if (forward) 1 else -1)?.id
    }

    /** The pages of a chapter in reading order. Throws when they cannot be loaded. */
    suspend fun loadPages(chapterId: String): List<ReaderPage>

    /** The encoded image. Throws when it cannot be loaded. */
    suspend fun loadImage(page: ReaderPage): ByteArray

    /** Saves these chapters to the device. */
    fun download(chapterIds: List<String>)

    /** A sentence for the user about a failure of one of the calls above. */
    fun describe(error: Throwable): String
}

data class ReaderSettings(
    val rightToLeft: Boolean = true,
    /** Two pages side by side when the window is wider than tall or unfolded. */
    val twoPagesWhenWide: Boolean = true,
    val volumeKeys: Boolean = true,
    val keepScreenOn: Boolean = true,
    /** What the mark of a saved chapter means, for TalkBack. */
    val savedLabel: String = "On this phone",
)

/**
 * Volume keys reach the activity, not Compose. While the reader is showing it sets [handler],
 * which gets `true` for volume up and returns whether it used the key; it clears it on leave.
 */
class VolumeKeys {
    var handler: ((up: Boolean) -> Boolean)? = null
}

val LocalVolumeKeys = staticCompositionLocalOf { VolumeKeys() }
