package shiori.android.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.design.parts.Badge
import shiori.android.design.parts.Cover
import shiori.android.design.parts.CoverLoader
import shiori.android.design.parts.CoverSource
import shiori.android.design.parts.LocalCoverLoader
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.LetterTile
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.ProgressBar
import shiori.android.design.parts.Radius
import shiori.android.design.parts.RowNumber
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.SearchField
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.SectionLabel
import shiori.android.design.parts.SegmentedControl
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SkeletonRows
import shiori.android.design.parts.SwitchRow
import shiori.android.design.parts.TextAction
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriWindow
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import shiori.android.testing.saveScreenshot

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = Screens.PHONE)
class PartsTest {
    @get:Rule val compose = createComposeRule()

    @Composable
    private fun Gallery() = ShioriWindow {
        var order by remember { mutableStateOf("popular") }
        var wifi by remember { mutableStateOf(true) }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ScreenHeader("Parts", onBack = {}, actions = { ShioriIconButton(ShioriIcons.Sliders, "Settings", {}) })
            SearchField(rememberTextFieldState(), "Search manga")
            SegmentedControl(listOf("popular" to "Popular", "latest" to "Latest"), order, { order = it }, "Order")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Cover(CoverSource("Quiet Engine"), Modifier.width(76.dp))
                Cover(CoverSource("Moonlit Market"), Modifier.width(76.dp), ring = true)
                LetterTile("Hoshi")
                Badge(2)
            }
            PrimaryButton("Read", {}, icon = ShioriIcons.Book)
            SecondaryButton("Download the other 12", {}, icon = ShioriIcons.Download)
            SectionLabel("Finished", trailing = { TextAction("Clear finished", {}) })
            Column(Modifier.surface(Radius.group)) {
                SwitchRow("Download on Wi-Fi only", wifi, { wifi = it })
                ListRow("Storm Glass", selected = true, onClick = {}, leading = { RowNumber("031") }, trailing = {
                    Icon(ShioriIcons.Check, "On this phone", Modifier.padding(end = 14.dp), tint = Shiori.colors.accentText)
                })
            }
            ProgressBar(0.58f)
            SkeletonRows(1)
        }
    }

    @Test fun `controls react and say what they are`() {
        compose.setContent { TestWindow(Screens.phone) { Gallery() } }
        compose.onNodeWithText("Latest").performClick()
        compose.onNodeWithText("Latest").assertIsSelected()
        compose.onNodeWithText("Download on Wi-Fi only").performScrollTo().assertIsOn().performClick().assertIsOff()
    }

    @Test fun `touch targets are at least 48dp`() {
        compose.setContent { TestWindow(Screens.phone) { Gallery() } }
        compose.onNodeWithContentDescription("Settings").assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        for (text in listOf("Popular", "Clear finished", "Read", "Download on Wi-Fi only")) {
            compose.onNodeWithText(text).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test fun `a cover already in memory is shown at once and asked for in its size`() {
        val asked = ArrayList<Int>()
        val loader = object : CoverLoader {
            override fun cached(source: CoverSource) = ImageBitmap(10, 14)
            override suspend fun load(source: CoverSource, widthPx: Int) = ImageBitmap(200, 280).also { asked += widthPx }
        }
        compose.setContent {
            TestWindow(Screens.phone) {
                CompositionLocalProvider(LocalCoverLoader provides loader) { Cover(CoverSource("Quiet Engine", remote = 1), Modifier.width(200.dp)) }
            }
        }
        compose.waitForIdle()
        assertEquals(listOf(200), asked)
        compose.onNodeWithText("Q").assertDoesNotExist()
    }

    @Test fun `the search key leaves the focus where it is when a real keyboard is used`() {
        var searches = 0
        lateinit var modes: InputModeManager
        compose.setContent {
            modes = LocalInputModeManager.current
            TestWindow(Screens.phone) {
                Column {
                    ShioriIconButton(ShioriIcons.Sliders, "Settings", {})
                    SearchField(rememberTextFieldState("moon"), "Search manga") { searches++ }
                }
            }
        }
        val field = compose.onNodeWithContentDescription("Search manga")
        field.performClick()
        compose.runOnIdle { modes.requestInputMode(InputMode.Keyboard) }
        field.performImeAction()
        field.assertIsFocused()
        assertEquals(1, searches)
    }

    @Test fun dark() = shot("parts-dark", dark = true)
    @Test fun light() = shot("parts-light", dark = false)
    @Test fun largeText() = shot("parts-large-text", dark = true, fontScale = 2f)

    private fun shot(name: String, dark: Boolean, fontScale: Float = 1f) {
        compose.setContent { TestWindow(Screens.phone, dark, fontScale) { Gallery() } }
        compose.saveScreenshot(name)
    }
}
