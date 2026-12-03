package shiori.android.ui.browse

import org.junit.Test
import shiori.core.Source
import java.time.Duration
import kotlin.test.assertEquals

class SourceLogicTest {
    @Test fun `one chip per extension and name, the chosen language first`() {
        val groups = listOf(
            Source("1", "A", "en", extensionPackageName = "a"),
            Source("2", "A", "es", extensionPackageName = "a"),
            Source("3", "A", "en", extensionPackageName = "b"),
        ).grouped()
        assertEquals(listOf(2, 1), groups.map { it.sources.size })
        assertEquals("2", groups[0].source("es").id)
        assertEquals("1", groups[0].source("fr").id)
        assertEquals("3", groups[1].source("es").id)
    }

    @Test fun `waits read naturally`() {
        assertEquals("1 second", Duration.ofMillis(10).inWords())
        assertEquals("45 seconds", Duration.ofSeconds(45).inWords())
        assertEquals("2 minutes", Duration.ofSeconds(91).inWords())
        assertEquals("2 hours", Duration.ofMinutes(95).inWords())
    }

    @Test fun `columns meet at the fold or in the middle`() {
        assertEquals(376, leftColumn(total = 848, origin = 92, gap = 32, fold = 484, min = 200))
        assertEquals(408, leftColumn(total = 848, origin = 92, gap = 32, fold = null, min = 200))
        // A fold that would leave no room for a column.
        assertEquals(408, leftColumn(total = 848, origin = 92, gap = 32, fold = 150, min = 200))
    }
}
