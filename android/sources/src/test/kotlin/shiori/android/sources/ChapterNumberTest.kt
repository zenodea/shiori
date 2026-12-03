package shiori.android.sources

import org.junit.Assert.assertEquals
import org.junit.Test
import shiori.core.Chapter

class ChapterNumberTest {
    @Test
    fun `numbers the source left out are read from the names`() {
        val names = listOf("Vol.2 Ch. 12.5", "Chapter 12", "Ch.11: The 7th")
        val numbers = ChapterRecognition.parseChapterNumbers("Title", names.map { Chapter(it, "m", -1.0, it) })
        assertEquals(listOf(12.5, 12.0, 11.0), numbers.map { ChapterRecognition.toDouble(it.chapter!!) })
    }
}
