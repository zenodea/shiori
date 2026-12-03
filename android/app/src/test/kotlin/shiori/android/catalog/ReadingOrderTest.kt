package shiori.android.catalog

import org.junit.Test
import shiori.core.Chapter
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReadingOrderTest {
    private fun chapter(id: String, number: Double, team: String? = null, name: String = "Name $number") = Chapter(id, "m", number, name, team)

    private fun c(number: Number, team: String? = null, id: String = "$number${team.orEmpty()}") = chapter(id, number.toDouble(), team)

    private fun order(listed: List<Chapter>, saved: List<Chapter> = emptyList()) = readingOrder(listed, saved).map { it.id }

    @Test fun `newest first and oldest first read the same way`() {
        val numbers = listOf(1, 2, 2.5, 3, 10)
        assertEquals(listOf("1", "2", "2.5", "3", "10"), order(numbers.map { c(it) }))
        assertEquals(listOf("1", "2", "2.5", "3", "10"), order(numbers.reversed().map { c(it) }))
    }

    @Test fun `an unsorted source is sorted when nobody uses a number twice`() {
        assertEquals(listOf("1", "2", "3", "4"), order(listOf(c(3), c(1), c(4), c(2))))
        assertEquals(listOf(1.0, 1.0, 2.0, 2.0), readingOrder(listOf(c(2, "a"), c(1, "a"), c(2, "b"), c(1, "b")), emptyList()).map { it.number })
    }

    @Test fun `numbers that start again in every volume leave the order to the source`() {
        val listed = listOf(c(2, id = "v2c2"), c(1, id = "v2c1"), c(2, id = "v1c2"), c(1, id = "v1c1"))
        assertEquals(listOf("v1c1", "v1c2", "v2c1", "v2c2"), order(listed))
    }

    @Test fun `one unknown number leaves the order to the source`() {
        assertEquals(listOf("1", "extra", "2"), order(listOf(c(2), c(-1, id = "extra"), c(1))))
        assertEquals(listOf("b", "a"), order(listOf(c(Double.NaN, id = "a"), c(Double.NaN, id = "b"))))
    }

    @Test fun `parts of one number keep the order of the source`() {
        val parts = listOf(c(1, id = "1"), c(2, id = "2.1"), c(2, id = "2.2"), c(3, id = "3"))
        assertEquals(listOf("1", "2.1", "2.2", "3"), order(parts))
        assertEquals(listOf("1", "2.1", "2.2", "3"), order(parts.reversed()))
        assertEquals(listOf("b", "a"), order(listOf(c(0, id = "a"), c(0, id = "b"))))
    }

    @Test fun `saved chapters the source dropped go where their number belongs`() {
        val listed = listOf(c(4), c(3), c(1))
        assertEquals(listOf("0.5", "1", "2", "3", "4", "9"), order(listed, listOf(c(0.5), c(1), c(2), c(9))))
        assertEquals(listOf("1", "3", "4", "lost"), order(listed, listOf(c(-1, id = "lost"))))
        // Also when the source's order is kept.
        assertEquals(listOf("1", "extra", "2", "3", "4"), order(listOf(c(4), c(2), c(-1, id = "extra"), c(1)), listOf(c(3))))
    }

    @Test fun `with nothing listed the saved chapters are in order`() {
        assertEquals(listOf("1", "2", "10", "x"), order(emptyList(), listOf(c(-1, id = "x"), c(10), c(2), c(1))))
    }

    @Test fun `a saved chapter is there once`() {
        assertEquals(listOf("1", "2"), order(listOf(c(2), c(1)), listOf(c(1), c(2))))
        assertEquals(listOf("1", "2"), order(listOf(c(2), c(1), c(1)), listOf(c(1), c(1))))
    }

    @Test fun `with the same id and another number the saved chapter is the one in the list`() {
        val saved = chapter("x", 5.0, name = "Saved")
        val result = readingOrder(listOf(c(7), chapter("x", 6.0, name = "Listed"), c(4)), listOf(saved))
        assertEquals(listOf("4", "x", "7"), result.map { it.id })
        assertEquals(saved, result[1])
    }

    @Test fun `a chapter with a new address is not listed twice`() {
        val old = chapter("old", 2.0, "Hoshi", "Tide")
        fun listed(number: Double = 2.0, team: String? = "Hoshi", name: String = "Tide") = listOf(c(3), chapter("new", number, team, name), c(1))
        assertEquals(listOf("1", "old", "3"), order(listed(), listOf(old)))
        assertEquals(listOf("1", "old", "3"), order(listed(team = " Hoshi "), listOf(old)))
        // Anything else may be another chapter.
        assertEquals(setOf("1", "old", "new", "3"), order(listed(team = "Kumo"), listOf(old)).toSet())
        assertEquals(setOf("1", "old", "new", "3"), order(listed(name = "Ebb"), listOf(old)).toSet())
        val unknown = chapter("old", -1.0, null, "Extra")
        assertEquals(setOf("new", "old"), order(listOf(chapter("new", -1.0, null, "Extra")), listOf(unknown)).toSet())
        // Both are on the device, so both are shown.
        assertEquals(setOf("1", "old", "new", "3"), order(listed(), listOf(old, chapter("new", 2.0, "Hoshi", "Tide"))).toSet())
    }

    private fun List<Chapter>.next(id: String) = neighbour(id, forward = true)?.id
    private fun List<Chapter>.previous(id: String) = neighbour(id, forward = false)?.id

    @Test fun `next and previous`() {
        val list = readingOrder(listOf(c(3), c(2), c(1)), emptyList())
        assertEquals(listOf("2", "3", null), listOf("1", "2", "3").map { list.next(it) })
        assertEquals(listOf(null, "1", "2"), listOf("1", "2", "3").map { list.previous(it) })
        assertNull(list.next("gone"))
    }

    @Test fun `next is the next number, by the same scanlator when there is one`() {
        val list = readingOrder(listOf(c(3, "a"), c(2, "b"), c(2, "a"), c(1, "b"), c(1, "a")), emptyList())
        assertEquals("2a", list.next("1a"))
        assertEquals("2b", list.next("1b"))
        assertEquals("3a", list.next("2a"))
        assertEquals("3a", list.next("2b"))
        assertNull(list.next("3a"))
        assertEquals("2a", list.previous("3a"))
        assertEquals("1b", list.previous("2b"))
        assertNull(list.previous("1a"))
        assertNull(list.previous("1b"))
    }

    @Test fun `another scanlator fills a gap`() {
        val list = readingOrder(listOf(c(3, "a"), c(2, "b"), c(2, "c"), c(1, "a")), emptyList())
        val second = list.next("1a")
        assertEquals(list.first { it.number == 2.0 }.id, second)
        assertEquals("3a", list.next(second!!))
        assertEquals(second, list.previous("3a"))
    }

    @Test fun `parts by one scanlator are all read, uploads of one chapter are not`() {
        val parts = listOf(chapter("p1", 1.0, "a", "Part 1"), chapter("p2", 1.0, "a", "Part 2"), chapter("other", 1.0, "b", "Whole"), c(2, "a"))
        assertEquals(listOf("p2", "2a", "2a"), listOf("p1", "p2", "other").map { parts.next(it) })
        assertEquals("p2", parts.previous("2a"))
        assertEquals("p1", parts.previous("p2"))
        val twice = listOf(chapter("x", 1.0, "a"), chapter("y", 1.0, "a"), c(2, "a"))
        assertEquals("2a", twice.next("x"))
    }

    @Test fun `without numbers next is the one beside it`() {
        val list = readingOrder(listOf(c(-1, id = "c"), c(-1, id = "b"), c(-1, id = "a")), emptyList())
        assertEquals(listOf("b", "c", null), listOf("a", "b", "c").map { list.next(it) })
        assertEquals("a", list.previous("b"))
    }
}
