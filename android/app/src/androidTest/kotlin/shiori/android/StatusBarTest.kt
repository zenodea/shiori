package shiori.android

import android.content.pm.ActivityInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.core.view.WindowCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import shiori.android.settings.ThemeMode
import kotlin.test.assertEquals

/** The app's theme, not the phone's, decides the colour of the status bar icons, also after a rotation or a fold. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class StatusBarTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val settings get() = (compose.activity.application as ShioriApplication).container.settings

    @After fun systemTheme() = use(ThemeMode.SYSTEM)

    @Test fun iconsFollowTheAppsThemeAfterARotation() {
        compose.waitUntilAtLeastOneExists(hasText("Downloaded"), 10_000)
        for ((theme, lightBars) in listOf(ThemeMode.DARK to false, ThemeMode.LIGHT to true)) {
            use(theme)
            compose.waitUntil(5_000) { hasLightBars() == lightBars }
            for (orientation in listOf(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)) {
                val before = compose.activity.resources.configuration.orientation
                compose.runOnUiThread { compose.activity.requestedOrientation = orientation }
                if (orientation == ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE) {
                    compose.waitUntil(5_000) { compose.activity.resources.configuration.orientation != before }
                }
                compose.waitForIdle()
                Thread.sleep(500)
                assertEquals(lightBars, hasLightBars(), "$theme, orientation $orientation")
            }
        }
    }

    private fun use(theme: ThemeMode) = runBlocking { settings.update { it.copy(theme = theme) } }

    private fun hasLightBars(): Boolean = compose.runOnUiThread {
        compose.activity.window.let { WindowCompat.getInsetsController(it, it.decorView).isAppearanceLightStatusBars }
    }
}
