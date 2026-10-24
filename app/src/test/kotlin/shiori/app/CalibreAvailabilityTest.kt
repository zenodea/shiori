package shiori.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import shiori.core.ExportRoute
import shiori.export.CalibreStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith

class CalibreAvailabilityTest {
    @Test
    fun `refresh detects installation after startup and removal before export`() = runBlocking {
        var installed = false
        var probes = 0
        val published = mutableListOf<CalibreStatus>()
        val availability = CalibreAvailability(
            probe = {
                probes++
                if (installed) CalibreStatus.Available("8", "/calibre/ebook-convert")
                else CalibreStatus.NotInstalled("Install Calibre")
            },
            onStatus = published::add,
        )
        assertIs<CalibreStatus.NotInstalled>(availability.refresh())
        installed = true
        assertIs<CalibreStatus.Available>(availability.refresh()) // USB route selected again.
        assertTrue(availability.canExport(ExportRoute.USB))
        installed = false
        assertFalse(availability.canExport(ExportRoute.USB)) // No cached success before enqueue.
        assertEquals(4, probes)
        assertIs<CalibreStatus.NotInstalled>(published.last())
        assertTrue(availability.canExport(ExportRoute.SEND_TO_KINDLE))
        assertEquals(4, probes) // EPUB does not depend on Calibre.
    }

    @Test
    fun `probe errors provide actionable guidance without breaking EPUB`() = runBlocking {
        val availability = CalibreAvailability({ error("probe failed") }, {})
        val status = assertIs<CalibreStatus.NotInstalled>(availability.refresh())
        assertTrue(status.helpText.contains("select USB again"))
        assertFalse(availability.canExport(ExportRoute.USB))
        assertTrue(availability.canExport(ExportRoute.SEND_TO_KINDLE))
    }

    @Test
    fun `cancellation is not converted to missing Calibre`() = runBlocking {
        var published = false
        val availability = CalibreAvailability({ throw CancellationException("closing") }, { published = true })
        assertFailsWith<CancellationException> { availability.refresh() }
        assertFalse(published)
    }
}
