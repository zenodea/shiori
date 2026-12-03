package shiori.android.ui.browse

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import kotlinx.coroutines.CompletableDeferred
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import shiori.android.design.layout.WindowLayout
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.nav.Route
import shiori.android.testing.Screens
import shiori.android.ui.ScreenTestBase
import shiori.android.ui.TestSources
import shiori.android.ui.answerCheck
import shiori.core.Manga
import shiori.core.Source
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.SourcePage
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Config(qualifiers = Screens.COVER)
class BrowseTest : ScreenTestBase() {
    private val sources = TestSources()
    private val container = FakeContainer(sources = sources)

    private fun start(layout: WindowLayout = Screens.cover, dark: Boolean = true, fontScale: Float = 1f) =
        show(layout, dark, fontScale) { BrowseScreen(container, it) }

    /** The debounce runs on the main thread's clock, not on Compose's. */
    private fun awaitSearch() {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS)
        compose.waitForIdle()
    }

    @Test fun `shows results with counts and the saved marker`() {
        start()
        compose.onNodeWithText("Harbor of Paper Lanterns").assertIsDisplayed()
        // Counts wait for the covers.
        compose.waitUntil(5_000) { compose.onAllNodesWithText("42 chapters", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("30 on this phone", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Harbor of Paper Lanterns").performClick()
        assertTrue(navigator.current is Route.Manga)
    }

    @Test fun `switches between popular and latest and between sources`() {
        start()
        compose.onNodeWithContentDescription("Order: Popular").performClick()
        compose.onNodeWithText("Latest").performClick()
        compose.onNodeWithContentDescription("Order: Latest").assertExists()
        compose.waitForIdle()
        compose.onNodeWithText("Kumo Reads").performClick().assertIsSelected()
        compose.waitForIdle()
        // Kumo has no latest list, so it shows popular and no choice.
        compose.onNodeWithText("Latest").assertDoesNotExist()
        assertEquals(listOf("hoshi/popular:1", "hoshi/latest:1", "kumo/popular:1"), sources.requests)
    }

    @Test fun `searches only on submit, once, and clearing goes back to the list`() {
        start()
        val field = compose.onNodeWithContentDescription("Search manga")
        field.performClick()
        field.performTextInput("moon")
        compose.waitForIdle()
        assertEquals(1, sources.requests.size)
        field.performImeAction()
        field.performImeAction()
        awaitSearch()
        compose.onNodeWithText("Results for “moon”").assertIsDisplayed()
        compose.onNodeWithText("Moonlit Market").assertIsDisplayed()
        compose.onNodeWithText("Quiet Engine").assertDoesNotExist()
        assertEquals(1, sources.requests.count { it == "hoshi/search/moon:1" })
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Quiet Engine").assertExists()
        assertEquals("hoshi/popular:1", sources.requests.last())
    }

    @Test fun `Enter on a real keyboard searches and leaves the focus where it is`() {
        start()
        val field = compose.onNodeWithContentDescription("Search manga")
        field.performClick()
        field.performTextInput("moon")
        field.performKeyInput { pressKey(Key.Enter) }
        awaitSearch()
        compose.onNodeWithText("Results for “moon”").assertIsDisplayed()
        field.assertIsFocused()
        assertEquals(1, sources.requests.count { it == "hoshi/search/moon:1" })
    }

    @Test fun `loads more near the end, without repeats`() {
        fun manga(i: Int) = Manga("m$i", "hoshi", "Manga $i", url = "/$i")
        sources.pages = { page -> SourcePage(List(21) { manga((page - 1) * 20 + it) }, hasNextPage = page < 3) }
        start()
        compose.onNodeWithTag("results").performScrollToIndex(20)
        compose.waitForIdle()
        compose.onNodeWithTag("results").performScrollToIndex(40)
        compose.waitForIdle()
        compose.onNodeWithTag("results").performScrollToIndex(60)
        compose.onNodeWithText("Manga 60").assertExists()
        assertEquals(listOf("hoshi/popular:1", "hoshi/popular:2", "hoshi/popular:3"), sources.requests)
    }

    @Test fun `a failed next page keeps the list and can be retried`() {
        var fail = true
        sources.pages = { page ->
            if (page == 2 && fail) throw EngineException(EngineError.NetworkUnavailable)
            SourcePage(List(10) { Manga("m$page-$it", "hoshi", "Manga $page-$it", url = "/$page/$it") }, hasNextPage = page == 1)
        }
        start()
        compose.onNodeWithTag("results").performScrollToIndex(9)
        compose.waitForIdle()
        compose.onNodeWithTag("results").performScrollToIndex(10)
        fail = false
        compose.onNodeWithText("Try again").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("results").performScrollToIndex(19)
        compose.onNodeWithText("Manga 2-9").assertExists()
    }

    @Test fun `a browser check before the next page is opened, and passing it loads the page`() {
        var fail = true
        sources.pages = { page ->
            if (page == 2 && fail) throw EngineException(EngineError.CloudflareChallenge("https://example.org", "agent"))
            SourcePage(List(10) { Manga("m$page-$it", "hoshi", "Manga $page-$it", url = "/$page/$it") }, hasNextPage = page == 1)
        }
        start()
        compose.onNodeWithTag("results").performScrollToIndex(9)
        compose.waitForIdle()
        compose.onNodeWithTag("results").performScrollToIndex(10)
        fail = false
        compose.answerCheck(android.app.Activity.RESULT_OK) { compose.onNodeWithText("Open browser check").performClick() }
        compose.onNodeWithTag("results").performScrollToIndex(19)
        compose.onNodeWithText("Manga 2-9").assertExists()
    }

    @Test fun `asks for at most two counts at a time`() {
        var running = 0
        var most = 0
        val gate = CompletableDeferred<Unit>()
        sources.chapters = {
            running++
            most = maxOf(most, running)
            try { gate.await() } finally { running-- }
            emptyList()
        }
        start()
        compose.waitUntil(5_000) { running == 2 }
        gate.complete(Unit)
        compose.waitForIdle()
        assertEquals(2, most)
    }

    @Test fun `stops asking for counts when the source wants a break`() {
        sources.chapters = { throw EngineException(EngineError.RateLimited) }
        start()
        assertTrue(sources.countCalls <= 2)
        compose.onNodeWithText("Harbor of Paper Lanterns").assertIsDisplayed()
    }

    @Test fun `counts come back after a short outage`() {
        var down = true
        sources.chapters = { id ->
            if (down) throw EngineException(EngineError.NetworkUnavailable)
            Demo.manga.first { it.id == id }.let(Demo::chapters)
        }
        start()
        compose.onNodeWithText("42 chapters", useUnmergedTree = true).assertDoesNotExist()
        down = false
        ShadowLooper.idleMainLooper(20, TimeUnit.SECONDS)
        awaitText("42 chapters")
    }

    @Test fun `counts a source refused are asked for again with the next list`() {
        var down = true
        sources.chapters = { id ->
            if (down) throw EngineException(EngineError.ExtensionFailed("The site answered with HTTP error 502."))
            Demo.manga.first { it.id == id }.let(Demo::chapters)
        }
        start()
        down = false
        compose.onNodeWithContentDescription("Order: Popular").performClick(); compose.onNodeWithText("Latest").performClick()
        awaitText("34 chapters")
    }

    private fun awaitText(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `the language menu opens at the current language`() {
        val codes = listOf("ar", "bg", "cs", "da", "de", "el", "es", "fi", "fr", "he", "hi", "hu", "id", "it", "ja", "ko", "ms", "nl", "no", "pl", "pt", "ro", "ru", "sv", "th", "tr", "uk", "vi", "zh", "en")
        sources.installed.value = codes.map { Source("a-$it", "Many Tongues", it, extensionPackageName = "demo.many") }
        start()
        compose.onNodeWithContentDescription("Language: English").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("English").assertIsDisplayed()
        compose.onNodeWithText("Arabic").assertIsNotDisplayed()
    }

    @Test fun `offline says so and retries`() {
        sources.failure = EngineException(EngineError.NetworkUnavailable)
        start()
        compose.onNodeWithText("Hoshi Scans can’t be reached").assertIsDisplayed()
        sources.failure = null
        compose.onNodeWithText("Try again").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Quiet Engine").assertExists()
    }

    @Test fun `rate limited shows the wait, and retry only after it`() {
        sources.failure = EngineException(EngineError.RateLimited, retryAfter = Duration.ofSeconds(40))
        start()
        compose.onNodeWithText("Hoshi Scans asks you to wait 40 seconds.").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        layout = Screens.inner
        compose.onNodeWithText("Hoshi Scans asks you to wait 40 seconds.").assertExists()
    }

    @Test fun `each failure has its own way out`() {
        sources.failure = EngineException(EngineError.CloudflareChallenge("https://example.org", "agent"))
        start()
        compose.onNodeWithText("Open browser check").assertIsDisplayed()
        sources.failure = EngineException(EngineError.IncompatibleExtension("1.9"))
        compose.onNodeWithText("Lantern Library").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Open extensions").performClick()
        assertEquals(Route.Repositories, navigator.current)
    }

    @Test fun `an extension's own words are shown`() {
        sources.failure = EngineException(EngineError.ExtensionFailed("The site answered with HTTP error 500."))
        start()
        compose.onNodeWithText("The site answered with HTTP error 500.").assertIsDisplayed()
    }

    @Test fun `first run explains repositories`() {
        sources.installed.value = emptyList()
        sources.noRepositories = true
        start()
        screenshot("browse-first-run")
        compose.onNodeWithText("Add a repository").performClick()
        assertEquals(Route.Repositories, navigator.current)
    }

    @Test fun `chooses between a source's languages`() {
        sources.installed.value = listOf(
            Source("a-en", "Many Tongues", "en", extensionPackageName = "demo.many"),
            Source("a-es", "Many Tongues", "es", extensionPackageName = "demo.many"),
            Source("b", "Other", "en", extensionPackageName = "demo.other"),
        )
        start()
        compose.onAllNodesWithText("Many Tongues")[0].assertIsSelected()
        compose.onNodeWithContentDescription("Language: English").performClick()
        screenshot("browse-language-menu")
        compose.onNodeWithText("Spanish").performClick()
        compose.waitForIdle()
        assertEquals("a-es/popular:1", sources.requests.last())
        compose.onNodeWithText("Other").performClick()
        compose.onNodeWithContentDescription("Language: Spanish").assertDoesNotExist()
        compose.onNodeWithText("Many Tongues").performClick()
        compose.onNodeWithContentDescription("Language: Spanish").assertExists()
    }

    @Test fun `folding keeps the search, the list and where it is`() {
        sources.pages = { SourcePage(List(40) { i -> Manga("m$i", "hoshi", "Manga $i", url = "/$i") }, hasNextPage = false) }
        start()
        val field = compose.onNodeWithContentDescription("Search manga")
        field.performClick()
        field.performTextInput("manga")
        field.performImeAction()
        awaitSearch()
        compose.onNodeWithTag("results").performScrollToIndex(20)
        val before = sources.requests.size
        for (next in listOf(Screens.inner, Screens.halfOpened, Screens.phone, Screens.cover)) {
            layout = next
            compose.waitForIdle()
            compose.onNodeWithText("manga").assertExists()
            compose.onNodeWithText("Manga 20").assertExists()
        }
        assertEquals(before, sources.requests.size)
    }

    @Test fun `process death restores the source and the search`() {
        val restoration = StateRestorationTester(compose)
        layout = Screens.cover
        restoration.setContent { Window { BrowseScreen(container, it) } }
        compose.onNodeWithText("Lantern Library").performClick()
        val field = compose.onNodeWithContentDescription("Search manga")
        field.performClick()
        field.performTextInput("salt")
        field.performImeAction()
        awaitSearch()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Lantern Library").assertIsSelected()
        compose.onNodeWithText("Salt and Starlings").assertIsDisplayed()
        compose.onNodeWithText("Results for “salt”").assertExists()
    }

    @Test fun coverDark() = shot("cover-dark", Screens.cover)
    @Test fun coverLight() = shot("cover-light", Screens.cover, dark = false)
    @Test fun coverLargeText() = shot("cover-200", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.PHONE) fun phone() = shot("phone-light", Screens.phone, dark = false)
    @Test @Config(qualifiers = Screens.INNER) fun inner() = shot("inner-dark", Screens.inner)
    @Test @Config(qualifiers = Screens.INNER) fun innerLight() = shot("inner-light", Screens.inner, dark = false)
    @Test @Config(qualifiers = Screens.INNER) fun halfOpened() = shot("half-opened", Screens.halfOpened)
    @Test @Config(qualifiers = Screens.INNER) fun innerLargeText() = shot("inner-200", Screens.inner, fontScale = 2f)

    private fun shot(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        start(layout, dark, fontScale)
        screenshot("browse-$name")
    }
}
