package shiori.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ExportPlanTest {
    @Test
    fun `splits in order without splitting chapters and labels parts`() {
        val chapters = listOf(
            chapter("1", 1.0),
            chapter("2", 2.5),
            chapter("3", 3.0),
            chapter("4", 10.0),
            chapter("5", 10.5),
        )

        val parts = ExportPlan.planParts(chapters, chaptersPerFile = 2)

        assertEquals(listOf(1, 2, 3), parts.map { it.index })
        assertEquals(listOf(listOf("1", "2"), listOf("3", "4"), listOf("5")), parts.map { part -> part.chapters.map { it.id } })
        assertEquals(
            listOf("Part 01 · Ch 1–2.5", "Part 02 · Ch 3–10", "Part 03 · Ch 10.5–10.5"),
            parts.map { it.label },
        )
    }

    @Test
    fun `empty selection produces no parts`() {
        assertEquals(emptyList(), ExportPlan.planParts(emptyList(), chaptersPerFile = 10))
    }

    @Test
    fun `requires a positive chapters per file value`() {
        assertFailsWith<IllegalArgumentException> {
            ExportPlan.planParts(emptyList(), chaptersPerFile = 0)
        }
    }

    private fun chapter(id: String, number: Double) = Chapter(
        id = id,
        mangaId = "manga-1",
        number = number,
        name = "Chapter $id",
    )
}
