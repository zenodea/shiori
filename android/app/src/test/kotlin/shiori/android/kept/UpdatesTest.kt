package shiori.android.kept

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import shiori.android.catalog.MangaCatalog
import shiori.android.catalog.toRef
import shiori.android.fake.Demo
import shiori.android.fake.FakeDownloads
import shiori.android.fake.FakeSources
import shiori.core.Chapter
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.SourcesFacade
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class UpdatesTest {
    @get:Rule val folder = TemporaryFolder()
    private val harbor = Demo.harbor.toRef()
    private val market = Demo.market.toRef()
    private val all = Demo.chapters(Demo.harbor)
    private var listed: List<Chapter>? = all.filter { it.number <= 40 }
    private var asked = 0
    private var time = 1_000_000_000L
    private val sources = object : SourcesFacade by FakeSources() {
        override suspend fun chapters(mangaId: String): List<Chapter> {
            asked++
            if (mangaId != harbor.id) throw EngineException(EngineError.NetworkUnavailable)
            return listed ?: throw EngineException(EngineError.NetworkUnavailable)
        }
    }
    private val scope = CoroutineScope(Dispatchers.Default)
    private val shelf = Shelf().apply { add(harbor) }
    private val updates = updates(null)

    private fun updates(file: File?) = Updates(file, scope, shelf, MangaCatalog(sources, FakeDownloads()), now = { time })

    @After fun stop() = scope.cancel()

    private fun check(of: Updates = updates, force: Boolean = true) = runBlocking {
        val before = asked
        if (force) of.checkNow() else of.checkIfDue()
        withTimeout(5_000) {
            delay(150)
            of.check.first { !it.running }
        }
        asked - before
    }

    private fun numbers() = updates.state.value!!.inLibrary(shelf.state.value).map { it.number }

    @Test fun `what was there before is not new, what comes after is`() {
        check()
        assertEquals(emptyList(), numbers())
        listed = all
        check()
        assertEquals(listOf<Double?>(42.0, 41.0), numbers())
        check()
        assertEquals(listOf<Double?>(42.0, 41.0), numbers())
    }

    @Test fun `another team or another address of a known chapter is not new`() {
        check()
        listed = listed!!.map { it.copy(id = it.id + "/moved") } + all.first { it.number == 40.0 }.copy(id = "other", scanlator = "Other team")
        check()
        assertEquals(emptyList(), numbers())
    }

    @Test fun `a source that fails or lists nothing for once makes nothing new`() {
        check()
        val before = listed
        listed = emptyList()
        check()
        listed = null
        check()
        assertEquals(1, updates.check.value.failed)
        listed = before
        check()
        assertEquals(emptyList(), numbers())
    }

    @Test fun `one that fails does not keep the others from being looked at`() {
        check()
        shelf.add(market)
        listed = all
        check()
        assertEquals(2, numbers().size)
        assertEquals(1, updates.check.value.failed)
    }

    @Test fun `it looks again only after some hours`() {
        assertEquals(1, check(force = false))
        assertEquals(0, check(force = false))
        time += 4 * 60 * 60_000L
        assertEquals(1, check(force = false))
    }

    @Test fun `seen ones stay without counting, and leave with their manga`() {
        check()
        listed = all
        check()
        updates.seen(harbor)
        assertTrue(updates.state.value!!.found.all { it.seen })
        assertEquals(2, numbers().size)
        shelf.remove(harbor)
        assertEquals(emptyList(), numbers())
    }

    @Test fun `it is there again after a restart`() {
        val file = File(folder.root, "updates.json")
        val first = updates(file)
        check(first)
        listed = all
        check(first)
        runBlocking {
            withTimeout(5_000) { while (!file.exists() || "\"found\":[{" !in file.readText()) delay(10) }
            assertEquals(2, withTimeout(5_000) { updates(file).state.first { it != null } }!!.found.size)
        }
    }
}
