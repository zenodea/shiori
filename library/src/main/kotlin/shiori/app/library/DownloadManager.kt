package shiori.app.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.MangaSourceEngine
import shiori.core.Page
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

enum class DownloadStatus { QUEUED, RUNNING, COMPLETE, CANCELLED, FAILED }

/** One row in the downloads list: every chapter queued for one manga. */
data class DownloadJob(
    val id: String,
    val manga: Manga,
    val status: DownloadStatus,
    val chapterTotal: Int,
    val chaptersDone: Int = 0,
    val currentChapterName: String? = null,
    /** Pages of the current chapter saved so far. */
    val currentPage: Int = 0,
    /** Pages in the current chapter, 0 until the page list has loaded. */
    val currentPageCount: Int = 0,
    val error: String? = null,
    /** The chapter being saved right now. */
    val currentChapterId: String? = null,
    /** Chapters of this job that have not started. */
    val queuedChapterIds: Set<String> = emptySet(),
) {
    val isActive: Boolean get() = status == DownloadStatus.QUEUED || status == DownloadStatus.RUNNING
}

/** Thrown by [DownloadManager.ensureSaved] when the chapters could not all be saved. */
class DownloadFailedException(message: String) : IOException(message)

/**
 * Session-only download queue. One manga job runs at a time; inside a chapter, pages are
 * fetched [PAGE_CONCURRENCY] at a time and each page is retried once.
 *
 * Pass the plain source engine here, not a [LibraryBackedEngine].
 */
class DownloadManager(
    private val engine: MangaSourceEngine,
    private val library: DownloadLibrary,
    private val scope: CoroutineScope,
    /** How to fetch a manga's cover; its coverUrl is never blank here. */
    private val fetchCover: suspend (Manga) -> ByteArray = { engine.fetchPageImage(Page(0, it.coverUrl!!)) },
) {
    private val lock = Any()
    private val runGate = Mutex()
    private val runners = HashMap<String, Job>()
    private val pending = HashMap<String, ArrayDeque<Chapter>>()
    // Jobs created by ensureSaved that nobody else has joined; guarded by lock.
    private val ensureOwned = HashSet<String>()
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    /**
     * Queues the chapters that are not saved yet. Chapters join the queued or running job of the
     * same manga when there is one. Returns that job, or null when every chapter is already saved.
     */
    fun enqueue(manga: Manga, chapters: List<Chapter>): DownloadJob? = enqueue(manga, chapters, forEnsure = false)

    private fun enqueue(manga: Manga, chapters: List<Chapter>, forEnsure: Boolean): DownloadJob? {
        synchronized(lock) {
            val missing = chapters.distinctBy { it.id }.filterNot { library.isSaved(manga, it) }
            if (missing.isEmpty()) return null
            val existing = _jobs.value.firstOrNull { it.isActive && it.manga.isSameMangaAs(manga) }
            val queue = existing?.let { pending[it.id] }
            if (existing != null && queue != null) {
                // Someone else wants this job now: ensureSaved may no longer cancel it.
                ensureOwned.remove(existing.id)
                val queuedIds = queue.mapTo(HashSet()) { it.id }
                val added = missing.filterNot { it.id in queuedIds || it.id == currentChapterIds[existing.id] }
                queue.addAll(added)
                updateJob(existing.id) {
                    it.copy(
                        chapterTotal = it.chapterTotal + added.size,
                        queuedChapterIds = it.queuedChapterIds + added.map { chapter -> chapter.id },
                    )
                }
                return _jobs.value.first { it.id == existing.id }
            }
            val id = UUID.randomUUID().toString()
            val job = DownloadJob(
                id, manga, DownloadStatus.QUEUED, chapterTotal = missing.size,
                queuedChapterIds = missing.mapTo(LinkedHashSet()) { it.id },
            )
            pending[id] = ArrayDeque(missing)
            if (forEnsure) ensureOwned.add(id)
            _jobs.update { it + job }
            val runner = scope.launch(start = CoroutineStart.LAZY) { runJob(id, manga) }
            runners[id] = runner
            // Runs however the coroutine ends, also when it is cancelled before it first runs.
            runner.invokeOnCompletion { cause ->
                synchronized(lock) {
                    pending.remove(id)
                    currentChapterIds.remove(id)
                    runners.remove(id)
                    ensureOwned.remove(id)
                    updateJob(id) {
                        when {
                            !it.isActive -> it
                            cause == null || cause is CancellationException ->
                                it.copy(status = DownloadStatus.CANCELLED, error = null)
                            else -> it.copy(status = DownloadStatus.FAILED, error = cause?.message ?: "The download failed.")
                        }
                    }
                }
            }
            runner.start()
            return job
        }
    }

    /** Stops a queued or running job. Chapters already finished stay saved. */
    fun cancel(jobId: String) {
        synchronized(lock) { runners[jobId] }?.cancel()
    }

    /** Removes a finished, cancelled or failed job from [jobs]. Active jobs are left alone. */
    fun dismiss(jobId: String) {
        synchronized(lock) {
            val job = _jobs.value.firstOrNull { it.id == jobId } ?: return
            if (job.isActive) return
            _jobs.update { jobs -> jobs.filterNot { it.id == jobId } }
        }
    }

    /** Removes every job that is no longer queued or running. */
    fun dismissFinished() {
        synchronized(lock) { _jobs.update { jobs -> jobs.filter { it.isActive } } }
    }

    suspend fun cancelAllAndJoin() {
        val current = synchronized(lock) { runners.values.toList() }
        current.forEach(Job::cancel)
        current.joinAll()
    }

    /**
     * Cancels every queued or running job of this manga and suspends until each has fully
     * finished, including a chapter commit that was already under way.
     */
    suspend fun cancelAndJoinManga(mangaId: String) = cancelAndJoin { it.id == mangaId }

    /** Like the id-only [cancelAndJoinManga], but only for this exact manga (id, sourceId, url). */
    suspend fun cancelAndJoinManga(manga: Manga) = cancelAndJoin { it.isSameMangaAs(manga) }

    private suspend fun cancelAndJoin(matches: (Manga) -> Boolean) {
        // A job stays in runners until its coroutine has completed.
        val current = synchronized(lock) { _jobs.value.filter { matches(it.manga) }.mapNotNull { runners[it.id] } }
        current.forEach(Job::cancel)
        current.joinAll()
    }

    /**
     * Downloads the chapters that are missing and returns once all of [chapters] are on disk.
     * The work shows up in [jobs] like any other download and joins a job already running for
     * the manga. It returns as soon as the requested chapters are saved, even when that job has
     * more to do. Throws [DownloadFailedException] when the job fails or is cancelled and some
     * requested chapters are still missing. Cancelling the caller cancels the job only when this
     * call created it and nothing else has joined it since.
     */
    suspend fun ensureSaved(
        manga: Manga,
        chapters: List<Chapter>,
        onProgress: (DownloadJob) -> Unit = {},
    ) {
        library.awaitLoaded()
        fun allSaved(): Boolean = chapters.all { library.isSaved(manga, it) }
        // Chapters can be mid-download in a job that completes before ours is queued, so loop.
        repeat(3) {
            val job = enqueue(manga, chapters, forEnsure = true) ?: return
            val last = try {
                // The library state changes whenever a chapter is committed.
                combine(jobs, library.state) { list, _ -> list.firstOrNull { it.id == job.id } }
                    .onEach { if (it != null) onProgress(it) }
                    .first { it == null || !it.isActive || allSaved() }
            } catch (cancelled: CancellationException) {
                if (synchronized(lock) { job.id in ensureOwned }) cancel(job.id)
                throw cancelled
            }
            if (allSaved()) return
            when (last?.status) {
                DownloadStatus.FAILED -> throw DownloadFailedException(last.error ?: "The download failed.")
                DownloadStatus.CANCELLED -> throw DownloadFailedException("The download was cancelled.")
                else -> Unit
            }
        }
        if (!allSaved()) throw DownloadFailedException("Some chapters could not be saved.")
    }

    // Chapter each job is downloading right now; guarded by lock.
    private val currentChapterIds = HashMap<String, String>()

    private suspend fun runJob(jobId: String, manga: Manga) {
        try {
            runGate.withLock {
                library.awaitLoaded()
                synchronized(lock) { updateJob(jobId) { it.copy(status = DownloadStatus.RUNNING) } }
                while (true) {
                    val chapter = synchronized(lock) {
                        currentChapterIds.remove(jobId)
                        val next = pending[jobId]?.removeFirstOrNull()
                        if (next == null) {
                            pending.remove(jobId)
                            updateJob(jobId) {
                                it.copy(
                                    status = DownloadStatus.COMPLETE,
                                    chaptersDone = it.chapterTotal,
                                    currentChapterName = null,
                                    currentChapterId = null,
                                    error = null,
                                )
                            }
                        } else {
                            currentChapterIds[jobId] = next.id
                            updateJob(jobId) {
                                it.copy(
                                    currentChapterName = next.name,
                                    currentChapterId = next.id,
                                    queuedChapterIds = it.queuedChapterIds - next.id,
                                    currentPage = 0,
                                    currentPageCount = 0,
                                )
                            }
                        }
                        next
                    } ?: break
                    if (!library.isSaved(manga, chapter)) {
                        downloadChapter(manga, chapter) { done, total ->
                            updateJob(jobId) { it.copy(currentPage = maxOf(it.currentPage, done), currentPageCount = total) }
                        }
                    }
                    updateJob(jobId) { it.copy(chaptersDone = it.chaptersDone + 1) }
                    saveCoverIfMissing(manga)
                }
            }
        } catch (cancelled: CancellationException) {
            finish(jobId) { it.copy(status = DownloadStatus.CANCELLED, error = null) }
            throw cancelled
        } catch (error: Throwable) {
            finish(jobId) { it.copy(status = DownloadStatus.FAILED, error = error.message ?: "The download failed.") }
        }
        // The rest of the bookkeeping is in the completion handler set up in enqueue.
    }

    private fun finish(jobId: String, transform: (DownloadJob) -> DownloadJob) {
        synchronized(lock) {
            pending.remove(jobId)
            currentChapterIds.remove(jobId)
            updateJob(jobId) { if (it.isActive) transform(it) else it }
        }
    }

    private suspend fun downloadChapter(manga: Manga, chapter: Chapter, onPage: (done: Int, total: Int) -> Unit) {
        val pages = failOnForeignCancellation { engine.pages(chapter.id) }
        if (pages.isEmpty()) throw IOException("${chapter.name} has no pages.")
        onPage(0, pages.size)
        val writer = withContext(Dispatchers.IO) { library.openChapterWriter(manga, chapter) }
        try {
            val done = AtomicInteger()
            val permits = Semaphore(PAGE_CONCURRENCY)
            coroutineScope {
                pages.forEachIndexed { index, page ->
                    launch {
                        permits.withPermit {
                            val bytes = fetchWithRetry(page)
                            if (bytes.isEmpty()) throw IOException("Page ${index + 1} of ${chapter.name} is empty.")
                            withContext(Dispatchers.IO) { writer.writePage(index, bytes) }
                            onPage(done.incrementAndGet(), pages.size)
                        }
                    }
                }
            }
            // Not cancellable: the move and the manga.json update must happen together.
            withContext(NonCancellable + Dispatchers.IO) { writer.commit(pages.size) }
        } catch (error: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { writer.abort() }
            throw error
        }
    }

    private suspend fun fetchWithRetry(page: Page): ByteArray =
        try {
            failOnForeignCancellation { engine.fetchPageImage(page) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            delay(RETRY_DELAY_MS)
            failOnForeignCancellation { engine.fetchPageImage(page) }
        }

    /**
     * Runs [block]. A CancellationException that is not this coroutine's own cancellation (a
     * timeout inside the engine, for example) becomes an IOException, so it fails the chapter
     * instead of ending the page's coroutine quietly.
     */
    private suspend fun <T> failOnForeignCancellation(block: suspend () -> T): T {
        currentCoroutineContext().ensureActive()
        try {
            return block()
        } catch (cancelled: CancellationException) {
            currentCoroutineContext().ensureActive()
            throw IOException(cancelled.message ?: "The request was cancelled.", cancelled)
        }
    }

    private suspend fun saveCoverIfMissing(manga: Manga) {
        if (manga.coverUrl.isNullOrBlank()) return
        if (library.hasCover(manga) || library.savedManga(manga) == null) return
        try {
            val bytes = fetchCover(manga)
            withContext(Dispatchers.IO) { library.saveCover(manga, bytes) }
        } catch (_: CancellationException) {
            // Ours: stop. Someone else's (a timeout in the engine): same as any failed cover.
            currentCoroutineContext().ensureActive()
        } catch (_: Exception) {
            // Best effort: a manga without a cover file is still usable.
        }
    }

    private fun updateJob(jobId: String, transform: (DownloadJob) -> DownloadJob) {
        _jobs.update { jobs -> jobs.map { job -> if (job.id == jobId) transform(job) else job } }
    }

    companion object {
        const val PAGE_CONCURRENCY = 3
        private const val RETRY_DELAY_MS = 800L
    }
}
