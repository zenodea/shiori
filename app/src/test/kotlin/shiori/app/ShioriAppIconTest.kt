package shiori.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ShioriAppIconTest {
    @Test
    fun `renders svg icon as png for window and taskbar`() {
        val icon = renderShioriAppIcon()

        assertEquals(256, icon.taskbarImage.width)
        assertEquals(256, icon.taskbarImage.height)
        assertTrue(icon.taskbarImage.getRGB(128, 128) ushr 24 > 0)
        assertNotNull(icon.painter)
    }
}
