package shiori.android.readerhost

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import shiori.android.catalog.MangaCatalog
import shiori.android.downloads.DownloadsFacade
import shiori.android.fake.Demo
import shiori.android.fake.FakeDownloads
import shiori.android.fake.FakeSources
import shiori.android.reader.ChapterState
import shiori.android.reader.ReaderChapter
import shiori.app.library.DownloadLibrary
import shiori.app.library.LibraryState
import shiori.app.library.SavedChapter
import shiori.app.library.SavedManga
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogReaderContentTest {
    @get:Rule val folder = TemporaryFolder()
    private val manga = Demo.harbor

    @Before fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun resetMain() = Dispatchers.resetMain()

    private fun chapter(number: Int, id: String = "c$number", name: String = "Chapter $number", team: String? = null) = Chapter(id, manga.id, number.toDouble(), name, team)

    private fun sources(list: suspend () -> List<Chapter>): SourcesFacade = object : SourcesFacade by FakeSources() {
        override suspend fun chapters(mangaId: String) = list()
        override suspend fun pages(chapterId: String): List<Page> = error("Not from the source")
    }

    /** What is on disk, as the app reads it. */
    private fun onDisk(vararg chapters: Chapter, saved: Manga = manga): DownloadsFacade {
        val library = DownloadLibrary(folder.root.toPath())
        runBlocking { library.awaitLoaded() }
        chapters.forEach { chapter -> library.openChapterWriter(saved, chapter).apply { writePage(0, byteArrayOf(-1, -40, -1, 1)) }.commit(1) }
        return object : DownloadsFacade by FakeDownloads() {
            override val library get() = library.state
            override suspend fun savedPages(manga: Manga, chapter: Chapter) = library.localPages(manga, chapter)
            override suspend fun readSavedPage(page: Page): ByteArray = File(java.net.URI(page.imageUrl)).readBytes()
        }
    }

    private fun content(sources: SourcesFacade, downloads: DownloadsFacade, start: String? = null) =
        CatalogReaderContent(manga, MangaCatalog(sources, downloads), downloads, start)

    private fun CatalogReaderContent.list(): List<ReaderChapter> = runBlocking { withTimeout(10_000) { chapters.filterNotNull().first() } }

    private fun CatalogReaderContent.opens(id: String) = runBlocking { opened(id); loadImage(loadPages(id).single()).size == 4 }

    @Test fun `saved chapters open whatever the source says`() {
        val downloads = onDisk(chapter(1), chapter(2))
        val failures = listOf(
            EngineException(EngineError.NetworkUnavailable),
            EngineException(EngineError.Other("This manga or chapter is no longer known.")),
            ExtensionNotTrustedException(TrustCheck.Rejected("Not trusted")),
            NoSuchElementException("uninstalled"),
        )
        for (failure in failures) {
            val content = content(sources { throw failure }, downloads)
            assertEquals(listOf("c1", "c2"), content.list().map { it.id })
            assertTrue(content.opens("c1") && content.opens("c2"))
        }
        val empty = content(sources { emptyList() }, downloads)
        assertEquals(listOf("c1", "c2"), empty.list().map { it.id })
        assertTrue(empty.opens("c2"))
    }

    @Test fun `saved chapters the source dropped or renumbered or moved open too`() {
        val downloads = onDisk(chapter(1), chapter(2), chapter(3, id = "old"), chapter(4))
        val content = content(sources { listOf(chapter(6), chapter(9, id = "c4"), chapter(3, id = "new"), chapter(1)) }, downloads)
        assertEquals(listOf("c1", "c2", "old", "c4", "c6"), content.list().map { it.id })
        assertEquals(List(4) { ChapterState.Saved } + ChapterState.Missing, content.list().map { it.state })
        for (id in listOf("c1", "c2", "old", "c4")) assertTrue(content.opens(id), id)
    }

    private fun CatalogReaderContent.await(size: Int) = runBlocking { withTimeout(10_000) { chapters.filterNotNull().first { it.size == size } } }

    @Test fun `a source that never answers keeps no saved chapter waiting`() {
        val downloads = onDisk(chapter(5), chapter(6))
        for (start in listOf(null, "c6")) {
            val content = content(sources { awaitCancellation() }, downloads, start)
            assertEquals(listOf("c5", "c6"), content.list().map { it.id })
            assertTrue(content.opens("c5") && content.opens("c6"))
            assertEquals("c6", content.opened.value)
        }
    }

    @Test fun `the source's chapters join around the one being read`() {
        val answer = CompletableDeferred<List<Chapter>>()
        val content = content(sources { answer.await() }, onDisk(chapter(5), chapter(6)), "c5")
        assertEquals(listOf("c5", "c6"), content.list().map { it.id })
        assertTrue(content.opens("c5"))
        answer.complete((8 downTo 4).map { chapter(it) })
        assertEquals(listOf("c4", "c5", "c6", "c7", "c8"), content.await(5).map { it.id })
        assertEquals(listOf("c4", "c6"), listOf(false, true).map { content.neighbour("c5", it) })
        assertTrue(content.opens("c5"))
    }

    @Test fun `a chapter that is not saved waits, and never turns into another one`() {
        val answer = CompletableDeferred<List<Chapter>>()
        val content = content(sources { answer.await() }, onDisk(chapter(5)), "c7")
        Thread.sleep(200)
        assertEquals(null, content.chapters.value)
        answer.complete(listOf(chapter(7), chapter(5)))
        assertEquals(listOf("c5", "c7"), content.await(2).map { it.id })
    }

    private fun CatalogReaderContent.error() = runBlocking { withTimeout(10_000) { chaptersError.filterNotNull().first() } }

    @Test fun `offline, saved chapters stay reachable from a chapter that is not saved`() {
        val online = CompletableDeferred<List<Chapter>>()
        var calls = 0
        val sources = sources { if (calls++ == 0) throw EngineException(EngineError.NetworkUnavailable) else online.await() }
        val content = content(sources, onDisk(chapter(5), chapter(6)), "c7")
        assertEquals("Check your connection and try again.", content.error())
        assertEquals(listOf("c5", "c6"), content.list().map { it.id })
        // Trying again waits again, instead of staying at what is saved.
        content.retryChapters()
        runBlocking { withTimeout(10_000) { content.chapters.first { it == null } } }
        assertEquals(null, content.chaptersError.value)
        online.complete(listOf(chapter(7), chapter(6)))
        assertEquals(listOf("c5", "c6", "c7"), content.await(3).map { it.id })
    }

    @Test fun `trying again leaves a saved chapter open that was opened instead`() {
        var calls = 0
        val sources = sources { if (calls++ == 0) throw EngineException(EngineError.NetworkUnavailable) else awaitCancellation() }
        val content = content(sources, onDisk(chapter(5), chapter(6)), "c7")
        content.error()
        content.list()
        assertTrue(content.opens("c6"))
        content.retryChapters()
        Thread.sleep(200)
        assertEquals(listOf("c5", "c6"), content.list().map { it.id })
        assertTrue(content.opens("c6"))
    }

    @Test fun `without anything saved a failure is only an error`() {
        val content = content(sources { throw EngineException(EngineError.NetworkUnavailable) }, FakeDownloads(), "c7")
        assertEquals("Check your connection and try again.", content.error())
        assertEquals(null, content.chapters.value)
    }

    @Test fun `the list the manga screen has loaded is not loaded again`() {
        var calls = 0
        var clock = 0L
        var down = false
        val sources = sources {
            calls++
            if (down) throw EngineException(EngineError.NetworkUnavailable)
            listOf(chapter(8), chapter(7), chapter(5)).drop(if (calls > 1) 0 else 1)
        }
        val downloads = onDisk(chapter(5))
        val catalog = MangaCatalog(sources, downloads) { clock }
        runBlocking { catalog.chapterList(manga) }

        val soon = CatalogReaderContent(manga, catalog, downloads, "c7")
        assertEquals(listOf("c5", "c7"), soon.list().map { it.id })
        assertEquals(1, calls)

        // Later it is shown at once and asked for again behind it.
        clock = 10 * 60_000
        down = true
        val offline = CatalogReaderContent(manga, catalog, downloads, "c7")
        assertEquals(listOf("c5", "c7"), offline.list().map { it.id })
        assertEquals(2, calls)
        assertEquals(null, offline.chaptersError.value)
        down = false
        val later = CatalogReaderContent(manga, catalog, downloads, "c7")
        assertEquals(listOf("c5", "c7", "c8"), later.await(3).map { it.id })
        assertEquals(3, calls)

        // Much later it is too old to show.
        clock += 2 * 60 * 60_000
        down = true
        val old = CatalogReaderContent(manga, catalog, downloads, "c7")
        assertEquals("Check your connection and try again.", old.error())
        // And never another manga's.
        assertEquals(null, catalog.knownChapters(manga.copy(url = "/elsewhere")))
    }

    @Test fun `a browser check is offered and its result decides whether to try again`() = runBlocking {
        val challenge = EngineError.CloudflareChallenge("https://example.org", "agent")
        val content = content(sources { throw EngineException(challenge) }, FakeDownloads(), "c7")
        content.error()
        val action = checkNotNull(content.chaptersAction.value)
        assertEquals("Open browser check", action.label)
        for (passed in listOf(true, false)) {
            val result = async { action.run() }
            assertEquals(challenge, withTimeout(10_000) { content.browserChecks.first() })
            content.checked(passed)
            assertEquals(passed, result.await())
        }
        assertEquals("Open browser check", content.actionFor(java.io.IOException(EngineException(challenge)))?.label)
        assertEquals(null, content.actionFor(EngineException(EngineError.NetworkUnavailable)))
    }

    @Test fun `who translated a chapter is passed on`() {
        val content = content(sources { listOf(chapter(1, team = "a")) }, FakeDownloads())
        assertEquals(listOf<String?>("a"), content.list().map { it.scanlator })
    }

    @Test fun `another manga with the same id is not this one`() {
        val downloads = onDisk(chapter(1), saved = manga.copy(url = "/elsewhere"))
        val content = content(sources { listOf(chapter(2)) }, downloads)
        assertEquals(listOf("c2"), content.list().map { it.id })
    }

    @Test fun `the first chapter and the next one follow the rule`() {
        val listed = listOf(chapter(1, "1a", team = "a"), chapter(1, "1b", team = "b"), chapter(2, "2a", team = "a"), chapter(2, "2b", team = "b"))
        for (list in listOf(listed, listed.reversed())) {
            val content = content(sources { list }, FakeDownloads())
            assertEquals(1.0, listed.first { it.id == content.list().first().id }.number)
            assertEquals("2b", content.neighbour("1b", forward = true))
            assertEquals("1a", content.neighbour("2a", forward = false))
            assertEquals(null, content.neighbour("2a", forward = true))
        }
    }

    @Test fun `downloads are queued first chapter first`() {
        val asked = ArrayList<String>()
        val downloads = object : DownloadsFacade by FakeDownloads() {
            override fun enqueue(manga: Manga, chapters: List<Chapter>) {
                asked += chapters.map { it.id }
            }
        }
        val content = content(sources { listOf(chapter(1), chapter(2), chapter(3)) }, downloads)
        content.list()
        content.download(listOf("c3", "c1"))
        assertEquals(listOf("c1", "c3"), asked)
    }

    @Test fun `the list waits for the first look at the library`() {
        val downloads = FakeDownloads()
        downloads.library.value = LibraryState(loaded = false)
        val content = content(sources { listOf(chapter(2)) }, downloads)
        val seen = java.util.concurrent.CopyOnWriteArrayList<Any?>()
        val collecting = CoroutineScope(Dispatchers.Default).launch { content.chapters.collect { seen += it } }
        Thread.sleep(200)
        assertEquals(listOf<Any?>(null), seen.toList())
        collecting.cancel()
        downloads.save(manga, listOf(chapter(1)))
        downloads.library.value = downloads.library.value.copy(loaded = true)
        assertEquals(listOf("c1", "c2"), content.list().map { it.id })
    }

    /** Counts reads instead of time: one pass over 2000 chapters is thousands of reads, one pass each would be millions. */
    private class Counted<T>(private val list: List<T>) : AbstractList<T>() {
        @Volatile var reads = 0L
        override val size get() = list.size
        override fun get(index: Int): T {
            reads++
            return list[index]
        }
    }

    @Test fun `two thousand saved chapters are looked at a few times each`() {
        val all = (1..2000).map { chapter(it) }
        val saved = Counted(all.map { SavedChapter(it, 1, 1, it.name) })
        val listed = Counted(all.reversed())
        val downloads = FakeDownloads(listOf(SavedManga(manga, null, saved, 0, File("/demo").toPath())))
        val content = content(sources { listed }, downloads)
        assertEquals(2000, content.list().size)
        assertEquals("c1001", content.neighbour("c1000", forward = true))
        assertTrue(saved.reads < 50_000, "saved: ${saved.reads}")
        assertTrue(listed.reads < 50_000, "listed: ${listed.reads}")
    }
}
