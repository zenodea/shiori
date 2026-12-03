package shiori.android.ui.manga

import org.junit.Test
import shiori.android.fake.Demo
import shiori.android.fake.FakeDownloads
import shiori.android.readerhost.chapterState
import shiori.core.Chapter
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MangaModelTest {
    private fun chapter(id: String, number: Double, scanlator: String? = null) = Chapter(id, "m", number, "Name $id", scanlator)

    @Test fun `only repeated numbers show the scanlator`() {
        val rows = chapterRows(listOf(chapter("c", 2.0, "Kumo"), chapter("b", 2.0, "Hoshi"), chapter("a", 1.0, "Hoshi"), chapter("x", -1.0, "Hoshi"), chapter("y", -1.0, "Kumo")))
        assertEquals(listOf("Kumo", "Hoshi", null, null, null), rows.map { it.scanlator })
    }

    @Test fun `a chapter listed twice is one row`() {
        assertEquals(listOf("a"), chapterRows(listOf(chapter("a", 1.0), chapter("a", 1.0))).map { it.id })
    }

    @Test fun `what TalkBack says`() {
        val rows = chapterRows(listOf(chapter("a", 10.5), chapter("b", 0.0), chapter("c", 0.5), chapter("d", -1.0)))
        assertEquals(listOf("chapter 10.5", "chapter 0", "chapter 0.5", "Name d"), rows.map { it.spoken })
    }

    @Test fun `states are the ones the reader shows`() {
        val downloads = FakeDownloads.demo()
        for (manga in Demo.manga) {
            val states = ChapterStates(manga, downloads.library.value, downloads.items.value)
            for (chapter in Demo.chapters(manga)) {
                assertEquals(chapterState(manga, chapter, downloads.library.value, downloads.items.value), states[chapter])
            }
        }
    }

    @Test fun `a range goes both ways and adds to what is ticked`() {
        val order = ('a'..'h').map { it.toString() }
        val selection = ChapterSelection()
        selection.start("c")
        selection.extendTo("e", order)
        assertEquals(setOf("c", "d", "e"), selection.ids)
        selection.toggle("h")
        selection.extendTo("g", order)
        assertEquals(setOf("c", "d", "e", "g", "h"), selection.ids)
        selection.toggle("d")
        assertEquals(setOf("c", "e", "g", "h"), selection.ids)
        selection.stop()
        assertFalse(selection.active)
    }

    @Test fun `without a first row a range is one row`() {
        val selection = ChapterSelection()
        selection.start()
        selection.extendTo("b", listOf("a", "b", "c"))
        assertEquals(setOf("b"), selection.ids)
    }

    @Test fun `a huge selection is not put in the saved state`() {
        val scope = androidx.compose.runtime.saveable.SaverScope { true }
        fun save(ids: Set<String>) = with(ChapterSelection.Saver) { scope.save(ChapterSelection(true, ids)) }
        assertNotNull(save(setOf("a")))
        assertNull(save((1..2000).map { "https://example.org/a/rather/long/chapter/address/$it" }.toSet()))
        assertNull(with(ChapterSelection.Saver) { scope.save(ChapterSelection()) })
    }
}
