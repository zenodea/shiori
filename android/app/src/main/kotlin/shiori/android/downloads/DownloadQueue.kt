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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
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
import java.util.concurrent.atomic.AtomicLong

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
    /** Free space the chapter at the front needs: more than the attempt that ran out of it used. */
    val spaceNeeded: Long = 0,
    /** The source's cover cannot be used, so it is not fetched again for every chapter. */
    val coverRefused: Boolean = false,
    /** How long this item may still wait for rate limits. */
    val pauseLeft: Long = DownloadQueue.MAX_PAUSE_MS,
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
    /** Throws [BadImageException] or [TooLargeImageException] unless the bytes are a picture to keep. */
    private val checkImage: (ByteArray) -> Unit,
    private val marks: CheckMarks,
    private val freeSpace: () -> Long,
    private val now: () -> Long,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private class Running(val entryId: String, val manga: Manga, val chapterId: String, val slot: Slot) {
        lateinit var job: Job
        var cancelled = false
    }

    /** A source's place among the [MAX_SOURCES]. Given up while the source can only wait, so others go on. */
    private class Slot(private val slots: Semaphore) {
        private val mutex = Mutex()
        private var held = false

        suspend fun hold() = mutex.withLock {
            if (!held) {
                slots.acquire()
                held = true
            }
        }

        suspend fun release() = mutex.withLock {
            if (held) slots.release()
            held = false
        }
    }

    private val lock = Any()
    private val lanes = HashSet<String>()
    private val running = HashMap<String, Running>()
    /** Manga being deleted; nothing of them starts meanwhile. */
    private val stopped = ArrayList<Manga>()
    /** Source id to the time its rate limit ends. */
    private val pausedUntil = ConcurrentHashMap<String, Long>()
    private val slots = Semaphore(MAX_SOURCES)
    private val _entries = MutableStateFlow(initial)
    val entries: StateFlow<List<QueueEntry>> = _entries
    private val spaceFreed = MutableStateFlow(0)
    private val checking = Mutex()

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
        if (chapters.isEmpty()) {
            // Saved meanwhile by another item.
            change(id) {
                val ids = (it.pending + it.failed).map { chapter -> chapter.id }
                it.copy(pending = emptyList(), failed = emptyList(), done = it.total, saved = it.saved + ids, browserCheck = null).ended(DownloadStatus.COMPLETE)
            }
        } else if (_entries.value.any { it.isActive && it.manga.isSame(entry.manga) }) {
            _entries.update { list -> list - entry }
            enqueue(entry.manga, chapters)
        } else {
            change(id) {
                it.copy(
                    pending = chapters, failed = emptyList(), total = it.done + chapters.size,
                    status = DownloadStatus.QUEUED, error = null, browserCheck = null, coverRefused = false, pauseLeft = MAX_PAUSE_MS,
                )
            }
            startLanes()
        }
    }

    fun dismiss(id: String) = _entries.update { list -> list.filterNot { it.id == id && !it.isActive } }

    fun dismissFinished() = _entries.update { list -> list.filter { it.isActive } }

    /** Cancels this manga and runs [block] while nothing of it is being written. What is queued meanwhile starts afterwards. */
    suspend fun whileStopped(manga: Manga, block: suspend () -> Unit) {
        val jobs = synchronized(lock) {
            stopped += manga
            _entries.value.filter { it.isActive && it.manga.isSame(manga) }.forEach { cancel(it.id) }
            running.values.filter { it.manga.isSame(manga) }.map { it.job }
        }
        try {
            jobs.joinAll()
            block()
        } finally {
            synchronized(lock) {
                stopped -= manga
                startLanes()
            }
        }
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
        if (ids != null && currentChapterId !in ids) {
            this
        } else {
            copy(currentChapterId = null, pagesDone = 0, pageCount = 0, waitingForSpace = false, spaceNeeded = 0)
        }

    private fun QueueEntry.finished() =
        if (failed.isEmpty()) ended(DownloadStatus.COMPLETE) else ended(DownloadStatus.FAILED, error)

    private fun startLanes() {
        _entries.value.filter { it.isActive }.map { it.manga.sourceId }.distinct().filter(lanes::add)
            .forEach { sourceId -> scope.launch { runLane(sourceId) } }
    }

    private suspend fun runLane(sourceId: String) {
        library.awaitLoaded()
        val slot = Slot(slots)
        while (true) {
            slot.hold()
            val task = synchronized(lock) { takeNext(sourceId, slot).also { if (it == null) lanes.remove(sourceId) } }
            task?.job?.join()
            slot.release()
            if (task == null) return
            synchronized(lock) { running.remove(sourceId) }
        }
    }

    private fun takeNext(sourceId: String, slot: Slot): Running? {
        val entry = _entries.value.firstOrNull { entry ->
            entry.isActive && entry.manga.sourceId == sourceId && stopped.none { it.isSame(entry.manga) }
        } ?: return null
        val chapter = entry.pending.first()
        val task = Running(entry.id, entry.manga, chapter.id, slot)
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
            saveCoverIfMissing(task, manga)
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
        marks.clear(markOwner(manga, chapter))
        synchronized(lock) {
            if (task.cancelled) return
            change(task.entryId) { entry ->
                val rest = entry.pending.filterNot { it.id == chapter.id }
                val next = when {
                    outcome == null -> entry.copy(
                        pending = rest, done = entry.done + 1, saved = entry.saved + chapter.id,
                        pauseLeft = minOf(entry.pauseLeft + PAUSE_PER_CHAPTER_MS, MAX_PAUSE_MS),
                    )
                    // What stopped this chapter would stop the next ones too.
                    outcome is StopItemException -> return@change entry.ended(DownloadStatus.FAILED, outcome.sentence).copy(browserCheck = outcome.browserCheck)
                    else -> entry.copy(pending = rest, failed = entry.failed + chapter, error = outcome.sentence())
                }.withoutCurrent()
                if (rest.isEmpty()) next.finished() else next
            }
        }
    }

    private suspend fun saveChapter(task: Running, manga: Manga, chapter: Chapter) {
        val owner = markOwner(manga, chapter)
        if (withContext(io) { marks.isBlocked(owner) }) throw ChapterException(CLOSED_APP)
        val pages = Pages(chapter)
        while (true) {
            awaitSpace(task)
            requireSource(manga)
            val count = retrying(task, manga) { pages.current() }.size
            progress(task, 0, count)
            val written = AtomicLong()
            try {
                writeChapter(task, manga, chapter, count) { index ->
                    val bytes = retrying(task, manga, pages::renew, { check(owner, "$index", it) }) {
                        sources.fetchPageImage(pages.current()[index])
                    }
                    if (freeSpace() - bytes.size < RESERVED_SPACE) throw NoSpaceException()
                    written.addAndGet(bytes.size.toLong())
                    bytes
                }
                return
            } catch (_: NoSpaceException) {
                // More than the attempt used, so it does not start over only to run out again, also in the next process.
                synchronized(lock) {
                    val needed = RESERVED_SPACE + maxOf(written.get() * 2, RETRY_SPACE)
                    if (!task.cancelled) change(task.entryId) { it.copy(spaceNeeded = needed) }
                }
            }
        }
    }

    /** The pages of one chapter. Their addresses may expire, so they are asked for again after a wait or a refusal. */
    private inner class Pages(private val chapter: Chapter) {
        private val mutex = Mutex()
        private var list = emptyList<Page>()
        private var listedAt: Long? = null
        private var renewed = false

        suspend fun current(): List<Page> = mutex.withLock {
            if (listedAt.let { it == null || now() - it > PAGES_AGE_MS }) {
                val fresh = sources.pages(chapter.id)
                if (fresh.isEmpty()) throw ChapterException("The source has no pages for this chapter.")
                if (list.isNotEmpty() && fresh.size != list.size) throw ChapterException("The chapter changed while it was being saved.")
                list = fresh
                listedAt = now()
            }
            list
        }

        /** False when that was done for this chapter before. */
        suspend fun renew(): Boolean = mutex.withLock {
            if (renewed) return@withLock false
            renewed = true
            listedAt = null
            true
        }
    }

    /** One picture at a time, and marked, so one that kills the process does so twice at most. */
    private suspend fun check(owner: String, picture: String, bytes: ByteArray) = withContext(io) {
        checking.withLock {
            marks.begin(owner, picture)
            try {
                checkImage(bytes)
            } finally {
                marks.end(owner, picture)
            }
        }
    }

    private fun markOwner(manga: Manga, chapter: Chapter?) = listOfNotNull(manga.sourceId, manga.id, chapter?.id).joinToString("\n")

    private suspend fun writeChapter(task: Running, manga: Manga, chapter: Chapter, pages: Int, fetch: suspend (Int) -> ByteArray) {
        val writer = disk { library.openChapterWriter(manga, chapter) }
        try {
            val done = AtomicInteger()
            val permits = Semaphore(PAGES_PER_SOURCE)
            coroutineScope {
                repeat(pages) { index ->
                    launch {
                        permits.withPermit {
                            val bytes = fetch(index)
                            disk { writer.writePage(index, bytes) }
                            progress(task, done.incrementAndGet(), pages)
                        }
                    }
                }
            }
            // Not cancellable: the move and the manga.json update belong together.
            withContext(NonCancellable) { disk { writer.commit(pages) } }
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

    private suspend fun awaitSpace(task: Running) {
        val needed = maxOf(RESERVED_SPACE, entry(task)?.spaceNeeded ?: 0)
        if (withContext(io) { freeSpace() } >= needed) return
        setWaitingForSpace(task, true)
        task.slot.release()
        do {
            val seen = spaceFreed.value
            withTimeoutOrNull(SPACE_POLL_MS) { spaceFreed.first { it != seen } }
        } while (withContext(io) { freeSpace() } < needed)
        task.slot.hold()
        setWaitingForSpace(task, false)
    }

    private fun entry(task: Running) = _entries.value.firstOrNull { it.id == task.entryId }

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

    /**
     * Runs [request] while the gate is open, and [check] on what it gives; again after failures that may pass.
     * [renew] is asked for another try before a failure that is not the network's counts.
     */
    private suspend fun <T> retrying(
        task: Running,
        manga: Manga,
        renew: suspend () -> Boolean = { false },
        check: suspend (T) -> Unit = {},
        request: suspend () -> T,
    ): T {
        var failures = 0
        var limited = 0
        while (true) {
            while (true) {
                val pause = pausedUntil.getOrDefault(manga.sourceId, 0L) - now()
                if (pause <= 0) break
                if (pause > SHORT_PAUSE_MS) task.slot.release()
                delay(pause)
            }
            task.slot.hold()
            val error = try {
                return whileOpen { request() }.also { check(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                error
            }
            if (sources.installedSources.value.orEmpty().none { it.id == manga.sourceId }) requireSource(manga)
            val engine = error as? EngineException
            when {
                error is ChapterException || error is TooLargeImageException -> throw error
                engine?.error is EngineError.RateLimited -> {
                    val wait = engine.retryAfter?.toMillis() ?: (RATE_LIMIT_MS shl limited)
                    if (++limited > MAX_RATE_LIMITS || !pause(task, manga, wait)) throw StopItemException(error.forUser())
                }
                error is ExtensionNotTrustedException || engine?.error is EngineError.CloudflareChallenge ||
                    engine?.error is EngineError.IncompatibleExtension -> throw StopItemException(error.forUser(), error.browserCheck())
                else -> {
                    // The whole source is out of reach, or only this page is no good?
                    val unreachable = error.isUnreachable()
                    val attempts = if (unreachable) NETWORK_ATTEMPTS else OTHER_ATTEMPTS
                    delay(RETRY_MS shl failures)
                    // Losing the network shows as a failed request first; that is not the source's fault.
                    if (gate.value.open && (unreachable || !renew()) && ++failures >= attempts) {
                        throw if (unreachable) StopItemException(error.forUser()) else error
                    }
                }
            }
        }
    }

    private fun Throwable.isUnreachable(): Boolean {
        val engine = (this as? EngineException)?.error
        return this is IOException || engine is EngineError.NetworkUnavailable || engine is EngineError.ServerNotReady
    }

    /** Pauses the source; false when its item has waited enough. Waiting keeps the phone awake, so it has to lead somewhere. */
    private fun pause(task: Running, manga: Manga, wait: Long): Boolean = synchronized(lock) {
        val until = now() + wait
        val longer = until - maxOf(now(), pausedUntil.getOrDefault(manga.sourceId, 0L))
        val left = entry(task)?.pauseLeft ?: return false
        if (longer > left) return false
        if (longer > 0) {
            pausedUntil[manga.sourceId] = until
            change(task.entryId) { it.copy(pauseLeft = left - longer) }
        }
        true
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
    private suspend fun saveCoverIfMissing(task: Running, manga: Manga) {
        if (manga.coverUrl.isNullOrBlank() || library.hasCover(manga) || library.savedManga(manga) == null) return
        if (entry(task)?.coverRefused != false) return
        val owner = markOwner(manga, chapter = null)
        val refused = try {
            if (withContext(io) { marks.isBlocked(owner) }) {
                true
            } else {
                val bytes = withTimeoutOrNull(COVER_TIMEOUT_MS) { whileOpen { sources.fetchCover(manga) } } ?: return
                check(owner, "cover", bytes)
                withContext(io) {
                    val room = freeSpace() - bytes.size >= RESERVED_SPACE
                    if (room) library.saveCover(manga, bytes)
                    room && !library.hasCover(manga)
                }
            }
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            false
        } catch (error: Throwable) {
            // Saved chapters must not fail for it. The next one tries again when that can help.
            !error.isUnreachable() && (error as? EngineException)?.error !is EngineError.RateLimited
        }
        if (refused) synchronized(lock) { if (!task.cancelled) change(task.entryId) { it.copy(coverRefused = true) } }
    }

    private fun Exception.sentence(): String = when (this) {
        is ChapterException -> sentence
        is DiskException -> "Shiori could not write to the storage."
        is BadImageException -> "The source sent a page that is not a picture."
        is TooLargeImageException -> "The source sent a picture that is too large to open."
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
        /** An item that has to wait longer for rate limits fails; every saved chapter earns some more. */
        const val MAX_PAUSE_MS = 15 * 60_000L
        private const val PAUSE_PER_CHAPTER_MS = 2 * 60_000L
        private const val SHORT_PAUSE_MS = 5_000L
        private const val PAGES_AGE_MS = 5 * 60_000L
        private const val REQUEST_TIMEOUT_MS = 3 * 60_000L
        private const val COVER_TIMEOUT_MS = 30_000L
        private const val SOURCES_TIMEOUT_MS = 60_000L
        private const val SOURCE_GRACE_MS = 10_000L
        const val CLOSED_APP = "A page of this chapter closed Shiori twice, so the chapter was left out."
        const val SOURCE_GONE = "The extension for this manga is not installed or not trusted. Check it in Settings, then try again."
    }
}

private fun IOException.isDiskFull(): Boolean = generateSequence<Throwable>(this) { it.cause }.any {
    val text = it.message.orEmpty()
    "No space left" in text || "ENOSPC" in text || "uota exceeded" in text
}
