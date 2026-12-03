package shiori.android.ui.home

import androidx.compose.ui.test.assert
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import kotlin.test.assertTrue
import androidx.compose.ui.test.performScrollTo
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.catalog.toRef
import shiori.android.design.layout.WindowLayout
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.fake.FakeDownloads
import shiori.android.kept.ReadingPlace
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.rememberNavigator
import shiori.android.shell.AppRoot
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import shiori.android.testing.saveScreenshot
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class HomeScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var navigator: Navigator
    private val container = FakeContainer.forApp(ApplicationProvider.getApplicationContext(), delayMillis = 0)

    private fun start(layout: WindowLayout, of: FakeContainer = container, dark: Boolean = true, fontScale: Float = 1f) {
        compose.setContent {
            navigator = rememberNavigator()
            TestWindow(layout, dark, fontScale) { AppRoot(of, navigator) }
        }
        compose.waitForIdle()
    }

    private fun reading() {
        container.shelf.read(Demo.market.toRef(), ReadingPlace("${Demo.market.id}:5", "Five", 5.0, 18.0, 4, 18, 2, 20, at = 1))
        container.shelf.read(Demo.harbor.toRef(), ReadingPlace("${Demo.harbor.id}:12", "Twelve", 12.0, 42.0, 11, 42, 7, 24, at = 2))
    }

    private fun tab(name: String) = compose.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    private fun onHome(text: String) = compose.onNode(hasText(text, substring = true) and hasAnyAncestor(hasTestTag("home")))

    @Test @Config(qualifiers = Screens.COVER) fun `goes on at the page`() {
        reading()
        start(Screens.cover)
        compose.onNodeWithText("Continue").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:12", 7), navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a held card can be removed`() {
        reading()
        start(Screens.cover)
        onHome("Harbor of Paper Lanterns").performTouchInput { longClick() }
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertNull(container.shelf.state.value!![Demo.harbor.toRef()])
    }

    @Test @Config(qualifiers = Screens.COVER) fun `downloads lead to all of them`() {
        start(Screens.cover)
        onHome("Downloading 7 of 12").performClick()
        assertEquals(Route.Activity, navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `with nothing it leads to Browse`() {
        start(Screens.cover, FakeContainer(downloads = FakeDownloads()))
        compose.onNodeWithText("Nothing to read yet").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `another section and back starts at the top`() {
        reading()
        start(Screens.cover)
        val top = { onHome("Continue").fetchSemanticsNode().boundsInRoot.top }
        val before = top()
        compose.onNode(hasText("Not started yet")).performScrollTo()
        assertTrue(top() < before)
        tab("Library").performClick()
        compose.waitForIdle()
        tab("Home").performClick()
        compose.waitForIdle()
        assertEquals(before, top())
    }

    private fun updates() {
        val chapters = Demo.chapters(Demo.harbor)
        container.shelf.add(Demo.harbor.toRef())
        container.updates.listed(Demo.harbor.toRef(), chapters.filter { it.number <= 39 })
        container.updates.listed(Demo.harbor.toRef(), chapters)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `the number of new chapters goes away once they were looked at`() {
        updates()
        start(Screens.cover)
        tab("Updates").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "3 new"))
        tab("Updates").performClick()
        compose.onNodeWithText("Chapter 42", substring = true).assertIsDisplayed()
        compose.saveScreenshot("updates-cover-dark")
        tab("Home").performClick()
        compose.waitForIdle()
        tab("Updates").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        tab("Updates").performClick()
        compose.onNodeWithText("Chapter 42", substring = true).performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:42"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.INNER) fun updatesInner() {
        updates()
        start(Screens.inner)
        tab("Updates").performClick()
        compose.saveScreenshot("updates-inner-dark")
    }

    @Test @Config(qualifiers = Screens.COVER) fun updatesLarge() {
        updates()
        start(Screens.cover, fontScale = 2f)
        tab("Updates").performClick()
        compose.saveScreenshot("updates-cover-large")
    }

    @Test @Config(qualifiers = Screens.COVER) fun coverDark() = shot("cover-dark", Screens.cover)
    @Test @Config(qualifiers = Screens.COVER) fun coverLight() = shot("cover-light", Screens.cover, dark = false)
    @Test @Config(qualifiers = Screens.COVER) fun coverLarge() = shot("cover-large", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.INNER) fun innerDark() = shot("inner-dark", Screens.inner)
    @Test @Config(qualifiers = Screens.INNER) fun halfOpened() = shot("half-opened", Screens.halfOpened)

    private fun shot(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        reading()
        start(layout, dark = dark, fontScale = fontScale)
        compose.saveScreenshot("home-$name")
    }
}
