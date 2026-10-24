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
