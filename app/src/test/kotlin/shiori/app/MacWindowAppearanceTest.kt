package shiori.app

import java.awt.EventQueue
import javax.swing.JFrame
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Timeout
import kotlin.test.Test
import kotlin.test.assertEquals

class MacWindowAppearanceTest {
    @Test
    @Timeout(20)
    fun `native appearance follows light dark and light without showing a window`() {
        assumeTrue(MacWindowAppearance.supported)
        lateinit var frame: JFrame
        EventQueue.invokeAndWait {
            frame = JFrame("Shiori hidden titlebar probe")
            frame.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
            frame.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
            frame.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
            frame.setSize(400, 300)
            frame.addNotify() // Native peer only: never visible; leaves the user's app alone.
        }
        try {
            for (dark in listOf(false, true, false)) {
                MacWindowAppearance.apply(dark).getOrThrow()
                assertEquals(if (dark) "NSAppearanceNameDarkAqua" else "NSAppearanceNameAqua", MacWindowAppearance.currentName())
            }
        } finally { EventQueue.invokeAndWait { frame.dispose() } }
    }
}
