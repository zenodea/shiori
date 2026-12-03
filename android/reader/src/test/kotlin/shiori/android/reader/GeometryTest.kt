package shiori.android.reader

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.junit.Test
import shiori.android.design.layout.Hinge
import shiori.android.design.layout.WindowLayout
import shiori.android.testing.Screens
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GeometryTest {
    private val density = Density(1f)
    private val portrait = IntSize(1000, 1500)

    private fun frame(layout: WindowLayout, twoPages: Boolean = true, rightToLeft: Boolean = true) =
        readerFrame(layout, twoPages, rightToLeft, density)

    private fun hinge(left: Int, top: Int, right: Int, bottom: Int, vertical: Boolean, separating: Boolean) =
        Hinge(DpRect(left.dp, top.dp, right.dp, bottom.dp), vertical, separating)

    @Test fun `page one is alone, then pairs, landscape pages alone`() {
        assertEquals(listOf(0..0, 1..2, 3..4, 5..5), sheets(6, true, -1) { false })
        assertEquals(listOf(0..0, 1..1, 2..2, 3..4, 5..5), sheets(6, true, -1) { it == 2 })
        assertEquals(listOf(0..0, 1..1, 2..2), sheets(3, false, -1) { false })
        assertEquals(emptyList(), sheets(0, true, -1) { false })
    }

    @Test fun `a sheet starts where the current one does`() {
        // Page 37 turned out to be landscape after the reader jumped to 40 and 41.
        val sheets = sheets(50, true, 39) { it == 36 }
        assertTrue(39..40 in sheets)
        assertEquals((0 until 50).toList(), sheets.flatten())
    }

    @Test fun `spreads are for wide and unfolded windows`() {
        assertFalse(frame(Screens.cover).isSpread)
        assertFalse(frame(Screens.phone).isSpread)
        assertTrue(frame(Screens.inner).isSpread)
        assertTrue(frame(WindowLayout(DpSize(844.dp, 390.dp))).isSpread)
        assertFalse(frame(Screens.inner, twoPages = false).isSpread)
        // Unfolded, taller than wide.
        val tall = WindowLayout(DpSize(673.dp, 841.dp), hinge(336, 0, 336, 841, vertical = true, separating = false))
        assertTrue(frame(tall).isSpread)
        assertFalse(frame(WindowLayout(DpSize(720.dp, 960.dp), hinge(0, 480, 720, 480, vertical = false, separating = false))).isSpread)
    }

    @Test fun `the halves of a spread meet at the hinge`() {
        val gap = WindowLayout(DpSize(1000.dp, 720.dp), hinge(490, 0, 510, 720, vertical = true, separating = true))
        val (first, second) = frame(gap).place(1..2, rightToLeft = true) { portrait }
        assertEquals(IntRect(510, 0, 990, 720), first.rect)
        assertEquals(IntRect(10, 0, 490, 720), second.rect)
        assertEquals(IntRect(10, 0, 490, 720), frame(gap).place(1..2, rightToLeft = false) { portrait }[0].rect)
    }

    @Test fun `a lone page is on the side reading starts from, a landscape page fills the spread`() {
        assertEquals(480, frame(Screens.inner).place(0..0, rightToLeft = true) { portrait }.single().rect.left)
        assertEquals(480, frame(Screens.inner).place(0..0, rightToLeft = false) { portrait }.single().rect.right)
        assertEquals(IntRect(0, 40, 960, 680), frame(Screens.inner).place(3..3, true) { IntSize(1500, 1000) }.single().rect)
    }

    @Test fun `tabletop shows pages above the hinge`() {
        val tabletop = WindowLayout(DpSize(720.dp, 960.dp), hinge(0, 480, 720, 480, vertical = false, separating = true))
        assertEquals(IntSize(720, 480), frame(tabletop).size)
        assertTrue(frame(tabletop).isSpread)
    }

    @Test fun `one page never lies across a bent screen`() {
        assertEquals(IntRect(480, 0, 960, 720), frame(Screens.halfOpened, twoPages = false).bounds)
        assertEquals(IntRect(0, 0, 480, 720), frame(Screens.halfOpened, twoPages = false, rightToLeft = false).bounds)
        assertEquals(IntRect(0, 0, 960, 720), frame(Screens.inner, twoPages = false).bounds)
    }

    @Test fun `pages fit and keep their shape`() {
        assertEquals(IntSize(470, 705), fit(portrait, IntSize(470, 744)))
        assertEquals(IntSize(1, 744), fit(IntSize(1, 100_000), IntSize(470, 744)))
    }
}
