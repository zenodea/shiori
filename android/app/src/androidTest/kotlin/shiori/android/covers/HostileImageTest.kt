package shiori.android.covers

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import shiori.android.design.parts.Cover
import shiori.android.design.parts.CoverSource
import shiori.android.design.parts.LocalCoverLoader
import shiori.android.design.theme.ShioriTheme
import shiori.android.testing.png
import shiori.android.ui.repositories.IconLoader
import shiori.android.ui.repositories.LocalIconLoader
import shiori.android.ui.repositories.SourceIcon
import shiori.core.Manga
import java.io.File

/** Only a real screen refuses to draw what is too large, and closes the app. */
@RunWith(AndroidJUnit4::class)
class HostileImageTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun hugePicturesAreDrawnAsNone() {
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "hostile").apply { mkdirs() }
        val bomb = png(400, 150_000)
        val file = File(folder, "cover.jpg").apply { writeBytes(bomb) }
        val covers = AppCoverLoader { bomb }
        val icons = IconLoader(File(folder, "icons")) { png(200, 200_000) }
        val remote = CoverSource("Remote", remote = Manga(id = "m", sourceId = "1", title = "Remote", author = null, coverUrl = "https://a.example/b", url = "u"))
        compose.setContent {
            ShioriTheme(true) {
                CompositionLocalProvider(LocalCoverLoader provides covers, LocalIconLoader provides icons) {
                    Column {
                        Cover(CoverSource("Saved", file = file.path), Modifier.width(120.dp))
                        Cover(remote, Modifier.width(120.dp))
                        SourceIcon("Icon", "https://a.example/i.png")
                        Text("still here")
                    }
                }
            }
        }
        Thread.sleep(6_000)
        compose.waitForIdle()
        compose.onNodeWithText("still here").assertIsDisplayed()
        assertNull(covers.cached(remote))
        assertNull(icons.cached("https://a.example/i.png"))
    }
}
