package shiori.android.ui.shelf

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.awaitCancellation
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.catalog.toRef
import shiori.android.design.layout.WindowLayout
import shiori.android.di.AppContainer
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.fake.FakeDownloads
import shiori.android.fake.FakeSources
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.rememberNavigator
import shiori.android.shell.AppRoot
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import shiori.android.testing.saveScreenshot
import shiori.core.Chapter
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.SourcesFacade
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ShelfScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var navigator: Navigator

    private fun demo() = FakeContainer.forApp(ApplicationProvider.getApplicationContext(), delayMillis = 0)

    @Composable
    private fun App(layout: WindowLayout, container: AppContainer, dark: Boolean = true, fontScale: Float = 1f) {
        navigator = rememberNavigator(Route.Shelf)
        TestWindow(layout, dark, fontScale) { AppRoot(container, navigator) }
    }

    private fun start(layout: WindowLayout, container: AppContainer = demo(), dark: Boolean = true, fontScale: Float = 1f) {
        compose.setContent { App(layout, container, dark, fontScale) }
        compose.waitForIdle()
    }

    private fun cover(title: String) = compose.onNode(hasText(title) and hasAnyAncestor(hasTestTag("shelf")))

    private fun search(text: String) = compose.onNode(hasSetTextAction()).performTextInput(text)

    @Test @Config(qualifiers = Screens.COVER) fun `shows what is saved and opens it`() {
        start(Screens.cover)
        compose.onNodeWithText("30 chapters", substring = true).assertIsDisplayed()
        compose.onNode(hasTestTag("shelf")).performScrollToNode(hasContentDescription("Downloading 7 of 12", substring = true))
        compose.onNode(hasContentDescription("Downloading 7 of 12", substring = true)).assertExists()
        compose.onNode(hasTestTag("shelf")).performScrollToNode(hasText("Moonlit Market"))
        cover("Moonlit Market").performClick()
        assertEquals(Route.Manga(Demo.market.toRef()), navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `search filters by title and author`() {
        start(Screens.cover)
        search("kudo")
        cover("Salt and Starlings").assertIsDisplayed()
        compose.onAllNodesWithText("Moonlit Market", substring = true).assertCountEquals(0)
        search(" nothing")
        compose.onNodeWithText("No match").assertIsDisplayed()
        compose.saveScreenshot("shelf-no-match")
        compose.onNode(hasText("Clear search") and hasClickAction()).performClick()
        cover("Moonlit Market").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a finished manga goes to the hidden list and can come back`() {
        val container = demo()
        start(Screens.cover, container)
        cover("Moonlit Market").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitUntil(3_000) { container.shelf.state.value!!.manga.any { it.done } }
        compose.mainClock.advanceTimeBy(200)
        compose.saveScreenshot("shelf-finishing")
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        cover("Moonlit Market").assertDoesNotExist()
        compose.onNode(hasTestTag("shelf")).performScrollToNode(hasText("Finished"))
        compose.onNodeWithText("Finished").performClick()
        compose.onNode(hasTestTag("shelf")).performScrollToNode(hasText("Moonlit Market"))
        compose.saveScreenshot("shelf-finished")
        cover("Moonlit Market").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()
        assertEquals(0, container.shelf.state.value!!.manga.count { it.done })
        compose.onNodeWithText("Finished").assertDoesNotExist()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `search survives process death`() {
        val restoration = StateRestorationTester(compose)
        val container = demo()
        restoration.setContent { App(Screens.cover, container) }
        search("moon")
        restoration.emulateSavedInstanceStateRestore()
        compose.onAllNodesWithText("Harbor of Paper Lanterns", substring = true).assertCountEquals(0)
        cover("Moonlit Market").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `an empty shelf leads to Browse`() {
        start(Screens.cover, FakeContainer(downloads = FakeDownloads()))
        compose.onNodeWithText("Your library is empty").assertIsDisplayed()
        compose.saveScreenshot("shelf-empty")
        compose.onNode(hasText("Browse") and hasClickAction() and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        assertEquals(Route.Browse, navigator.section)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a first download is in the library at once`() {
        start(Screens.cover, FakeContainer(downloads = FakeDownloads(items = FakeDownloads.demo().items.value)))
        compose.onNode(hasContentDescription("Downloading 7 of 12", substring = true)).assertExists()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `what was added is there without downloads, and the filters tell them apart`() {
        val container = demo()
        container.shelf.add(Demo.harbor.copy(id = "new", url = "/new", title = "Just Added").toRef())
        start(Screens.cover, container)
        cover("Just Added").assertExists()
        compose.onNodeWithText("Not downloaded").performClick()
        cover("Just Added").assertIsDisplayed()
        compose.onAllNodesWithText("Moonlit Market", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Downloaded").performClick()
        cover("Moonlit Market").assertIsDisplayed()
        compose.onAllNodesWithText("Just Added", substring = true).assertCountEquals(0)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `unfolded, a tap selects and the detail follows`() {
        start(Screens.inner)
        compose.onNodeWithText("30 of 42 on this phone").assertIsDisplayed()
        compose.onNodeWithText("Get the other 12").assertIsDisplayed()
        cover("Moonlit Market").performClick().assertIsSelected()
        compose.onNodeWithText("18 of 18 on this phone").assertIsDisplayed()
        compose.onNodeWithText("All chapters").assertIsDisplayed()
        compose.onNode(hasText("017") and hasAnyAncestor(hasTestTag("detail"))).performClick()
        assertEquals(Route.Reader(Demo.market.toRef(), "${Demo.market.id}:17"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `chapters the source dropped are not counted as missing`() {
        val sources = object : shiori.engine.SourcesFacade by FakeSources() {
            override suspend fun chapters(mangaId: String) = Demo.chapters(Demo.harbor).filter { it.number > 29 }
        }
        start(Screens.inner, FakeContainer(sources))
        compose.onNodeWithText("30 of 42 on this phone").assertIsDisplayed()
        compose.onNodeWithText("Get the other 12").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `Read does not wait for the source`() {
        val sources = object : shiori.engine.SourcesFacade by FakeSources() {
            override suspend fun chapters(mangaId: String): List<shiori.core.Chapter> = kotlinx.coroutines.awaitCancellation()
        }
        start(Screens.inner, FakeContainer(sources))
        compose.onNodeWithText("30 on this phone").assertIsDisplayed()
        compose.onNodeWithText("Read").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:1"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `Read opens what is on the device, not what the source lists before it`() {
        val downloads = FakeDownloads().apply { save(Demo.harbor, Demo.chapters(Demo.harbor).filter { it.number in 5.0..9.0 }) }
        start(Screens.inner, FakeContainer(downloads = downloads))
        compose.onNodeWithText("5 of 42 on this phone").assertIsDisplayed()
        compose.onNodeWithText("Read").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:5"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `the rest is one tap away`() {
        start(Screens.inner)
        compose.onNodeWithText("Get the other 12").performClick()
        assertEquals(Route.Manga(Demo.harbor.toRef()), navigator.current)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Download the other 11").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test @Config(qualifiers = Screens.INNER) fun `offline the detail says what is here`() {
        val sources = FakeSources().apply { failure = EngineException(EngineError.NetworkUnavailable) }
        start(Screens.inner, FakeContainer(sources))
        compose.onNodeWithText("30 on this phone").assertIsDisplayed()
        compose.onNodeWithText("All chapters").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `the detail learns what the source lists when the network returns`() {
        val failure = EngineException(EngineError.NetworkUnavailable)
        val base = FakeSources()
        val container = FakeContainer(object : SourcesFacade by base {
            var calls = 0
            override suspend fun chapters(mangaId: String): List<Chapter> =
                if (mangaId != Demo.harbor.id) throw failure
                // One that fails, one that hangs, then the answer.
                else when (calls++) { 0 -> throw failure; 1 -> awaitCancellation(); 2 -> base.chapters(mangaId); else -> error("Asked too often") }
        })
        start(Screens.inner, container)
        compose.onNodeWithText("All chapters").assertIsDisplayed()
        container.networkReturns.value++
        compose.waitForIdle()
        compose.onNodeWithText("All chapters").assertIsDisplayed()
        container.networkReturns.value++
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Get the other 12").fetchSemanticsNodes().isNotEmpty() }
        container.networkReturns.value++
        compose.waitForIdle()
        compose.onNodeWithText("Get the other 12").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `folding keeps the selection`() {
        var layout by mutableStateOf(Screens.inner)
        val container = demo()
        compose.setContent { App(layout, container) }
        cover("Moonlit Market").performClick()
        compose.runOnUiThread { layout = Screens.cover }
        compose.waitForIdle()
        compose.runOnUiThread { layout = Screens.inner }
        compose.waitForIdle()
        cover("Moonlit Market").assertIsSelected()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `search, scroll and selection survive folding and then process death`() {
        var layout by mutableStateOf(Screens.inner)
        val many = (1..60).map { number ->
            val manga = Demo.harbor.copy(id = "m$number", url = "/m$number", title = "Manga ${number.toString().padStart(2, '0')}")
            Demo.savedManga().first().copy(manga = manga)
        }
        val container = FakeContainer(downloads = FakeDownloads(many))
        val restoration = StateRestorationTester(compose)
        restoration.setContent { App(layout, container) }
        search("Manga")
        cover("Manga 02").performClick()
        compose.onNode(hasTestTag("shelf")).performScrollToNode(hasText("Manga 41"))
        for (next in listOf(Screens.cover, Screens.inner)) {
            compose.runOnUiThread { layout = next }
            compose.waitForIdle()
            compose.onNode(hasSetTextAction()).assert(hasText("Manga"))
            cover("Manga 01").assertDoesNotExist()
        }
        compose.runOnUiThread { layout = Screens.cover }
        compose.waitForIdle()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(hasSetTextAction()).assert(hasText("Manga"))
        cover("Manga 01").assertDoesNotExist()
        compose.runOnUiThread { layout = Screens.inner }
        compose.waitForIdle()
        compose.onNode(hasTestTag("shelf")).performScrollToNode(hasText("Manga 02"))
        cover("Manga 02").assertIsSelected()
    }

    @Test @Config(qualifiers = Screens.COVER) fun coverDark() = shot("cover-dark", Screens.cover)
    @Test @Config(qualifiers = Screens.COVER) fun coverLight() = shot("cover-light", Screens.cover, dark = false)
    @Test @Config(qualifiers = Screens.COVER) fun coverLarge() = shot("cover-large", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.PHONE) fun phoneLight() = shot("phone-light", Screens.phone, dark = false)
    @Test @Config(qualifiers = Screens.INNER) fun innerDark() = shot("inner-dark", Screens.inner)
    @Test @Config(qualifiers = Screens.INNER) fun innerLight() = shot("inner-light", Screens.inner, dark = false)
    @Test @Config(qualifiers = Screens.INNER) fun innerLarge() = shot("inner-large", Screens.inner, fontScale = 2f)
    @Test @Config(qualifiers = Screens.INNER) fun halfOpened() = shot("half-opened", Screens.halfOpened)

    private fun shot(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        start(layout, dark = dark, fontScale = fontScale)
        compose.saveScreenshot("shelf-$name")
    }
}
