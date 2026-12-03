package shiori.android.kept

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import shiori.android.catalog.MangaCatalog
import shiori.android.catalog.MangaRef
import shiori.core.Chapter
import java.io.File
import java.time.Instant

/** What a manga had when it was last looked at. Ids as hashes: there can be thousands, and they are long. */
@Serializable
data class Baseline(val manga: MangaRef, val ids: Set<Int>, val numbers: Set<Double>)

/** A chapter that came after its manga joined the library. */
@Serializable
data class NewChapter(
    val manga: MangaRef,
    val chapterId: String,
    val name: String,
    val number: Double? = null,
    val scanlator: String? = null,
    val uploadedAt: Long? = null,
    val foundAt: Long,
    val seen: Boolean = false,
) {
    fun toChapter() = Chapter(chapterId, manga.id, number ?: -1.0, name, scanlator, uploadDate = uploadedAt?.let(Instant::ofEpochMilli))
}

/** [found] has the newest first. */
@Serializable
data class UpdatesState(val checkedAt: Long = 0, val baselines: List<Baseline> = emptyList(), val found: List<NewChapter> = emptyList()) {
    /** Only what belongs to the library. */
    fun inLibrary(kept: Kept?): List<NewChapter> {
        val library = kept?.manga.orEmpty().filter { it.inLibrary }.map { it.manga.identity() }.toSet()
        return found.filter { it.manga.identity() in library }
    }
}

data class Check(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val failed: Int = 0)

private fun MangaRef.identity() = Triple(sourceId, id, url)

/** New chapters of the manga in the library. Looked for only while the app is open. Safe to call from the UI thread. */
class Updates(
    path: File?,
    private val scope: CoroutineScope,
    private val shelf: Shelf,
    private val catalog: MangaCatalog,
    private val awaitIdle: suspend () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _state = MutableStateFlow(if (path == null) UpdatesState() else null)
    private val _check = MutableStateFlow(Check())
    private var job: Job? = null
    private var triedAt = 0L

    /** Null until it has been read. */
    val state: StateFlow<UpdatesState?> = _state.asStateFlow()
    val check: StateFlow<Check> = _check.asStateFlow()

    init {
        if (path != null) scope.launch(Dispatchers.IO.limitedParallelism(1)) {
            val file = JsonFile(path, UpdatesState.serializer(), UpdatesState())
            _state.value = file.read()
            _state.filterNotNull().drop(1).collect(file::write)
        }
    }

    /** Looks for new chapters unless that was done lately. */
    fun checkIfDue() = start(force = false)

    fun checkNow() = start(force = true)

    @Synchronized
    private fun start(force: Boolean) {
        if (job?.isActive == true) return
        job = scope.launch {
            val known = state.filterNotNull().first()
            val library = shelf.state.filterNotNull().first().manga.filter { it.inLibrary }.map { it.manga }
            // A clock that was set back makes everything due.
            fun longAgo(at: Long, pause: Long) = now() - at !in 0 until pause
            if (library.isEmpty() || !force && !(longAgo(known.checkedAt, EVERY_MS) && longAgo(triedAt, AGAIN_MS))) return@launch
            triedAt = now()
            try {
                check(library)
            } finally {
                _check.update { it.copy(running = false) }
            }
        }
    }

    private suspend fun check(library: List<MangaRef>) {
        _check.value = Check(running = true, total = library.size)
        var failed = 0
        // One after the other: sources allow few requests.
        library.forEachIndexed { index, manga ->
            awaitIdle()
            val listed = try {
                withTimeout(TIMEOUT_MS) { catalog.chapterList(manga.toManga()) }.takeIf { it.failure == null }?.listed
            } catch (_: TimeoutCancellationException) {
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (listed == null) failed++ else listed(manga, listed)
            _check.value = Check(running = true, index + 1, library.size, failed)
        }
        val kept = library.mapTo(HashSet()) { it.identity() }
        _state.update { state ->
            state?.copy(
                checkedAt = if (failed < library.size) now() else state.checkedAt,
                baselines = state.baselines.filter { it.manga.identity() in kept },
                found = state.found.filter { it.manga.identity() in kept && now() - it.foundAt < KEPT_MS }.take(MOST),
            )
        }
    }

    /** The source listed these. The first time nothing is new. [seen]: the user is looking at them. */
    fun listed(manga: MangaRef, chapters: List<Chapter>, seen: Boolean = false) {
        // A source that lists nothing for once would make everything new the next time.
        if (chapters.isEmpty()) return
        val ids = chapters.mapTo(HashSet()) { it.id.hashCode() }
        val numbers = chapters.mapNotNullTo(HashSet()) { it.known() }
        // Numbers that start again in every volume say nothing about what is new.
        val numbered = chapters.distinctBy { it.number to it.scanlator }.size == chapters.size
        _state.update { state ->
            if (state == null) return@update null
            val before = state.baselines.firstOrNull { it.manga.isSame(manga) }
            val after = Baseline(manga, ids + before?.ids.orEmpty(), numbers + before?.numbers.orEmpty())
            val fresh = if (before == null) emptyList() else chapters.filter { chapter ->
                chapter.id.hashCode() !in before.ids && !(numbered && chapter.known() in before.numbers)
            }
            // Several teams' versions of one chapter are one piece of news.
            val found = fresh.distinctBy { it.known().takeIf { numbered } ?: it.id }.map {
                NewChapter(manga, it.id, it.name, it.known(), it.scanlator, it.uploadDate?.toEpochMilli(), now(), seen)
            }
            if (found.isEmpty() && before?.ids == after.ids && before.numbers == after.numbers) state
            else state.copy(
                baselines = state.baselines.filterNot { it.manga.isSame(manga) } + after,
                found = found.sortedByDescending { it.number ?: 0.0 } + state.found,
            )
        }
    }

    fun seen(manga: MangaRef) = mark { it.manga.isSame(manga) }

    fun seenAll() = mark { true }

    private fun mark(which: (NewChapter) -> Boolean) = _state.update { state ->
        if (state == null || state.found.none { !it.seen && which(it) }) state
        else state.copy(found = state.found.map { if (which(it)) it.copy(seen = true) else it })
    }

    fun clear() = _state.update { it?.copy(found = emptyList()) }

    private fun Chapter.known() = number.takeIf { it.isFinite() && it >= 0 }

    private companion object {
        const val EVERY_MS = 3 * 60 * 60_000L
        const val AGAIN_MS = 10 * 60_000L
        const val TIMEOUT_MS = 30_000L
        const val KEPT_MS = 60L * 24 * 60 * 60_000
        const val MOST = 300
    }
}
