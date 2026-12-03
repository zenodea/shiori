package shiori.android.catalog

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import shiori.android.downloads.DownloadsFacade
import shiori.app.library.SavedManga
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck
import java.io.IOException

/** What the source lists, as it lists it. [failure] is set when it could not say and something is on the device. */
data class ChapterList(val listed: List<Chapter>, val failure: Throwable? = null)

/** One manga, its chapters and pages: from the source, or from the device when the source fails. */
class MangaCatalog(private val sources: SourcesFacade, private val downloads: DownloadsFacade) {
    /** The saved copy of exactly this manga, after the first scan of the library. */
    suspend fun saved(manga: Manga): SavedManga? = downloads.library.first { it.loaded }.manga.firstOrNull { it.manga.isSame(manga) }

    suspend fun details(manga: Manga): Manga =
        orSaved({ sources.details(manga.id) }) { saved(manga)?.manga }

    /** The source's and the saved chapters, newest first. Throws when the source fails and nothing is saved. */
    suspend fun chapters(manga: Manga): List<Chapter> {
        val listed = chapterList(manga).listed
        return readingOrder(listed, saved(manga)?.chapters.orEmpty().map { it.chapter }).asReversed()
    }

    /** Join with what is saved by [readingOrder]. Throws when the source fails and nothing is saved. */
    suspend fun chapterList(manga: Manga): ChapterList =
        try {
            ChapterList(sources.chapters(manga.id))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (saved(manga) == null) throw error
            ChapterList(emptyList(), error)
        }

    /** Saved pages are used whenever they exist, so nothing is fetched twice. */
    suspend fun pages(manga: Manga, chapter: Chapter): List<Page> =
        downloads.savedPages(manga, chapter) ?: sources.pages(chapter.id)

    suspend fun image(page: Page): ByteArray =
        if (page.imageUrl.startsWith("file:")) downloads.readSavedPage(page) else sources.fetchPageImage(page)

    private suspend fun <T> orSaved(load: suspend () -> T, saved: suspend () -> T?): T =
        try {
            load()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            saved() ?: throw error
        }
}

/** Source ids alone are not enough: the same id can belong to another source. */
fun Manga.isSame(other: Manga): Boolean = id == other.id && sourceId == other.sourceId && url == other.url

/** A sentence for the user. Never contains what they read. */
fun Throwable.forUser(): String = when (this) {
    is EngineException -> error.forUser()
    is ExtensionNotTrustedException -> when (val result = check) {
        is TrustCheck.NeedsConfirmation, is TrustCheck.Trusted -> "Confirm that you trust this extension first."
        is TrustCheck.SignatureChanged -> "This extension is signed by someone else than before, so Shiori refused it."
        is TrustCheck.Rejected -> result.reason
    }
    is IOException -> EngineError.NetworkUnavailable.forUser()
    else -> "Something went wrong. Try again."
}

fun EngineError.forUser(): String = when (this) {
    EngineError.NetworkUnavailable -> "Check your connection and try again."
    EngineError.RateLimited -> "The source wants a break. Try again in a moment."
    EngineError.ServerNotReady -> "Sources are still starting."
    is EngineError.CloudflareChallenge -> "The source asks for a browser check."
    is EngineError.IncompatibleExtension -> "This extension needs an update to work with Shiori."
    is EngineError.ExtensionFailed -> message
    is EngineError.Other -> message
}

/** "027", "10.5": the number column of chapter rows. Empty when the source gives none. */
fun Chapter.numberText(): String {
    if (!number.isFinite() || number < 0) return ""
    val whole = number.toLong()
    val text = whole.toString().padStart(3, '0')
    val fraction = number - whole
    return if (fraction < 1e-6) text else text + java.math.BigDecimal(fraction).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().drop(1)
}
