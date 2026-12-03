package shiori.android.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import shiori.android.design.layout.WindowLayout
import shiori.android.design.theme.ShioriWindow
import shiori.android.nav.Navigator
import shiori.android.nav.rememberNavigator
import shiori.android.testing.TestWindow
import java.io.File

@RunWith(RobolectricTestRunner::class)
abstract class ScreenTestBase {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    protected lateinit var navigator: Navigator

    /** Change it to fold or unfold. */
    protected var layout by mutableStateOf(shiori.android.testing.Screens.phone)

    protected fun show(layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f, content: @Composable (Navigator) -> Unit) {
        this.layout = layout
        compose.setContent { Window(dark, fontScale, content) }
        compose.waitForIdle()
    }

    @Composable
    protected fun Window(dark: Boolean = true, fontScale: Float = 1f, content: @Composable (Navigator) -> Unit) = TestWindow(layout, dark, fontScale) {
        navigator = rememberNavigator()
        ShioriWindow { content(navigator) }
    }

    /** A dialog is a window of its own, so it is all that shows of the screen. */
    protected fun screenshot(name: String) {
        compose.waitForIdle()
        val dir = File(System.getProperty("shiori.screenshots") ?: return).apply { mkdirs() }
        val dialogs = compose.onAllNodes(isDialog())
        val bitmap = (if (dialogs.fetchSemanticsNodes().isEmpty()) compose.onAllNodes(isRoot()).onFirst() else dialogs.onFirst()).captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
