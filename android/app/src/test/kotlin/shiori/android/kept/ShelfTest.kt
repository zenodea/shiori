package shiori.android.kept

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import shiori.android.catalog.toRef
import shiori.android.fake.Demo
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class ShelfTest {
    @get:Rule val folder = TemporaryFolder()
    private val harbor = Demo.harbor.toRef()
    private val place = ReadingPlace("c12", "Nine Small Boats", 12.0, 42.0, 11, 42, 7, 24, at = 1)

    private fun <T> shelf(file: File, block: suspend (Shelf) -> T): T = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            withTimeout(5_000) { block(Shelf(file, scope)) }
        } finally {
            scope.cancel()
        }
    }

    @Test fun `library and place are there again after a restart`() {
        val file = File(folder.root, "library.json")
        shelf(file) {
            it.add(harbor)
            it.counted(harbor, 42)
            it.read(harbor, place)
            it.state.first { kept -> kept?.get(harbor)?.place != null }
            while (!file.exists() || "c12" !in file.readText()) kotlinx.coroutines.delay(10)
        }
        val kept = shelf(file) { it.state.first { kept -> kept != null } }!!
        assertEquals(KeptManga(harbor, inLibrary = true, chapters = 42, place = place), kept[harbor])
    }

    @Test fun `a file that cannot be read is kept aside`() {
        val file = File(folder.root, "library.json").apply { writeText("{ not json") }
        assertEquals(Kept(), shelf(file) { it.state.first { kept -> kept != null } })
        assertTrue(File(folder.root, "library.json.bad").exists())
    }

    @Test fun `leaving the library keeps the place, forgetting both leaves nothing`() {
        val shelf = Shelf()
        shelf.add(harbor)
        shelf.read(harbor, place)
        shelf.remove(harbor)
        assertNotNull(shelf.state.value!![harbor]?.place)
        shelf.forget(harbor)
        assertNull(shelf.state.value!![harbor])
    }

    @Test fun `offline the number of chapters does not shrink`() {
        val shelf = Shelf()
        shelf.read(harbor, place)
        shelf.read(harbor, place.copy(lastNumber = 14.0, page = 8))
        assertEquals("Chapter 12 of 42", shelf.state.value!![harbor]!!.place!!.chapterText)
    }

    @Test fun `says where it is and where it goes on`() {
        val chapters = Demo.chapters(Demo.harbor).sortedBy { it.number }
        val at = place.copy(chapterId = chapters[11].id)
        assertEquals("Page 8 of 24", at.pageText)
        assertEquals((11 + 8 / 24f) / 42f, at.fraction, 0.001f)
        assertEquals(ReadFrom(chapters[11].id, 7), at.resume(chapters, complete = true))
        assertEquals(ReadFrom(chapters[12].id, 0), at.copy(finished = true).resume(chapters, complete = true))
        assertNull(at.copy(chapterId = chapters.last().id, finished = true).resume(chapters, complete = true))
        assertNull(at.copy(chapterId = "gone").resume(chapters, complete = true))
        assertEquals(ReadFrom("gone", 7), at.copy(chapterId = "gone").resume(chapters.take(3), complete = false))
    }
}
