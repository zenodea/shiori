package shiori.android.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ZoomTest {
    private val view = Size(400f, 800f)
    private fun zoom(content: Rect = Rect(0f, 100f, 400f, 700f)) = Zoom().apply { measure(view, content) }

    @Test fun `zooms around the fingers and stays in view`() {
        val zoom = zoom()
        zoom.zoomBy(2f, Offset(100f, 400f))
        assertEquals(2f, zoom.scale)
        assertEquals(Offset(-100f, -400f), zoom.pan)
        zoom.panBy(Offset(5000f, 5000f))
        assertEquals(Offset(0f, -200f), zoom.pan)
        zoom.zoomBy(0.01f, Offset.Zero)
        assertEquals(1f, zoom.scale)
        assertEquals(Offset.Zero, zoom.pan)
    }

    @Test fun `knows its edges`() {
        val zoom = zoom()
        assertTrue(zoom.atEdge(movingRight = true) && zoom.atEdge(movingRight = false))
        zoom.zoomBy(2f, Offset(200f, 400f))
        assertFalse(zoom.atEdge(movingRight = true))
        zoom.panBy(Offset(5000f, 0f))
        assertTrue(zoom.atEdge(movingRight = true))
        assertFalse(zoom.atEdge(movingRight = false))
    }

    @Test fun `a page in one half of a spread does not jump when zooming starts`() {
        val zoom = zoom(Rect(200f, 0f, 400f, 300f))
        zoom.zoomBy(1.001f, Offset(300f, 100f))
        assertEquals(0f, zoom.pan.x, 1f)
        assertEquals(0f, zoom.pan.y, 1f)
    }

    @Test fun `a very tall strip can be zoomed to the full width`() {
        val zoom = zoom(Rect(180f, 0f, 220f, 800f))
        zoom.zoomBy(100f, Offset(200f, 0f))
        assertTrue(zoom.scale >= 10f)
    }
}
