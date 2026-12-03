package shiori.android.downloads

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import shiori.android.catalog.forUser
import shiori.android.fake.Demo
import shiori.android.fake.FakeSources
import shiori.app.library.DownloadLibrary
import shiori.app.library.DownloadStatus
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck
import java.io.IOException
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class) // For AtomicFile.
@OptIn(ExperimentalCoroutinesApi::class)
class DownloadQueueTest {
    @get:Rule val folder = TemporaryFolder()

    /** Three pages per chapter; [fetch] decides what a page request does. */
    private class TestSources(private val base: FakeSources = FakeSources()) : SourcesFacade by base {
        override val installedSources = base.installedSources
        var fetch: suspend (chapterId: String, page: Int) -> ByteArray = { _, _ -> IMAGE }
        var requests = 0
        var running = 0
        var mostRunning = 0
        val openChapters = LinkedHashSet<String>()
        var pageList: suspend (String) -> Int = { 3 }

        override suspend fun pages(chapterId: String): List<Page> {
            openChapters += chapterId
            return List(pageList(chapterId)) { Page(it, "$chapterId#$it") }
        }

        override suspend fun fetchPageImage(page: Page): ByteArray {
            requests++
            running++
            mostRunning = maxOf(mostRunning, running)
            try {
                return fetch(page.imageUrl.substringBefore('#'), page.index)
            } finally {
                running--
            }
        }

        override suspend fun fetchCover(manga: Manga): ByteArray = IMAGE
    }

    private class Rig(val queue: DownloadQueue, val sources: TestSources, val library: DownloadLibrary, val gate: MutableStateFlow<Gate>) {
        var space = Long.MAX_VALUE
        fun entry(manga: Manga = Demo.harbor) = queue.entries.value.last { it.manga == manga }
        fun saved(manga: Manga = Demo.harbor) = library.savedChapterIds(manga)
    }

    private fun queueTest(
        initial: List<QueueEntry> = emptyList(),
        sources: TestSources = TestSources(),
        open: Boolean = true,
        block: suspend TestScope.(Rig) -> Unit,
    ) = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        val library = DownloadLibrary(folder.root.toPath().resolve("library"), ownsRoot = true)
        runBlocking { library.awaitLoaded() }
        val gate = MutableStateFlow(Gate(open))
        lateinit var rig: Rig
        val queue = DownloadQueue(
            sources, library, gate, scope, initial,
            checkImage = { if (!it.contentEquals(IMAGE)) throw BadImageException() },
            freeSpace = { rig.space },
            now = { testScheduler.currentTime },
            io = dispatcher,
        )
        rig = Rig(queue, sources, library, gate)
        try {
            block(rig)
        } finally {
            scope.cancel()
            runCurrent()
            assertNoLeftovers(library)
        }
    }

    /** Whatever happened: every listed chapter is whole, and nothing else is on disk. */
    private fun assertNoLeftovers(library: DownloadLibrary) {
        val listed = library.state.value.manga.flatMap { manga -> manga.chapters.map { manga.folder.resolve(it.folderName).toFile() } }
        listed.forEach { dir -> assertTrue(dir.listFiles()!!.size == 3 && dir.listFiles()!!.all { it.readBytes().contentEquals(IMAGE) }) }
        val onDisk = library.root.toFile().listFiles().orEmpty().flatMap { manga -> manga.listFiles().orEmpty().filter { it.isDirectory } }
        assertEquals(listed.toSet(), onDisk.toSet())
    }

    private fun chapters(vararg numbers: Int, manga: Manga = Demo.harbor): List<Chapter> =
        numbers.map { number -> Demo.chapters(manga).first { it.number == number.toDouble() } }

    private fun id(number: Int, manga: Manga = Demo.harbor) = "${manga.id}:$number"

    @Test fun `saves chapters one after the other, pages side by side`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> delay(100); IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
        assertEquals(setOf(id(1), id(2)), rig.saved())
        assertEquals(3, rig.sources.mostRunning)
        assertTrue(rig.library.hasCover(Demo.harbor))
        rig.queue.enqueue(Demo.harbor, chapters(1))
        assertEquals(1, rig.queue.entries.value.size)
    }

    @Test fun `sources run side by side, one chapter each`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> delay(100); IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1))
        rig.queue.enqueue(Demo.market, chapters(1, manga = Demo.market))
        rig.queue.enqueue(Demo.letters, chapters(1, manga = Demo.letters))
        advanceTimeBy(50)
        assertEquals(setOf(id(1), id(1, Demo.letters)), rig.sources.openChapters)
        assertEquals(6, rig.sources.running)
        advanceUntilIdle()
        assertTrue(rig.queue.entries.value.all { it.status == DownloadStatus.COMPLETE })
    }

    @Test fun `a closed gate pauses mid-chapter and continues without fetching twice`() = queueTest { rig ->
        rig.sources.pageList = { 3 }
        rig.sources.fetch = { _, page -> delay(if (page == 0) 10 else 100); IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceTimeBy(50)
        rig.gate.value = Gate(open = false, WaitReason.WIFI)
        advanceTimeBy(60_000)
        assertEquals(0, rig.sources.running)
        val item = rig.entry().toItem(rig.gate.value)
        assertEquals(DownloadStatus.QUEUED to WaitReason.WIFI, item.status to item.waitingFor)
        assertEquals(setOf(id(1)), item.queuedChapterIds)
        rig.gate.value = Gate(open = true)
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
        assertEquals(5, rig.sources.requests) // Page 1 once; pages 2 and 3 twice.
    }

    @Test fun `losing the network while requests fail is not a failure`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> throw EngineException(EngineError.NetworkUnavailable) }
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceTimeBy(100)
        rig.gate.value = Gate(open = false, WaitReason.NETWORK)
        advanceTimeBy(3_600_000)
        assertTrue(rig.entry().isActive)
        rig.sources.fetch = { _, _ -> IMAGE }
        rig.gate.value = Gate(open = true)
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
    }

    @Test fun `an unreachable source is tried with growing pauses, then fails the item`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> throw IOException("reset") }
        rig.sources.pageList = { throw IOException("reset") }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceTimeBy(29_000)
        assertTrue(rig.entry().isActive)
        advanceUntilIdle()
        assertEquals(DownloadStatus.FAILED to "Check your connection and try again.", rig.entry().status to rig.entry().error)
        assertEquals(setOf(id(1)), rig.sources.openChapters)
        rig.sources.pageList = { 3 }
        rig.sources.fetch = { _, _ -> IMAGE }
        rig.queue.retry(rig.entry().id)
        advanceUntilIdle()
        assertEquals(setOf(id(1), id(2)), rig.saved())
        assertEquals(1, rig.queue.entries.value.size)
    }

    @Test fun `retry-after is honoured by every request to the source`() = queueTest { rig ->
        var limitedAt: Long? = null
        val early = ArrayList<Long>()
        rig.sources.fetch = { _, _ ->
            val time = testScheduler.currentTime
            if (limitedAt == null) {
                limitedAt = time
                throw EngineException(EngineError.RateLimited, retryAfter = Duration.ofSeconds(90))
            }
            if (time > limitedAt && time < limitedAt + 90_000) early += time
            IMAGE
        }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceTimeBy(89_000)
        assertTrue(rig.saved().isEmpty())
        advanceUntilIdle()
        assertEquals(setOf(id(1), id(2)), rig.saved())
        assertTrue(early.isEmpty())
    }

    @Test fun `an endless rate limit fails with a sentence`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> throw EngineException(EngineError.RateLimited) }
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceUntilIdle()
        assertEquals(EngineError.RateLimited.forUser(), rig.entry().error)
    }

    @Test fun `something that is not a picture is never saved`() = queueTest { rig ->
        rig.sources.fetch = { chapter, page -> if (chapter == id(1) && page == 2) "<html>".encodeToByteArray() else IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceUntilIdle()
        assertEquals(setOf(id(2)), rig.saved())
        assertEquals(DownloadStatus.FAILED to "The source sent a page that is not a picture.", rig.entry().status to rig.entry().error)
        assertEquals(listOf(id(1)), rig.entry().failed.map { it.id })
        assertEquals(1 to 2, rig.entry().done to rig.entry().total)
        rig.sources.fetch = { _, _ -> IMAGE }
        rig.queue.retry(rig.entry().id)
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE to 2, rig.entry().status to rig.entry().done)
    }

    @Test fun `an extension that breaks does not take the app down`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> throw NoSuchMethodError("x") }
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceUntilIdle()
        assertEquals(DownloadStatus.FAILED, rig.entry().status)
    }

    @Test fun `a removed or untrusted extension fails with a sentence, also after it was queued`() = queueTest { rig ->
        rig.sources.installedSources.value = rig.sources.installedSources.value!!.filterNot { it.id == "hoshi" }
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceUntilIdle()
        assertEquals(DownloadStatus.FAILED to DownloadQueue.SOURCE_GONE, rig.entry().status to rig.entry().error)
        assertTrue(rig.sources.openChapters.isEmpty())

        rig.sources.fetch = { _, _ -> throw ExtensionNotTrustedException(TrustCheck.Rejected("It is not signed.")) }
        rig.queue.enqueue(Demo.letters, chapters(1, manga = Demo.letters))
        advanceUntilIdle()
        assertEquals("It is not signed.", rig.entry(Demo.letters).error)
    }

    @Test fun `an extension update does not fail its downloads`() = queueTest { rig ->
        val all = rig.sources.installedSources.value
        rig.sources.installedSources.value = emptyList()
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceTimeBy(5_000)
        rig.sources.installedSources.value = all
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
    }

    @Test fun `a full disk before a chapter waits, also while the first scan of sources is due`() = queueTest { rig ->
        rig.space = DownloadQueue.RESERVED_SPACE - 1
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceTimeBy(60_000)
        assertEquals(WaitReason.STORAGE, rig.entry().toItem(rig.gate.value).waitingFor)
        assertEquals(Need.SPACE, rig.queue.entries.value.need())
        assertEquals(0, rig.sources.requests)
        rig.space = Long.MAX_VALUE
        rig.queue.spaceMayBeFree()
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
    }

    @Test fun `a disk that fills up during a chapter discards it and does not try in circles`() = queueTest { rig ->
        rig.sources.fetch = { _, page -> if (page == 2) rig.space = 10; IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceTimeBy(1_000)
        assertEquals(WaitReason.STORAGE, rig.entry().toItem(rig.gate.value).waitingFor)
        assertFalse(rig.library.root.toFile().walk().any { it.isFile })
        // What the attempt itself freed is not enough to start over.
        rig.space = DownloadQueue.RESERVED_SPACE + 100
        val requests = rig.sources.requests
        advanceTimeBy(600_000)
        assertEquals(requests, rig.sources.requests)
        rig.sources.fetch = { _, _ -> IMAGE }
        rig.space = Long.MAX_VALUE
        advanceTimeBy(60_000)
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
    }

    @Test fun `an item knows the chapters it saved, also after a retry and a restart`() = queueTest { rig ->
        rig.queue.enqueue(Demo.harbor, chapters(1))
        advanceUntilIdle()
        rig.sources.pageList = { chapter -> if (chapter == id(4)) throw IllegalStateException() else 3 }
        rig.queue.enqueue(Demo.harbor, chapters(1, 3, 4, 2))
        advanceUntilIdle()
        assertEquals(setOf(id(3), id(2)), rig.entry().saved)
        val file = QueueFile(folder.root.resolve("queue.json"))
        file.write(rig.queue.entries.value.toStored())
        assertEquals(setOf(id(3), id(2)), file.read().single().saved)
        rig.sources.pageList = { 3 }
        rig.queue.retry(rig.entry().id)
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
        assertEquals(setOf(id(3), id(2), id(4)), rig.entry().toItem(Gate(open = true)).savedChapterIds)
    }

    @Test fun `a browser check is kept for the user until the retry`() = queueTest { rig ->
        val check = EngineError.CloudflareChallenge("https://example.org", "agent")
        rig.sources.fetch = { _, _ -> throw EngineException(check) }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceUntilIdle()
        assertEquals(check, rig.entry().toItem(Gate(open = true)).browserCheck)
        val file = QueueFile(folder.root.resolve("queue.json"))
        file.write(rig.queue.entries.value.toStored())
        assertEquals(check, file.read().single().browserCheck)
        rig.sources.fetch = { _, _ -> IMAGE }
        rig.queue.retry(rig.entry().id)
        assertEquals(null, rig.entry().browserCheck)
        advanceUntilIdle()
        assertEquals(setOf(id(1), id(2)), rig.saved())
    }

    @Test fun `a queue file from before these fields is read`() {
        val file = folder.root.resolve("queue.json")
        file.writeText(
            """[{"id":"a","manga":{"id":"m","sourceId":"s","title":"T","author":null,"description":null,"coverUrl":null,"url":"/m"},""" +
                """"pending":[{"id":"c","mangaId":"m","number":"1.0","name":"One","scanlator":null,"pageCount":null,"uploadDate":null}],""" +
                """"failed":[],"total":1,"done":0,"isFailed":false,"error":null}]""",
        )
        val entry = QueueFile(file).read().single()
        assertEquals(emptySet(), entry.saved)
        assertEquals(null, entry.browserCheck)
    }

    @Test fun `cancelling stops at once and leaves nothing half written`() = queueTest { rig ->
        rig.sources.fetch = { _, page -> if (page == 2) awaitCancellation() else IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        runCurrent()
        rig.queue.cancelAndJoin(Demo.harbor)
        assertEquals(DownloadStatus.CANCELLED, rig.entry().status)
        assertFalse(rig.library.root.toFile().walk().any { it.isFile })
        rig.sources.fetch = { _, _ -> IMAGE }
        rig.queue.retry(rig.entry().id)
        advanceUntilIdle()
        assertEquals(setOf(id(1), id(2)), rig.saved())
    }

    @Test fun `cancelling an item and queueing it again loses nothing`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> delay(100); IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceTimeBy(50)
        val first = rig.entry().id
        rig.queue.cancel(first)
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        assertNotEquals(first, rig.entry().id)
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
        assertEquals(setOf(id(1), id(2)), rig.saved())
        assertEquals(DownloadStatus.CANCELLED, rig.queue.entries.value.first().status)
    }

    @Test fun `cancelling one chapter leaves the others going`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> delay(100); IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2, 3))
        advanceTimeBy(50)
        rig.queue.cancelChapters(Demo.harbor, listOf(id(1), id(3)))
        assertEquals(1, rig.entry().total)
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE, rig.entry().status)
        assertEquals(setOf(id(2)), rig.saved())
    }

    @Test fun `cancelling the last chapters ends the item`() = queueTest { rig ->
        rig.sources.fetch = { _, _ -> delay(100); IMAGE }
        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceTimeBy(50)
        rig.queue.cancelChapters(Demo.harbor, listOf(id(1), id(2)))
        assertEquals(DownloadStatus.CANCELLED, rig.entry().status)
        advanceUntilIdle()
        assertTrue(rig.saved().isEmpty())

        rig.queue.enqueue(Demo.harbor, chapters(1, 2))
        advanceTimeBy(150)
        rig.queue.cancelChapters(Demo.harbor, listOf(id(2)))
        advanceUntilIdle()
        assertEquals(DownloadStatus.COMPLETE to setOf(id(1)), rig.entry().status to rig.saved())
    }

    @Test fun `cancelling a chapter and queueing it again at any moment saves it exactly once`() {
        // Every point of the download, the commit included, in steps finer than anything in it.
        for (at in 0L..340L step 10) {
            folder.root.resolve("library").deleteRecursively()
            queueTest { rig ->
                rig.sources.fetch = { _, _ -> delay(100); IMAGE }
                rig.queue.enqueue(Demo.harbor, chapters(1, 2, 3))
                advanceTimeBy(at)
                rig.queue.cancelChapters(Demo.harbor, listOf(id(1), id(2)))
                rig.queue.enqueue(Demo.harbor, chapters(1, 2))
                advanceUntilIdle()
                assertEquals(setOf(id(1), id(2), id(3)), rig.saved(), "at $at")
                assertTrue(rig.queue.entries.value.none { it.isActive }, "at $at")
                assertEquals(rig.entry().total, rig.entry().done, "at $at")
            }
        }
    }

    @Test fun `the queue goes on where it stopped`() {
        val file = QueueFile(folder.root.resolve("queue.json"))
        val odd = Chapter("odd", Demo.letters.id, Double.NaN, "Odd \"name\"", uploadDate = java.time.Instant.ofEpochMilli(5))
        queueTest { rig ->
            rig.sources.fetch = { chapter, _ -> if (chapter == id(2)) awaitCancellation() else IMAGE }
            rig.queue.enqueue(Demo.harbor, chapters(1, 2))
            rig.sources.installedSources.value = rig.sources.installedSources.value!!.filterNot { it.id == "kumo" }
            rig.queue.enqueue(Demo.letters, listOf(odd))
            advanceTimeBy(20_000)
            file.write(rig.queue.entries.value.toStored())
        }
        val restored = file.read()
        assertEquals(listOf(DownloadStatus.QUEUED, DownloadStatus.FAILED), restored.map { it.status })
        assertEquals(listOf(odd), restored.last().pending)
        assertEquals(1 to 2, restored.first().done to restored.first().total)
        queueTest(initial = restored) { rig ->
            assertEquals(setOf(id(1)), rig.saved())
            advanceUntilIdle()
            assertEquals(setOf(id(1), id(2)), rig.saved())
            assertEquals(DownloadStatus.COMPLETE to 2, rig.queue.entries.value.first().let { it.status to it.done })
            assertFalse(id(1) in rig.sources.openChapters)
        }
    }

    @Test fun `a broken queue file is an empty queue, and only work left is written`() {
        val path = folder.root.resolve("queue.json")
        val file = QueueFile(path)
        assertEquals(emptyList(), file.read())
        path.writeText("[{\"id\":")
        assertEquals(emptyList(), file.read())
        val entry = QueueEntry("e", Demo.harbor, chapters(1), 1)
        val ended = listOf(entry.copy(id = "c", status = DownloadStatus.CANCELLED), entry.copy(id = "d", status = DownloadStatus.COMPLETE))
        assertEquals(listOf("e"), (ended + entry).toStored().map { it.id })
    }

    private companion object {
        val IMAGE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
    }
}
