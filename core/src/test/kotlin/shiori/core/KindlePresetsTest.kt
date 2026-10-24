package shiori.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KindlePresetsTest {
    @Test
    fun `default is the only tested model`() {
        assertEquals("kindle-2024", KindlePresets.default.id)
        assertEquals(SupportTier.TESTED, KindlePresets.default.supportTier)
        assertEquals(listOf(KindlePresets.default), KindlePresets.all.filter { it.supportTier == SupportTier.TESTED })
    }

    @Test
    fun `picker labels are family and year`() {
        assertEquals("Kindle (basic) — 2024", KindlePresets.default.displayName)
        assertTrue(KindlePresets.all.all { it.displayName == "${it.family} — ${it.year}" })
    }

    @Test
    fun `preset ids are unique and full device table is represented`() {
        assertEquals(35, KindlePresets.all.size)
        assertEquals(KindlePresets.all.size, KindlePresets.all.map { it.id }.toSet().size)
        assertTrue(KindlePresets.all.any { it.id == "kindle-dx-2009" })
        assertTrue(KindlePresets.all.any { it.id == "scribe-no-front-light-2026" })
        assertTrue(KindlePresets.all.any { it.id == "paperwhite-signature-2026" && it.supportTier == SupportTier.EXPERIMENTAL })
        assertTrue(KindlePresets.all.any { it.id == "colorsoft-signature-2026" && it.supportTier == SupportTier.EXPERIMENTAL })
    }
}
