package shiori.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import shiori.android.catalog.toRef
import shiori.android.design.layout.WindowLayout
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.rememberNavigator
import shiori.android.shell.AppRoot
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import shiori.android.testing.saveScreenshot
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class NavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val container = FakeContainer.forApp(ApplicationProvider.getApplicationContext(), delayMillis = 0)

    private fun start(layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        compose.setContent { App(layout, dark, fontScale) }
        compose.waitForIdle()
    }

    @Composable
    private fun App(layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) = TestWindow(layout, dark, fontScale) { AppRoot(container, rememberNavigator(Route.Shelf)) }

    private fun tab(name: String) = compose.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun back() = compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }

    /** Unfolded, the shelf shows the manga beside the covers; its second button opens the screen. */
    private fun openHarbor() {
        compose.onNode(hasText("Harbor of Paper Lanterns") and hasAnyAncestor(hasTestTag("shelf"))).performClick()
        if (compose.onAllNodesWithTag("detail").fetchSemanticsNodes().isNotEmpty()) compose.onNodeWithText("Get the other", substring = true).performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Aki Mori", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun walk() {
        tab("Browse").performClick().assertIsSelected()
        back()
        tab("Home").assertIsSelected()
        tab("Updates").performClick().assertIsSelected()
        tab("Downloads").performClick().assertIsSelected()
        compose.onNodeWithText("Up next").assertExists()
        tab("Library").performClick().assertIsSelected()
        openHarbor()
        compose.onNodeWithText("Read").performClick()
        compose.onNodeWithContentDescription("Chapter 001 Low Water").assertExists()
        compose.onNodeWithContentDescription("Reading settings").performClick()
        compose.onNodeWithText("Open source licences").performScrollTo().performClick()
        back()
        compose.onNodeWithText("Repositories and extensions").performScrollTo().performClick()
        back()
        back()
        compose.onNodeWithContentDescription("Reading settings").assertExists()
        back()
        back()
        tab("Library").assertIsSelected()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `every screen can be reached on the cover screen`() {
        start(Screens.cover)
        walk()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `every screen can be reached unfolded`() {
        start(Screens.inner)
        walk()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `the screen is restored after process death`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { App(Screens.cover) }
        compose.onNodeWithText("Moonlit Market").performClick()
        compose.onNodeWithText("Read").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription("Reading settings").assertIsDisplayed()
        back()
        compose.onNodeWithText("Read").assertIsDisplayed()
        back()
        tab("Library").assertIsSelected()
    }

    @Test @Config(qualifiers = Screens.COVER) fun coverDark() = shots("cover-dark", Screens.cover)
    @Test @Config(qualifiers = Screens.COVER) fun coverLight() = shots("cover-light", Screens.cover, dark = false)
    @Test @Config(qualifiers = Screens.COVER) fun coverLargeText() = shots("cover-large-text", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.PHONE) fun phone() = shots("phone", Screens.phone)
    @Test @Config(qualifiers = Screens.INNER) fun innerDark() = shots("inner-dark", Screens.inner)
    @Test @Config(qualifiers = Screens.INNER) fun innerLight() = shots("inner-light", Screens.inner, dark = false)
    @Test @Config(qualifiers = Screens.INNER) fun halfOpened() = shots("half-opened", Screens.halfOpened)

    private fun shots(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        start(layout, dark, fontScale)
        compose.saveScreenshot("$name-shelf")
        openHarbor()
        compose.saveScreenshot("$name-manga")
        back()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.saveScreenshot("$name-settings")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `an extension that ran is stopped by a restart, and nothing else can be done`() {
        var restarts = 0
        compose.setContent { TestWindow(Screens.cover) { AppRoot(container, onRestart = { restarts++ }) } }
        compose.onNodeWithText("Shiori restarts").assertDoesNotExist()
        runBlocking { container.sources.uninstallExtension("demo.harbor") }
        compose.waitForIdle()
        compose.onNodeWithText("Shiori restarts").assertIsDisplayed()
        back()
        compose.onNodeWithText("Shiori restarts").assertIsDisplayed()
        compose.onNodeWithText("Restart").performClick()
        compose.onNodeWithText("Restarting…").performClick()
        assertEquals(1, restarts)
    }

    /** What a tap on it does, without waiting for the screen to change in between. */
    private fun tap(matcher: SemanticsMatcher): () -> Unit {
        val action = compose.onNode(matcher).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        return { action() }
    }

    private lateinit var navigator: Navigator

    private fun startNavigating(layout: WindowLayout = Screens.cover) {
        compose.setContent {
            navigator = rememberNavigator(Route.Shelf)
            TestWindow(layout) { AppRoot(container, navigator) }
        }
        compose.waitForIdle()
    }

    private fun quickly(vararg taps: () -> Unit) {
        compose.runOnUiThread { taps.forEach { it() } }
        compose.waitForIdle()
    }

    private fun inShelf(title: String) = hasText(title) and hasAnyAncestor(hasTestTag("shelf"))

    @Test @Config(qualifiers = Screens.COVER) fun `two quick taps open one screen`() {
        startNavigating()
        quickly(tap(inShelf("Moonlit Market")), tap(inShelf("Harbor of Paper Lanterns")), tap(hasContentDescription("Settings")), tap(hasText("Browse")))
        assertEquals(Route.Manga(Demo.market.toRef()), navigator.current)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Ren Sato", substring = true).fetchSemanticsNodes().isNotEmpty() }
        quickly(tap(hasText("Read")), tap(hasContentDescription("Back")))
        assertEquals(Route.Reader(Demo.market.toRef(), "${Demo.market.id}:1"), navigator.current)
        back()
        back()
        assertEquals(Route.Shelf, navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a double tap on back goes back once`() {
        startNavigating()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Open source licences").performScrollTo().performClick()
        later(2_000)
        val back = tap(hasContentDescription("Back"))
        quickly(back, back)
        assertEquals(Route.Settings, navigator.current)
    }

    private fun later(millis: Long) = ShadowSystemClock.advanceBy(Duration.ofMillis(millis))

    @Test @Config(qualifiers = Screens.COVER) fun `a second tap on back just after the screen came back is not for that screen`() {
        startNavigating()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Open source licences").performScrollTo().performClick()
        later(2_000)
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(Route.Settings, navigator.current)
        later(650)
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(Route.Settings, navigator.current)
        later(100)
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(Route.Shelf, navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a second tap on back does not leave the screen whose text it closed`() {
        startNavigating()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Open source licences").performScrollTo().performClick()
        compose.onNodeWithText("Compose", substring = true).performClick()
        later(2_000)
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Open source licences").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(Route.Licences, navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `the system's back is never ignored`() {
        startNavigating()
        compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithText("Open source licences").performScrollTo().performClick()
        back()
        back()
        assertEquals(Route.Shelf, navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `sections still follow quick taps`() {
        startNavigating()
        quickly(tap(hasText("Browse")), tap(hasText("Home")))
        assertEquals(Route.Home, navigator.current)
    }

    @Test fun `the layout is not mirrored without translations`() {
        val app = ApplicationProvider.getApplicationContext<android.content.Context>().applicationInfo
        assertEquals(0, app.flags and android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL)
    }
}
