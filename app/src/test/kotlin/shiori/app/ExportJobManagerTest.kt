package shiori.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import shiori.core.Chapter
import shiori.core.ExportRequest
import shiori.core.ExportResult
import shiori.core.ExportRoute
import shiori.core.Exporter
import shiori.core.KindlePresets
import shiori.core.Manga
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExportJobManagerTest {
    @Test
    fun limitsConcurrentExportsAndQueuesTheRest() = runBlocking {
        val releaseExports = CompletableDeferred<Unit>()
        val started = Channel<String>(Channel.UNLIMITED)
        val activeCount = AtomicInteger()
        val peakActiveCount = AtomicInteger()
        val exporter = object : Exporter {
            override suspend fun export(request: ExportRequest, progress: (shiori.core.ExportProgress) -> Unit): ExportResult {
                val active = activeCount.incrementAndGet()
                peakActiveCount.updateAndGet { maxOf(it, active) }
                started.send(request.manga.id)
                try {
                    releaseExports.await()
                    return ExportResult(emptyList())
                } finally {
                    activeCount.decrementAndGet()
                }
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = ExportJobManager(scope, exporter)
        try {
            val jobs = listOf("manga-1", "manga-2", "manga-3").map { id -> manager.enqueue(request(id)) }
            val startedIds = setOf(withTimeout(5_000) { started.receive() }, withTimeout(5_000) { started.receive() })

            assertEquals(2, startedIds.size)
            assertTrue(startedIds.all { id -> jobs.any { it.mangaId == id } })
            val queuedSnapshot = withTimeout(5_000) {
                manager.jobs.first { current ->
                    current.count { it.status == shiori.app.ui.ExportUiStatus.RUNNING } == 2 &&
                        current.count { it.status == shiori.app.ui.ExportUiStatus.QUEUED } == 1
                }
            }
            val queuedMangaId = queuedSnapshot.single { it.status == shiori.app.ui.ExportUiStatus.QUEUED }.mangaId
            assertFalse(queuedMangaId in startedIds)
            assertEquals(2, peakActiveCount.get())

            releaseExports.complete(Unit)
            val completed = withTimeout(5_000) {
                manager.jobs.first { current -> current.all { it.status == shiori.app.ui.ExportUiStatus.COMPLETE } }
            }
            assertTrue(completed.all { it.outputDirectory == Path.of("/tmp/shiori-export-tests").toString() })
            assertFalse(completed.any { it.status == shiori.app.ui.ExportUiStatus.RUNNING || it.status == shiori.app.ui.ExportUiStatus.QUEUED })
            manager.dismiss(jobs.first().id)
            assertTrue(manager.jobs.value.none { it.id == jobs.first().id })
        } finally {
            releaseExports.complete(Unit)
            manager.cancelAllAndJoin()
            scope.cancel()
        }
    }

    @Test
    fun `retry keeps original snapshot row identity order and concurrency gate`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val started = Channel<ExportRequest>(Channel.UNLIMITED)
        val attempts = AtomicInteger()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val manager = ExportJobManager(scope, object : Exporter {
            override suspend fun export(request: ExportRequest, progress: (shiori.core.ExportProgress) -> Unit): ExportResult {
                started.send(request)
                if (request.manga.id == "failed" && attempts.incrementAndGet() == 1) error("Source unavailable")
                gate.await()
                return ExportResult(emptyList())
            }
        }, maxConcurrent = 1)
        try {
            val mutableChapters = request("failed").chapters.toMutableList()
            val original = request("failed").copy(chapters = mutableChapters, appearance = shiori.core.ExportAppearance(title = "Original title"), manga = request("failed").manga.copy(coverUrl = "https://example.test/cover.jpg"))
            val failed = manager.enqueue(original)
            withTimeout(5_000) { started.receive() }
            withTimeout(5_000) { manager.jobs.first { it.first().status == shiori.app.ui.ExportUiStatus.FAILED } }
            mutableChapters.clear()
            assertFalse(manager.retry(failed.id, "Install Calibre"))
            assertEquals("Install Calibre", manager.jobs.value.first().error)
            val blocking = manager.enqueue(request("blocking"))
            withTimeout(5_000) { started.receive() }
            assertTrue(manager.retry(failed.id))
            assertFalse(manager.retry(failed.id), "Repeated click must not enqueue again")
            assertEquals(listOf(failed.id, blocking.id), manager.jobs.value.map { it.id })
            assertEquals(shiori.app.ui.ExportUiStatus.QUEUED, manager.jobs.value.first().status)
            assertEquals(1, attempts.get(), "Retry waits for the same semaphore")
            gate.complete(Unit)
            val retry = withTimeout(5_000) { started.receive() }
            assertEquals("Original title", retry.bookTitle)
            assertEquals(1, retry.chapters.size)
            withTimeout(5_000) { manager.jobs.first { it.all { job -> job.status == shiori.app.ui.ExportUiStatus.COMPLETE } } }
            assertEquals("https://example.test/cover.jpg", manager.jobs.value.first().coverUrl)
            assertEquals(listOf(failed.id, blocking.id), manager.jobs.value.map { it.id })
            assertFalse(manager.retry(failed.id))
            manager.dismiss(failed.id)
            assertEquals(null, manager.requestForRetry(failed.id))
        } finally { gate.complete(Unit); manager.cancelAllAndJoin(); scope.cancel() }
    }

    @Test
    fun `different retries wait behind an active preflight without dropping or duplicating requests`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val attempts = java.util.concurrent.ConcurrentHashMap<String, AtomicInteger>()
        val manager = ExportJobManager(scope, object : Exporter {
            override suspend fun export(request: ExportRequest, progress: (shiori.core.ExportProgress) -> Unit): ExportResult {
                if (attempts.computeIfAbsent(request.manga.id) { AtomicInteger() }.incrementAndGet() == 1) error("First attempt failed")
                return ExportResult(emptyList())
            }
        })
        val activeProbe = Mutex(locked = true)
        val waiting = Channel<String>(Channel.UNLIMITED)
        val probes = AtomicInteger()
        val preflight: suspend (ExportRequest) -> String? = { request ->
            probes.incrementAndGet()
            waiting.send(request.manga.id)
            activeProbe.withLock { null }
        }
        try {
            val first = manager.enqueue(request("first"))
            val second = manager.enqueue(request("second"))
            withTimeout(5_000) { manager.jobs.first { it.all { job -> job.status == shiori.app.ui.ExportUiStatus.FAILED } } }
            manager.retryAfterPreflight(first.id, preflight)
            manager.retryAfterPreflight(second.id, preflight)
            manager.retryAfterPreflight(first.id, preflight)
            assertEquals(setOf("first", "second"), setOf(withTimeout(5_000) { waiting.receive() }, withTimeout(5_000) { waiting.receive() }))
            assertEquals(2, probes.get(), "Repeated click shares its job's pending preflight")
            assertTrue(attempts.values.all { it.get() == 1 })
            activeProbe.unlock()
            withTimeout(5_000) { manager.jobs.first { it.all { job -> job.status == shiori.app.ui.ExportUiStatus.COMPLETE } } }
            assertTrue(attempts.values.all { it.get() == 2 })
        } finally { manager.cancelAllAndJoin(); scope.cancel() }
    }

    private fun request(mangaId: String) = ExportRequest(
        manga = Manga(
            id = mangaId,
            sourceId = "test-source",
            title = mangaId,
            url = "https://example.test/$mangaId",
        ),
        chapters = listOf(Chapter("$mangaId-chapter", mangaId, 1.0, "Chapter 1")),
        route = ExportRoute.SEND_TO_KINDLE,
        chaptersPerFile = 1,
        outputDirectory = Path.of("/tmp/shiori-export-tests"),
        kindleModel = KindlePresets.default,
    )
}
