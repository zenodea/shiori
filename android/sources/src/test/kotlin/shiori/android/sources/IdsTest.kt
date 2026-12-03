package shiori.android.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import shiori.engine.EngineException

class IdsTest {
    private val manga = Ids.MangaId(2499283573021220255, "/manga/ünï?a=1#x\n\"")

    @Test
    fun `ids survive the round trip`() {
        assertEquals(manga, Ids.manga(Ids.manga(manga)))
        val chapter = Ids.ChapterId(manga, "/chapter/1")
        assertEquals(chapter, Ids.chapter(Ids.chapter(chapter)))
        val page = Ids.PageToken(chapter, 3, "a,b", null)
        assertEquals(page, Ids.page(Ids.page(page)))
        val full = page.copy(imageUrl = "https://x.example/1.jpg")
        assertEquals(full, Ids.page(Ids.page(full)))
    }

    /** Pinned: downloads store these, so a change would orphan them. */
    @Test
    fun `ids never change between versions`() {
        assertEquals("m.WyIxIiwiL2EiXQ", Ids.manga(Ids.MangaId(1, "/a")))
        assertEquals("c.WyIxIiwiL2EiLCIvYiJd", Ids.chapter(Ids.ChapterId(Ids.MangaId(1, "/a"), "/b")))
    }

    @Test
    fun `different manga have different ids`() {
        assertNotEquals(Ids.manga(Ids.MangaId(1, "/a")), Ids.manga(Ids.MangaId(2, "/a")))
        assertNotEquals(
            Ids.chapter(Ids.ChapterId(Ids.MangaId(1, "/a"), "/1")),
            Ids.chapter(Ids.ChapterId(Ids.MangaId(1, "/b"), "/1")),
        )
    }

    @Test
    fun `foreign ids are refused`() {
        listOf("", "129", "m.", "m.!!!", "c.WyIxIiwiL2EiXQ", Ids.manga(manga).replace("m.", "c.")).forEach { text ->
            assertThrows(EngineException::class.java) { Ids.chapter(text) }
        }
        assertThrows(EngineException::class.java) { Ids.manga("m.WyJ4IiwiL2EiXQ") } // the source id is no number
    }
}
