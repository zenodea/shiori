package shiori.app.library

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.io.TempDir
import shiori.core.Page
import java.io.IOException
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadManagerTest {
    @TempDir lateinit var root: Path
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterEach fun stop() = scope.cancel()

    private fun DownloadManager.awaitEnd(id: String) = runBlocking {
        withTimeout(10_000) { jobs.first { list -> list.none { it.id == id && it.isActive } }.first { it.id == id } }
    }

    @Test fun `downloads every missing chapter and reports completion`() {
        val library = DownloadLibrary(root)
        val manager = DownloadManager(TestEngine(), library, scope)
        val job = manager.enqueue(manga(), listOf(chapter(1), chapter(2)))!!
        assertEquals(setOf("m1-c1", "m1-c2"), job.queuedChapterIds)
        val end = manager.awaitEnd(job.id)
        assertEquals(DownloadStatus.COMPLETE, end.status)
        assertTrue(end.queuedChapterIds.isEmpty() && end.currentChapterId == null)
        assertEquals(2, end.chaptersDone)
        assertTrue(library.isSaved(manga(), chapter(1)) && library.isSaved(manga(), chapter(2)))
        assertNull(manager.enqueue(manga(), listOf(chapter(1))))
    }

    @Test fun `a failed page fails the job and leaves no half chapter`() {
        val library = DownloadLibrary(root)
        val manager = DownloadManager(TestEngine(failing = mutableSetOf("m1-c2")), library, scope)
        val end = manager.awaitEnd(manager.enqueue(manga(), listOf(chapter(1), chapter(2)))!!.id)
        assertEquals(DownloadStatus.FAILED, end.status)
        assertTrue(library.isSaved(manga(), chapter(1)))
        assertFalse(library.isSaved(manga(), chapter(2)))
    }

    @Test fun `cancelling stops the job and removes what was half written`() = runBlocking<Unit> {
        val library = DownloadLibrary(root)
        val started = CompletableDeferred<Unit>()
        val engine = object : TestEngine() {
            override suspend fun fetchPageImage(page: Page): ByteArray {
                started.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
        }
        val manager = DownloadManager(engine, library, scope)
        val job = manager.enqueue(manga(), listOf(chapter(1)))!!
        started.await()
        manager.cancelAndJoinManga(manga())
        assertEquals(DownloadStatus.CANCELLED, manager.jobs.value.single { it.id == job.id }.status)
        assertFalse(root.toFile().walk().any { it.isFile })
    }

    @Test fun `ensureSaved fails loudly`() = runBlocking<Unit> {
        val manager = DownloadManager(TestEngine(failing = mutableSetOf("m1-c1")), DownloadLibrary(root), scope)
        assertFailsWith<DownloadFailedException> { manager.ensureSaved(manga(), listOf(chapter(1))) }
    }

    @Test fun `saved chapters are read from disk while offline`() = runBlocking<Unit> {
        val library = DownloadLibrary(root).also { it.awaitLoaded() }
        library.save(manga(), chapter(1))
        val engine = TestEngine().also { it.online = false }
        val backed = LibraryBackedEngine(engine, library)

        assertEquals("Harbor", backed.details("m1").title)
        assertEquals(listOf("m1-c1"), backed.chapters("m1").map { it.id })
        val pages = backed.pages(manga(), chapter(1))
        assertContentEquals(jpeg, backed.fetchPageImage(pages.first()))
        assertFailsWith<IOException> { backed.pages("m1-c2") }
        assertFailsWith<IOException> { backed.fetchPageImage(Page(0, Path.of("/etc/hosts").toUri().toString())) }
    }
}
