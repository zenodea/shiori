package shiori.android.downloads

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import shiori.android.catalog.browserCheck
import shiori.android.catalog.forUser
import shiori.android.catalog.isSame
import shiori.app.library.DownloadLibrary
import shiori.app.library.DownloadStatus
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.SourcesFacade
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** One manga in the queue. */
internal data class QueueEntry(
    val id: String,
    val manga: Manga,
    /** Chapters still to save, the one being saved included. */
    val pending: List<Chapter>,
    val total: Int,
    val done: Int = 0,
    /** Chapters the source could not deliver; a retry queues them again. */
    val failed: List<Chapter> = emptyList(),
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val error: String? = null,
    val currentChapterId: String? = null,
    val pagesDone: Int = 0,
    val pageCount: Int = 0,
    val waitingForSpace: Boolean = false,
    /** The chapters that count in [done]. */
    val saved: Set<String> = emptySet(),
    /** Set when the site's browser check ended it. */
    val browserCheck: EngineError.CloudflareChallenge? = null,
) {
    val isActive: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING
}

/** Whether downloads may use the network right now, and if not, what the user can be told. */
internal data class Gate(val open: Boolean, val reason: WaitReason? = null)

/**
 * The queue itself, without anything from Android: it saves chapters while [gate] is open and pauses
 * when it closes. Each source saves one chapter at a time, [PAGES_PER_SOURCE] pages at once, and at
 * most [MAX_SOURCES] sources run side by side.
 *
 * [entries] is the truth, changed under [lock] only; the coroutines follow it.
 */
internal class DownloadQueue(
    private val sources: SourcesFacade,
    private val library: DownloadLibrary,
    private val gate: StateFlow<Gate>,
    private val scope: CoroutineScope,
    initial: List<QueueEntry> = emptyList(),
    /** Throws [BadImageException] unless the bytes are a whole picture. */
    private val checkImage: (ByteArray) -> Unit,
    private val freeSpace: () -> Long,
    private val now: () -> Long,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private class Running(val entryId: String, val manga: Manga, val chapterId: String) {
        lateinit var job: Job
        var cancelled = false
    }

    private val lock = Any()
    private val lanes = HashSet<String>()
    private val running = HashMap<String, Running>()
    /** Source id to the time its rate limit ends. */
    private val pausedUntil = ConcurrentHashMap<String, Long>()
    private val slots = Semaphore(MAX_SOURCES)
    private val _entries = MutableStateFlow(initial)
    val entries: StateFlow<List<QueueEntry>> = _entries
    private val spaceFreed = MutableStateFlow(0)

    init {
        synchronized(lock) { startLanes() }
    }

    fun enqueue(manga: Manga, chapters: List<Chapter>) = synchronized(lock) {
        val missing = chapters.distinctBy { it.id }.filterNot { library.isSaved(manga, it) }
        val active = _entries.value.firstOrNull { it.isActive && it.manga.isSame(manga) }
        val added = if (active == null) missing else missing.filterNot { chapter -> active.pending.any { it.id == chapter.id } }
        when {
            added.isEmpty() -> Unit
            active != null -> change(active.id) { entry ->
                val ids = added.map { it.id }.toSet()
                val failed = entry.failed.filterNot { it.id in ids }
                entry.copy(pending = entry.pending + added, failed = failed, total = entry.done + failed.size + entry.pending.size + added.size)
            }
            else -> _entries.update { it + QueueEntry(UUID.randomUUID().toString(), manga, added, added.size) }
        }
        startLanes()
    }

    fun cancel(id: String) = synchronized(lock) {
        running.values.filter { it.entryId == id }.forEach(::stop)
        change(id) { if (it.isActive) it.ended(DownloadStatus.CANCELLED) else it }
    }

    fun cancelChapters(manga: Manga, chapterIds: Collection<String>) = synchronized(lock) {
        val ids = chapterIds.toSet()
        val entry = _entries.value.firstOrNull { it.isActive && it.manga.isSame(manga) } ?: return@synchronized
        running.values.filter { it.entryId == entry.id && it.chapterId in ids }.forEach(::stop)
        change(entry.id) {
            val pending = it.pending.filterNot { chapter -> chapter.id in ids }
            val next = it.copy(pending = pending, total = it.total - (it.pending.size - pending.size)).withoutCurrent(ids)
            when {
                pending.isNotEmpty() -> next
                next.done == 0 && next.failed.isEmpty() -> next.ended(DownloadStatus.CANCELLED)
                else -> next.finished()
            }
        }
    }

    fun retry(id: String) = synchronized(lock) {
        val entry = _entries.value.firstOrNull { it.id == id && !it.isActive } ?: return@synchronized
        val chapters = (entry.pending + entry.failed).filterNot { library.isSaved(entry.manga, it) }
        if (chapters.isEmpty()) return@synchronized
        if (_entries.value.any { it.isActive && it.manga.isSame(entry.manga) }) {
            _entries.update { list -> list - entry }
            enqueue(entry.manga, chapters)
        } else {
            change(id) {
                it.copy(
                    pending = chapters, failed = emptyList(), total = it.done + chapters.size,
                    status = DownloadStatus.QUEUED, error = null, browserCheck = null,
                )
            }
            startLanes()
        }
    }

    fun dismiss(id: String) = _entries.update { list -> list.filterNot { it.id == id && !it.isActive } }

    fun dismissFinished() = _entries.update { list -> list.filter { it.isActive } }

    /** Cancels this manga and returns once nothing of it is being written any more. */
    suspend fun cancelAndJoin(manga: Manga) {
        val jobs = synchronized(lock) {
            _entries.value.filter { it.isActive && it.manga.isSame(manga) }.forEach { cancel(it.id) }
            running.values.filter { it.manga.isSame(manga) }.map { it.job }
        }
        jobs.joinAll()
    }

    /** Call after something was deleted, so downloads waiting for space look again. */
    fun spaceMayBeFree() = spaceFreed.update { it + 1 }

    private fun stop(task: Running) {
        task.cancelled = true
        task.job.cancel()
    }

    // ---- the rest runs with the lock held, or in a lane ----

    private fun change(id: String, block: (QueueEntry) -> QueueEntry) =
        _entries.update { list -> list.map { if (it.id == id) block(it) else it } }

    private fun QueueEntry.ended(status: DownloadStatus, error: String? = null) =
        copy(status = status, error = error, waitingForSpace = false).withoutCurrent()

    private fun QueueEntry.withoutCurrent(ids: Set<String>? = null) =
        if (ids == null || currentChapterId in ids) copy(currentChapterId = null, pagesDone = 0, pageCount = 0, waitingForSpace = false) else this

    private fun QueueEntry.finished() =
        if (failed.isEmpty()) ended(DownloadStatus.COMPLETE) else ended(DownloadStatus.FAILED, error)

    private fun startLanes() {
        _entries.value.filter { it.isActive }.map { it.manga.sourceId }.distinct().filter(lanes::add)
            .forEach { sourceId -> scope.launch { runLane(sourceId) } }
    }

    private suspend fun runLane(sourceId: String) {
        library.awaitLoaded()
        var more = true
        while (more) {
            slots.withPermit {
                val task = synchronized(lock) { takeNext(sourceId).also { if (it == null) lanes.remove(sourceId) } }
                if (task == null) {
                    more = false
                } else {
                    task.job.join()
                    synchronized(lock) { running.remove(sourceId) }
                }
            }
        }
    }

    private fun takeNext(sourceId: String): Running? {
        val entry = _entries.value.firstOrNull { it.isActive && it.manga.sourceId == sourceId } ?: return null
        val chapter = entry.pending.first()
        val task = Running(entry.id, entry.manga, chapter.id)
        task.job = scope.launch(start = CoroutineStart.LAZY) { runChapter(task, entry.manga, chapter) }
        running[sourceId] = task
        change(entry.id) { it.copy(status = DownloadStatus.RUNNING, currentChapterId = chapter.id, pagesDone = 0, pageCount = 0) }
        task.job.start()
        return task
    }

    private suspend fun runChapter(task: Running, manga: Manga, chapter: Chapter) {
        val outcome = try {
            if (!library.isSaved(manga, chapter)) saveChapter(task, manga, chapter)
            // Before the chapter counts as done: after the last one, nothing keeps the process alive.
            saveCoverIfMissing(manga)
            null
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            IOException(cancelled)
        } catch (error: Exception) {
            error
        } catch (error: Throwable) {
            // Extensions fail with linkage errors too, and a page can be too big for memory.
            IllegalStateException(error)
        }
        synchronized(lock) {
            if (task.cancelled) return
            change(task.entryId) { entry ->
                val rest = entry.pending.filterNot { it.id == chapter.id }
                val next = when {
                    outcome == null -> entry.copy(pending = rest, done = entry.done + 1, saved = entry.saved + chapter.id)
                    // What stopped this chapter would stop the next ones too.
                    outcome is StopItemException -> return@change entry.ended(DownloadStatus.FAILED, outcome.sentence).copy(browserCheck = outcome.browserCheck)
                    else -> entry.copy(pending = rest, failed = entry.failed + chapter, error = outcome.sentence())
                }.withoutCurrent()
                if (rest.isEmpty()) next.finished() else next
            }
        }
    }

    private suspend fun saveChapter(task: Running, manga: Manga, chapter: Chapter) {
        requireSource(manga)
        val pages = retrying(manga) { sources.pages(chapter.id) }
        if (pages.isEmpty()) throw ChapterException("The source has no pages for this chapter.")
        var needed = RESERVED_SPACE
        while (true) {
            awaitSpace(task, needed)
            progress(task, 0, pages.size)
            var written = 0L
            try {
                writeChapter(task, manga, chapter, pages) { page ->
                    val bytes = retrying(manga) { sources.fetchPageImage(page).also(checkImage) }
                    if (freeSpace() - bytes.size < RESERVED_SPACE) throw NoSpaceException()
                    written += bytes.size
                    bytes
                }
                return
            } catch (_: NoSpaceException) {
                // More than the attempt used, so it does not start over only to run out again.
                needed = RESERVED_SPACE + maxOf(written * 2, RETRY_SPACE)
            }
        }
    }

    private suspend fun writeChapter(task: Running, manga: Manga, chapter: Chapter, pages: List<Page>, fetch: suspend (Page) -> ByteArray) {
        val writer = disk { library.openChapterWriter(manga, chapter) }
        try {
            val done = AtomicInteger()
            val permits = Semaphore(PAGES_PER_SOURCE)
            coroutineScope {
                pages.forEachIndexed { index, page ->
                    launch {
                        permits.withPermit {
                            val bytes = fetch(page)
                            disk { writer.writePage(index, bytes) }
                            progress(task, done.incrementAndGet(), pages.size)
                        }
                    }
                }
            }
            // Not cancellable: the move and the manga.json update belong together.
            withContext(NonCancellable) { disk { writer.commit(pages.size) } }
        } catch (error: Throwable) {
            withContext(NonCancellable + io) { writer.abort() }
            throw error
        }
    }

    private suspend fun <T> disk(block: () -> T): T = withContext(io) {
        try {
            block()
        } catch (error: IOException) {
            throw if (error.isDiskFull() || freeSpace() < RESERVED_SPACE) NoSpaceException() else DiskException(error)
        }
    }

    private suspend fun awaitSpace(task: Running, needed: Long) {
        if (withContext(io) { freeSpace() } >= needed) return
        setWaitingForSpace(task, true)
        do {
            val seen = spaceFreed.value
            withTimeoutOrNull(SPACE_POLL_MS) { spaceFreed.first { it != seen } }
        } while (withContext(io) { freeSpace() } < needed)
        setWaitingForSpace(task, false)
    }

    private fun setWaitingForSpace(task: Running, waiting: Boolean) = synchronized(lock) {
        if (!task.cancelled) change(task.entryId) { it.copy(waitingForSpace = waiting, pagesDone = 0) }
    }

    private fun progress(task: Running, done: Int, total: Int) = synchronized(lock) {
        if (!task.cancelled) change(task.entryId) { it.copy(pagesDone = if (done == 0) 0 else maxOf(it.pagesDone, done), pageCount = total) }
    }

    private suspend fun requireSource(manga: Manga) {
        withTimeoutOrNull(SOURCES_TIMEOUT_MS) { sources.installedSources.first { it != null } }
            ?: throw StopItemException(EngineError.ServerNotReady.forUser())
        // An update takes its sources away for a moment.
        withTimeoutOrNull(SOURCE_GRACE_MS) { sources.installedSources.first { list -> list.orEmpty().any { it.id == manga.sourceId } } }
            ?: throw StopItemException(SOURCE_GONE)
    }

    /** Runs [request] while the gate is open, again after failures that may pass. */
    private suspend fun <T> retrying(manga: Manga, request: suspend () -> T): T {
        var failures = 0
        var limited = 0
        while (true) {
            delay(pausedUntil.getOrDefault(manga.sourceId, 0L) - now())
            val error = try {
                return whileOpen { request() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                error
            }
            if (sources.installedSources.value.orEmpty().none { it.id == manga.sourceId }) requireSource(manga)
            val engine = error as? EngineException
            when {
                engine?.error is EngineError.RateLimited -> {
                    val wait = engine.retryAfter?.toMillis() ?: (RATE_LIMIT_MS shl limited)
                    if (wait > MAX_RATE_LIMIT_MS || ++limited > MAX_RATE_LIMITS) throw StopItemException(error.forUser())
                    pausedUntil.merge(manga.sourceId, now() + wait, ::maxOf)
                }
                error is ExtensionNotTrustedException || engine?.error is EngineError.CloudflareChallenge ||
                    engine?.error is EngineError.IncompatibleExtension -> throw StopItemException(error.forUser(), error.browserCheck())
                else -> {
                    // The whole source is out of reach, or only this page is no good?
                    val unreachable = error is IOException || engine?.error is EngineError.NetworkUnavailable || engine?.error is EngineError.ServerNotReady
                    val attempts = if (unreachable) NETWORK_ATTEMPTS else OTHER_ATTEMPTS
                    delay(RETRY_MS shl failures)
                    // Losing the network shows as a failed request first; that is not the source's fault.
                    if (gate.value.open && ++failures >= attempts) {
                        throw if (unreachable) StopItemException(error.forUser()) else error
                    }
                }
            }
        }
    }

    /** Stops [block] when the gate closes and starts it again when it opens. */
    private suspend fun <T> whileOpen(block: suspend () -> T): T {
        while (true) {
            gate.first { it.open }
            val result = supervisorScope {
                val closed = CompletableDeferred<Unit>()
                val work = async { withTimeout(REQUEST_TIMEOUT_MS) { block() } }
                val watcher = launch {
                    gate.first { !it.open }
                    closed.complete(Unit)
                    work.cancel()
                }
                try {
                    Result.success(work.await())
                } catch (cancelled: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    // A cancellation from inside the source, a timeout for example, is a failed request.
                    if (closed.isCompleted) null else throw IOException(cancelled)
                } finally {
                    watcher.cancel()
                    work.cancel()
                }
            }
            if (result != null) return result.getOrThrow()
        }
    }

    /** Best effort: a manga without a cover file is still usable. */
    private suspend fun saveCoverIfMissing(manga: Manga) {
        if (manga.coverUrl.isNullOrBlank() || library.hasCover(manga) || library.savedManga(manga) == null) return
        try {
            val bytes = withTimeoutOrNull(COVER_TIMEOUT_MS) { whileOpen { sources.fetchCover(manga).also(checkImage) } } ?: return
            withContext(io) { if (freeSpace() - bytes.size >= RESERVED_SPACE) library.saveCover(manga, bytes) }
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
        } catch (_: Exception) {
            // The next chapter tries again.
        }
    }

    private fun Exception.sentence(): String = when (this) {
        is ChapterException -> sentence
        is DiskException -> "Shiori could not write to the storage."
        is BadImageException -> "The source sent a page that is not a picture."
        else -> forUser()
    }

    private open class ChapterException(val sentence: String) : Exception(sentence)
    private class StopItemException(sentence: String, val browserCheck: EngineError.CloudflareChallenge? = null) : ChapterException(sentence)
    private class NoSpaceException : Exception()
    private class DiskException(cause: Throwable) : Exception(cause)

    companion object {
        const val PAGES_PER_SOURCE = 3
        const val MAX_SOURCES = 3

        /** Left alone for the system and the user's other apps. */
        const val RESERVED_SPACE = 100L * 1024 * 1024
        private const val RETRY_SPACE = 64L * 1024 * 1024
        private const val SPACE_POLL_MS = 30_000L
        private const val RETRY_MS = 2_000L
        private const val NETWORK_ATTEMPTS = 5
        private const val OTHER_ATTEMPTS = 3
        private const val RATE_LIMIT_MS = 15_000L
        private const val MAX_RATE_LIMITS = 5
        /** A source asking for a longer break than this fails the item; holding the phone awake for it would be wrong. */
        private const val MAX_RATE_LIMIT_MS = 15 * 60_000L
        private const val REQUEST_TIMEOUT_MS = 3 * 60_000L
        private const val COVER_TIMEOUT_MS = 30_000L
        private const val SOURCES_TIMEOUT_MS = 60_000L
        private const val SOURCE_GRACE_MS = 10_000L
        const val SOURCE_GONE = "The extension for this manga is not installed or not trusted. Check it in Settings, then try again."
    }
}

private fun IOException.isDiskFull(): Boolean = generateSequence<Throwable>(this) { it.cause }.any {
    val text = it.message.orEmpty()
    "No space left" in text || "ENOSPC" in text || "uota exceeded" in text
}
