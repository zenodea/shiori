package shiori.android.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.design.layout.Hinge
import shiori.android.design.layout.PaneSplit
import shiori.android.design.layout.TwoPane
import shiori.android.design.layout.WindowLayout
import shiori.android.design.layout.splitPanes
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class LayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `panes split at the fold, in the layout's own coordinates`() {
        // A layout that starts 88 px into the window, fold at 480.
        assertEquals(PaneSplit(392, 0, 480), splitPanes(total = 872, origin = 88, hinge = 480..480, fraction = 0.5f))
        assertEquals(PaneSplit(380, 20, 472), splitPanes(total = 872, origin = 88, hinge = 468..488, fraction = 0.5f))
    }

    @Test fun `panes split at the fraction when the fold is absent or outside`() {
        assertEquals(PaneSplit(400, 0, 600), splitPanes(1000, 0, null, 0.4f))
        assertEquals(PaneSplit(400, 0, 600), splitPanes(1000, 0, 1200..1200, 0.4f))
    }

    @Test fun `layouts follow the window, not the device`() {
        fun window(w: Int, h: Int, hinge: Hinge? = null) = WindowLayout(DpSize(w.dp, h.dp), hinge)
        val vertical = Hinge(DpRect(480.dp, 0.dp, 480.dp, 720.dp), isVertical = true, isSeparating = false)
        val horizontal = Hinge(DpRect(0.dp, 480.dp, 720.dp, 480.dp), isVertical = false, isSeparating = false)
        assertFalse(window(470, 742).useRail || window(470, 742).twoPane)
        assertTrue(window(960, 720, vertical).useRail && window(960, 720, vertical).twoPane)
        assertTrue(window(720, 960, horizontal).useRail)
        assertFalse(window(720, 960, horizontal).twoPane)
        assertTrue(window(720, 960, horizontal.copy(isSeparating = true)).twoPane)
        // A phone on its side is wide but too short for two panes.
        assertFalse(window(915, 412).twoPane)
        assertTrue(window(915, 412).isShort)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `the second pane starts right of the fold next to the rail`() {
        compose.setContent {
            TestWindow(Screens.halfOpened) {
                Row {
                    Spacer(Modifier.width(88.dp))
                    TwoPane(
                        { Box(Modifier.fillMaxSize().testTag("first")) },
                        { Box(Modifier.fillMaxSize().testTag("second")) },
                        fraction = 0.3f,
                    )
                }
            }
        }
        assertEquals(480f, compose.onNodeWithTag("first").getBoundsInRoot().right.value, 1f)
        assertEquals(480f, compose.onNodeWithTag("second").getBoundsInRoot().left.value, 1f)
    }
}
