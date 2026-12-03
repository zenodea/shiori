package shiori.android.kept

import android.util.AtomicFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import shiori.android.catalog.MangaRef
import shiori.android.catalog.isSame
import shiori.android.catalog.neighbour
import shiori.android.catalog.toRef
import shiori.android.downloads.DownloadItem
import shiori.android.downloads.DownloadsFacade
import shiori.app.library.LibraryState
import shiori.app.library.SavedManga
import shiori.core.Chapter
import shiori.core.Manga
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

/** Where reading stopped. Pages count from 0. */
@Serializable
data class ReadingPlace(
    val chapterId: String,
    val name: String,
    /** Null when the source gives none. */
    val number: Double? = null,
    /** The highest chapter number known; null when there are none. */
    val lastNumber: Double? = null,
    /** Position among the chapters, for manga without numbers. */
    val index: Int = 0,
    val total: Int = 1,
    val page: Int = 0,
    val pages: Int = 1,
    /** The last page of the last chapter the source lists. */
    val finished: Boolean = false,
    val at: Long = 0,
) {
    /** Through the whole manga, 0..1. */
    val fraction: Float
        get() {
            val inChapter = (page + 1f) / pages.coerceAtLeast(1)
            val through = if (number != null && lastNumber != null && lastNumber >= 1) {
                ((number - 1).coerceAtLeast(0.0) + inChapter) / maxOf(lastNumber, number)
            } else {
                (index + inChapter.toDouble()) / total.coerceAtLeast(1)
            }
            return through.toFloat().coerceIn(0f, 1f)
        }

    /** "Chapter 12 of 42", or the chapter's name. */
    val chapterText: String
        get() = when {
            number == null -> name
            lastNumber != null && lastNumber > number -> "Chapter ${number.plain()} of ${lastNumber.plain()}"
            else -> "Chapter ${number.plain()}"
        }

    val pageText: String get() = "Page ${page + 1} of $pages"

    /** Where to go on; null to start with the first chapter. [chapters] is null while not known, and [complete] once the source answered. */
    fun resume(chapters: List<Chapter>?, complete: Boolean): ReadFrom? = when {
        finished -> chapters?.neighbour(chapterId, forward = true)?.let { ReadFrom(it.id, 0) }
        complete && chapters != null && chapters.none { it.id == chapterId } -> null
        else -> ReadFrom(chapterId, page)
    }
}

data class ReadFrom(val chapterId: String, val page: Int)

private fun Double.plain(): String = java.math.BigDecimal(this).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

@Serializable
data class KeptManga(
    val manga: MangaRef,
    val inLibrary: Boolean = false,
    /** How many chapters there are in all; null until the source has said. */
    val chapters: Int? = null,
    val place: ReadingPlace? = null,
)

/** In the order they were added. */
@Serializable
data class Kept(val manga: List<KeptManga> = emptyList()) {
    operator fun get(ref: MangaRef): KeptManga? = manga.firstOrNull { it.manga.isSame(ref) }
}

private fun MangaRef.isSame(other: MangaRef) = id == other.id && sourceId == other.sourceId && url == other.url

/** The user's library and where they stopped reading. Stays on this device. Safe to call from the UI thread. */
class Shelf private constructor(private val file: AtomicFile?, private val path: File?, scope: CoroutineScope?) {
    /** Only in memory. */
    constructor() : this(null, null, null)
    constructor(path: File, scope: CoroutineScope) : this(AtomicFile(path), path, scope)

    // One at a time, in the order they were asked for.
    private val worker = scope?.let { CoroutineScope(it.coroutineContext + Dispatchers.IO.limitedParallelism(1)) }
    private val _state = MutableStateFlow(if (file == null) Kept() else null)

    /** Null until it has been read. */
    val state: StateFlow<Kept?> = _state.asStateFlow()

    init {
        worker?.launch { _state.value = load() }
        worker?.launch { _state.filterNotNull().drop(1).collect(::write) }
    }

    fun add(manga: MangaRef) = change(manga) { it.copy(manga = manga, inLibrary = true) }

    /** Where reading stopped stays. */
    fun remove(manga: MangaRef) = change(manga) { it.copy(inLibrary = false) }

    fun read(manga: MangaRef, place: ReadingPlace) = change(manga) {
        val known = listOfNotNull(it.place?.lastNumber, place.lastNumber).maxOrNull()
        it.copy(place = place.copy(lastNumber = known))
    }

    fun forget(manga: MangaRef) = change(manga) { it.copy(place = null) }

    /** Only for what is in the library. */
    fun counted(manga: MangaRef, chapters: Int) = change(manga) { if (it.inLibrary) it.copy(chapters = chapters) else it }

    /** Whatever is downloaded belongs to the library. Does not return. */
    suspend fun follow(downloads: DownloadsFacade) {
        combine(downloads.library, downloads.items, _state.filterNotNull()) { library, items, kept ->
            (library.manga.map { it.manga } + items.filter { it.isActive }.map { it.manga })
                .map { it.toRef() }.filter { kept[it]?.inLibrary != true }.distinctBy { Triple(it.id, it.sourceId, it.url) }
        }.collect { missing -> missing.forEach(::add) }
    }

    private fun change(manga: MangaRef, change: (KeptManga) -> KeptManga) {
        val all = { kept: Kept ->
            val known = kept[manga]
            val next = change(known ?: KeptManga(manga)).takeIf { it.inLibrary || it.place != null }
            when {
                next == known -> kept
                next == null -> Kept(kept.manga - known!!)
                // Added now, so it goes to the end.
                known == null || next.inLibrary && !known.inLibrary -> Kept(kept.manga - listOfNotNull(known).toSet() + next)
                else -> Kept(kept.manga.map { if (it === known) next else it })
            }
        }
        if (worker == null) _state.update { all(it ?: Kept()) } else worker.launch { _state.update { all(it ?: Kept()) } }
    }

    private fun load(): Kept = try {
        json.decodeFromString<Kept>(file!!.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        Kept()
    } catch (_: IOException) {
        keepAside()
    } catch (_: IllegalArgumentException) { // SerializationException is one.
        keepAside()
    }

    /** [write] replaces the file, so one that cannot be read moves away first. */
    private fun keepAside(): Kept {
        path!!.renameTo(File("$path.bad"))
        return Kept()
    }

    private fun write(kept: Kept) {
        var stream: FileOutputStream? = null
        try {
            stream = file!!.startWrite()
            stream.write(json.encodeToString(kept).encodeToByteArray())
            file.finishWrite(stream)
        } catch (_: IOException) {
            // The next change writes everything again.
            file!!.failWrite(stream)
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** One manga of the library as its screens show it. */
data class LibraryEntry(
    val manga: Manga,
    val saved: SavedManga?,
    val download: DownloadItem?,
    /** How many chapters there are in all; null while not known. */
    val total: Int?,
    val place: ReadingPlace?,
) {
    val savedCount: Int get() = saved?.chapters?.size ?: 0
    val allSaved: Boolean get() = total != null && savedCount > 0 && savedCount >= total
}

/** What was added and what is on the device, by title. Null until both are known. */
fun libraryEntries(kept: Kept?, library: LibraryState, items: List<DownloadItem>): List<LibraryEntry>? {
    if (kept == null || !library.loaded) return null
    val active = items.filter { it.isActive }
    val known = library.manga.map { it.manga } + kept.manga.filter { it.inLibrary }.map { it.manga.toManga() } + active.map { it.manga }
    return known.distinctBy { Triple(it.id, it.sourceId, it.url) }.map { manga ->
        val stored = kept[manga.toRef()]
        LibraryEntry(
            manga, library.manga.firstOrNull { it.manga.isSame(manga) }, active.firstOrNull { it.manga.isSame(manga) },
            stored?.chapters, stored?.place,
        )
    }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.manga.title })
}
