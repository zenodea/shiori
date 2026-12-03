package shiori.android.sources

import org.junit.Assert.assertEquals
import org.junit.Test

class CoverQualityTest {
    private fun choice(vararg labels: String) = SourcePreferences.middleQuality(labels.toList(), labels.map { "value of $it" })?.removePrefix("value of ")

    @Test fun `the middle of three or more, else the lowest`() {
        // MangaDex.
        assertEquals("Medium", choice("Original", "Medium", "Low"))
        assertEquals("Medium", choice("Low", "Medium", "High"))
        assertEquals("Small", choice("Original", "Large", "Small", "Data saver"))
        assertEquals("Small", choice("Low", "Small", "Large", "Original"))
        assertEquals("Low", choice("High", "Low"))
        assertEquals("Low", choice("Low", "High"))
        assertEquals("256", choice("Original", "256"))
        assertEquals("Original", choice("Original"))
        assertEquals(null, choice())
    }
}
