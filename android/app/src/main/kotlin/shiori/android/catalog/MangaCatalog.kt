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
import java.io.FileNotFoundException
import java.io.IOException

/** What the source lists, as it lists it. [failure] is set when it could not say and something is on the device. */
data class ChapterList(val listed: List<Chapter>, val failure: Throwable? = null)

/** What the source listed a while ago. [isFresh]: so recently that asking again is not worth it. */
class KnownChapters(val listed: List<Chapter>, val isFresh: Boolean)

/** One manga, its chapters and pages: from the source, or from the device when the source fails. */
class MangaCatalog(
    private val sources: SourcesFacade,
    private val downloads: DownloadsFacade,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Answer(val listed: List<Chapter>, val at: Long)

    // For going from a manga to its reader and back, not for keeping: it is gone with the process.
    private val answers = object : LinkedHashMap<Any, Answer>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<Any, Answer>) = size > MAX_ANSWERS
    }

    /** The source's last answer to [chapterList], when that is not long ago. */
    fun knownChapters(manga: Manga): KnownChapters? {
        val answer = synchronized(answers) { answers[manga.identity()] } ?: return null
        val age = now() - answer.at
        return if (age in 0 until KEPT_MS) KnownChapters(answer.listed, isFresh = age < FRESH_MS) else null
    }

    /** The saved copy of exactly this manga, after the first scan of the library. */
    suspend fun saved(manga: Manga): SavedManga? = downloads.library.first { it.loaded }.manga.firstOrNull { it.manga.isSame(manga) }

    suspend fun details(manga: Manga): Manga =
        orSaved({ sources.details(manga.id) }) { saved(manga)?.manga }

    /** The source's and the saved chapters, newest first. Throws when the source fails and nothing is saved. */
    suspend fun chapters(manga: Manga): List<Chapter> {
        val listed = chapterList(manga).listed
        return readingOrder(listed, saved(manga)?.chapters.orEmpty().map { it.chapter }).asReversed()
    }

    /** The source's answer, which can take long or never come: show [chaptersOf] meanwhile. Throws when the source fails and nothing is saved. */
    suspend fun chapterList(manga: Manga): ChapterList =
        try {
            val listed = sources.chapters(manga.id)
            synchronized(answers) { answers[manga.identity()] = Answer(listed, now()) }
            ChapterList(listed)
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

    private fun Manga.identity(): Any = Triple(sourceId, id, url)

    private companion object {
        const val MAX_ANSWERS = 8
        const val FRESH_MS = 2 * 60_000L
        const val KEPT_MS = 30 * 60_000L
    }
}

/** Source ids alone are not enough: the same id can belong to another source. */
fun Manga.isSame(other: Manga): Boolean = id == other.id && sourceId == other.sourceId && url == other.url

/** A sentence for the user. Never contains what they read. */
fun Throwable.forUser(): String {
    val known = generateSequence(this) { it.cause }.take(20).firstOrNull { it is EngineException || it is ExtensionNotTrustedException }
    return when (val it = known ?: this) {
        is EngineException -> it.error.forUser()
        is ExtensionNotTrustedException -> it.check.forUser()
        // The device's own files, not the network: a full or failing storage.
        is FileSystemException, is java.nio.file.FileSystemException, is FileNotFoundException ->
            "Shiori couldn’t read or write its files. Check the free space and try again."
        is IOException -> EngineError.NetworkUnavailable.forUser()
        else -> UNKNOWN
    }
}

/** The site's browser check, when that is what stands in the way. */
fun Throwable.browserCheck(): EngineError.CloudflareChallenge? =
    generateSequence(this) { it.cause }.take(20).firstNotNullOfOrNull { (it as? EngineException)?.error as? EngineError.CloudflareChallenge }

private const val UNKNOWN = "Something went wrong. Try again."

private fun TrustCheck.forUser(): String = when (this) {
    is TrustCheck.NeedsConfirmation, is TrustCheck.Trusted -> "Confirm that you trust this extension first."
    is TrustCheck.SignatureChanged ->
        "This extension is now signed by someone else, so Shiori refused it. If its author really changed the signature: " +
            recoverySteps().joinToString(" ")
    is TrustCheck.Rejected -> reason.ifBlank { "Shiori couldn’t verify this extension, so it was refused." }
}

/** How a user who knows that the change is genuine moves to the new signature; each step is a control in Sources. */
fun TrustCheck.SignatureChanged.recoverySteps(): List<String> = listOf(
    "1. If the extension is installed, open it under Extensions and choose Remove.",
    "2. Under Repositories, open the signature that starts with ${trustedFingerprint.take(8).chunked(4).joinToString(" ")} and choose " +
        "Stop trusting. Other extensions with that signature stop too, until you trust it again.",
    "3. Under Extensions, choose Install and check the new signature.",
)

fun EngineError.forUser(): String = when (this) {
    EngineError.NetworkUnavailable -> "Check your connection and try again."
    EngineError.RateLimited -> "The source wants a break. Try again in a moment."
    EngineError.ServerNotReady -> "Sources are still starting."
    is EngineError.CloudflareChallenge -> "The source asks for a browser check."
    is EngineError.IncompatibleExtension -> "This extension needs an update to work with Shiori."
    is EngineError.ExtensionFailed -> message.ifBlank { "The extension stopped working on this." }
    is EngineError.Other -> message.ifBlank { UNKNOWN }
}

/** "027", "10.5": the number column of chapter rows. Empty when the source gives none. */
fun Chapter.numberText(): String {
    if (!number.isFinite() || number < 0) return ""
    val whole = number.toLong()
    val text = whole.toString().padStart(3, '0')
    val fraction = number - whole
    return if (fraction < 1e-6) text else text + java.math.BigDecimal(fraction).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().drop(1)
}
