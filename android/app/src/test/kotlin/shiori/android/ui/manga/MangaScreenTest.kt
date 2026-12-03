package shiori.android.ui.manga

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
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
import shiori.android.nav.Route
import shiori.android.nav.Navigator
import shiori.android.nav.rememberNavigator
import shiori.android.ui.answerCheck
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import shiori.android.testing.saveScreenshot
import shiori.core.Chapter
import shiori.core.Manga
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class MangaScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val downloads = FakeDownloads.demo()
    private lateinit var navigator: Navigator
    private val store = ViewModelStore()

    /** [Demo], except that Harbor has the chapters given. */
    private class Listing(private val base: SourcesFacade, var list: List<Chapter>) : SourcesFacade by base {
        override suspend fun chapters(mangaId: String): List<Chapter> {
            base.chapters(mangaId)
            return list
        }
    }

    private fun start(layout: WindowLayout, container: AppContainer, manga: Manga = Demo.harbor, dark: Boolean = true, fontScale: Float = 1f) {
        compose.setContent { Screen(layout, container, manga, dark, fontScale) }
        compose.waitForIdle()
    }

    @androidx.compose.runtime.Composable
    private fun Screen(layout: WindowLayout, container: AppContainer, manga: Manga = Demo.harbor, dark: Boolean = true, fontScale: Float = 1f, store: ViewModelStore = this.store) {
        navigator = rememberNavigator()
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        CompositionLocalProvider(
            LocalViewModelStoreOwner provides owner,
            shiori.android.design.parts.LocalCoverLoader provides container.covers,
        ) {
            TestWindow(layout, dark, fontScale) {
                shiori.android.design.theme.ShioriWindow { MangaScreen(container, navigator, manga.toRef()) }
            }
        }
    }

    private fun container(sources: SourcesFacade = FakeSources()) = FakeContainer(sources, downloads)

    // The list is worked out off the main thread, which waitForIdle does not see.
    private fun wait(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        return compose.onNode(matcher)
    }

    private fun gone(text: String) = compose.waitUntil(5_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isEmpty() }

    private fun text(text: String) = wait(hasText(text))
    private fun described(text: String) = wait(hasContentDescription(text))
    private fun row(text: String) = wait(hasText(text) and hasAnyAncestor(hasTestTag("chapters")))
    private fun box(text: String) = wait(isToggleable() and hasText(text))

    private fun scrollTo(text: String) = compose.onNodeWithTag("chapters").performScrollToNode(hasText(text))

    private fun nothingSaved() {
        downloads.library.value = downloads.library.value.copy(manga = emptyList())
    }

    private fun saved() = downloads.library.value.manga.first { it.manga == Demo.harbor }.chapters.size

    private fun queued() = downloads.items.value.first { it.id == "harbor" }.queuedChapterIds

    @Test @Config(qualifiers = Screens.COVER) fun `shows what is here and reads the first chapter`() {
        start(Screens.cover, container())
        text("Aki Mori · Hoshi Scans").assertIsDisplayed()
        text("30 of 42 on this phone").assertIsDisplayed()
        text("Read").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:1"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a row opens its chapter`() {
        start(Screens.cover, container())
        row("042").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:42"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `rows download and cancel`() {
        start(Screens.cover, container())
        described("Download chapter 42").performClick()
        assertEquals(setOf("${Demo.harbor.id}:42"), queued())
        text("Download the other 10").assertIsDisplayed()
        described("Cancel download of chapter 42").performClick()
        assertEquals(emptySet(), queued())
        described("Download chapter 42").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `the rest is queued oldest first`() {
        start(Screens.cover, container())
        text("Download the other 11").performClick()
        assertEquals((32..42).map { "${Demo.harbor.id}:$it" }, queued().toList())
        text("Downloading 12 chapters").assertIsNotEnabled()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `long press selects, another long press selects the range`() {
        start(Screens.cover, container())
        row("042").performTouchInput { longClick() }
        text("1 selected").assertIsDisplayed()
        box("042").assertIsOn()
        box("040").performTouchInput { longClick() }
        text("3 selected").assertIsDisplayed()
        box("041").performClick().assertIsOff()
        text("Download 2 chapters").performClick()
        assertEquals(listOf(40, 42).map { "${Demo.harbor.id}:$it" }, queued().toList())
        text("Chapters").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `TalkBack can select a range`() {
        start(Screens.cover, container())
        text("Select").performClick()
        box("042").performClick()
        val node = box("040")
        assertEquals("Select up to here", node.fetchSemanticsNode().config.getOrNull(SemanticsActions.OnLongClick)?.label)
        node.performSemanticsAction(SemanticsActions.OnLongClick)
        text("3 selected").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `back leaves select mode first`() {
        start(Screens.cover, container())
        text("Select").performClick()
        text("Select chapters").assertIsNotEnabled()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        text("Chapters").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `all selects and deletes after asking`() {
        start(Screens.cover, container())
        text("Select").performClick()
        text("All").performClick()
        text("42 selected").assertIsDisplayed()
        text("Download 11").assertIsEnabled()
        text("Delete 30").performClick()
        text("Delete 30 chapters?").assertIsDisplayed()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(30, saved())
        text("Delete 30").performClick()
        compose.onNode(hasText("Delete") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        assertTrue(downloads.library.value.manga.none { it.manga == Demo.harbor })
    }

    @Test @Config(qualifiers = Screens.COVER) fun `remove all asks first`() {
        start(Screens.cover, container())
        described("Remove from this phone").performClick()
        text("This deletes 30 chapters of Harbor of Paper Lanterns and stops its downloads.").assertIsDisplayed()
        text("Remove").performClick()
        compose.waitForIdle()
        assertTrue(downloads.library.value.manga.none { it.manga == Demo.harbor })
        text("42 chapters").assertIsDisplayed()
        gone("Remove")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `offline, saved chapters can still be read`() {
        val sources = FakeSources().apply { failure = EngineException(EngineError.NetworkUnavailable) }
        start(Screens.cover, container(sources))
        text("30 on this phone").assertIsDisplayed()
        text("Showing only the chapters on this phone. Check your connection and try again.").assertIsDisplayed()
        gone("All chapters on this phone")
        row("030").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:30"), navigator.current)
        sources.failure = null
        text("Try again").performClick()
        text("30 of 42 on this phone").assertIsDisplayed()
        compose.saveScreenshot("manga-back-online")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a browser check is opened, and passing it loads the chapters`() {
        val sources = FakeSources().apply { failure = EngineException(EngineError.CloudflareChallenge("https://example.org", "agent")) }
        start(Screens.cover, container(sources))
        text("Showing only the chapters on this phone. The source asks for a browser check.").assertIsDisplayed()
        sources.failure = null
        compose.answerCheck(Activity.RESULT_CANCELED) { text("Open browser check").performClick() }
        text("30 on this phone").assertIsDisplayed()
        compose.answerCheck(Activity.RESULT_OK) { text("Open browser check").performClick() }
        text("30 of 42 on this phone").assertIsDisplayed()
        gone("browser check")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `the browser check with large text`() {
        val sources = FakeSources().apply { failure = EngineException(EngineError.CloudflareChallenge("https://example.org", "agent")) }
        start(Screens.cover, container(sources), fontScale = 2f)
        wait(hasTestTag("chapters"))
        compose.onNodeWithTag("chapters").performScrollToNode(hasText("Open browser check"))
        text("Open browser check").assertIsDisplayed()
        compose.saveScreenshot("manga-check-large-text")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a browser check is offered when nothing is saved too`() {
        nothingSaved()
        val sources = FakeSources().apply { failure = EngineException(EngineError.CloudflareChallenge("https://example.org", "agent")) }
        start(Screens.cover, container(sources))
        text("Chapters could not be loaded").assertIsDisplayed()
        sources.failure = null
        compose.answerCheck(Activity.RESULT_OK) { text("Open browser check").performScrollTo().performClick() }
        text("42 chapters").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `Read opens a saved chapter once the source fails`() {
        downloads.library.value = downloads.library.value.copy(manga = emptyList())
        downloads.save(Demo.harbor, Demo.chapters(Demo.harbor).filter { it.number in 5.0..10.0 })
        val sources = FakeSources()
        start(Screens.cover, container(sources))
        text("6 of 42 on this phone")
        sources.failure = EngineException(EngineError.NetworkUnavailable)
        compose.onNodeWithTag("chapters").performTouchInput { swipeDown() }
        text("Not refreshed. Check your connection and try again.")
        text("Read").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:5"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `saved chapters the source dropped stay and can be read`() {
        val sources = Listing(FakeSources(), Demo.chapters(Demo.harbor).filter { it.number > 29 })
        start(Screens.cover, container(sources))
        text("30 of 42 on this phone").assertIsDisplayed()
        scrollTo("007")
        row("007").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:7"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a dropped chapter goes when it is deleted`() {
        start(Screens.cover, container(Listing(FakeSources(), Demo.chapters(Demo.harbor).filter { it.number > 1 })))
        text("30 of 42 on this phone").assertIsDisplayed()
        compose.runOnIdle { runBlocking { downloads.removeChapters(Demo.harbor, listOf("${Demo.harbor.id}:1")) } }
        text("29 of 41 on this phone").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `without its extension a saved manga is still read`() {
        for (failure in listOf(
            ExtensionNotTrustedException(TrustCheck.Rejected("Not trusted.")),
            NoSuchElementException(),
        )) {
            val catalog = container(object : SourcesFacade by FakeSources() {
                override suspend fun details(mangaId: String): Manga = throw failure
                override suspend fun chapters(mangaId: String): List<Chapter> = throw failure
            }).catalog
            assertEquals(30, runBlocking { catalog.chapters(Demo.harbor) }.size)
        }
        start(Screens.cover, container(object : SourcesFacade by FakeSources() {
            override suspend fun details(mangaId: String): Manga = throw NoSuchElementException()
            override suspend fun chapters(mangaId: String): List<Chapter> = throw NoSuchElementException()
        }))
        text("30 on this phone").assertIsDisplayed()
        text("Read").assertIsEnabled()
        row("030").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a source that lists the oldest first looks the same`() {
        start(Screens.cover, container(Listing(FakeSources(), Demo.chapters(Demo.harbor).reversed())))
        row("042").assertIsDisplayed()
        text("Download the other 11").performClick()
        assertEquals((32..42).map { "${Demo.harbor.id}:$it" }, queued().toList())
    }

    private fun savedOn(layout: WindowLayout, hingeSensor: Boolean = false): String {
        org.robolectric.Shadows.shadowOf(ApplicationProvider.getApplicationContext<android.content.Context>().packageManager)
            .setSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_HINGE_ANGLE, hingeSensor)
        var said = ""
        compose.setContent { TestWindow(layout) { said = thisDevice() } }
        compose.waitForIdle()
        return said
    }

    private val large = WindowLayout(DpSize(800.dp, 1280.dp))

    @Test fun `a large device that does not fold is a tablet`() = assertEquals("this tablet", savedOn(large))

    @Test fun `an unfolded phone is a phone`() = assertEquals("this phone", savedOn(Screens.inner))

    @Test fun `half of a foldable's screen is a phone`() = assertEquals("this phone", savedOn(large, hingeSensor = true))

    /** Answers when told to, or never. */
    private class Slow(private val base: SourcesFacade = FakeSources()) : SourcesFacade by base {
        val answer = CompletableDeferred<List<Chapter>>()
        override suspend fun details(mangaId: String): Manga = awaitCancellation()
        override suspend fun chapters(mangaId: String): List<Chapter> = answer.await()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `saved chapters do not wait for a source that never answers`() {
        start(Screens.cover, container(Slow()))
        row("030").assertIsDisplayed()
        text("30 on this phone").assertIsDisplayed()
        text("Looking for more…").assertIsDisplayed()
        gone("All chapters on this phone")
        gone("Download")
        compose.saveScreenshot("manga-waiting")
        text("Read").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:1"), navigator.current)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `what the device knows of the manga does not wait either`() {
        val described = Demo.harbor.copy(description = "From the device")
        downloads.library.value = downloads.library.value.copy(
            manga = downloads.library.value.manga.map { if (it.manga == Demo.harbor) it.copy(manga = described) else it },
        )
        start(Screens.cover, container(Slow()))
        text("From the device").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `Read starts with the first chapter known`() {
        downloads.library.value = downloads.library.value.copy(manga = emptyList())
        downloads.save(Demo.harbor, Demo.chapters(Demo.harbor).filter { it.number in 5.0..10.0 })
        val slow = Slow()
        start(Screens.cover, container(slow))
        row("010")
        text("Read").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:5"), navigator.current)
        compose.runOnUiThread { navigator.back() }
        slow.answer.complete(Demo.chapters(Demo.harbor))
        text("6 of 42 on this phone")
        text("Read").performClick()
        assertEquals(Route.Reader(Demo.harbor.toRef(), "${Demo.harbor.id}:1"), navigator.current)
    }

    /** Where the row is, from the top of the list. */
    private fun top(text: String) = row(text).fetchSemanticsNode().positionInRoot.y

    private fun arrives(slow: Slow) {
        slow.answer.complete(Demo.chapters(Demo.harbor))
        text("Download the other 11")
        gone("Looking for more")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `the source's chapters join without moving the list or the selection`() {
        val slow = Slow()
        start(Screens.cover, container(slow))
        row("030")
        scrollTo("012")
        row("015").performTouchInput { longClick() }
        box("015").assertIsOn()
        val before = top("015")
        slow.answer.complete(Demo.chapters(Demo.harbor))
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Looking", substring = true)).fetchSemanticsNodes().isEmpty() }
        text("1 selected").assertIsDisplayed()
        text("Delete 1 chapter").assertIsDisplayed()
        // The selection bar is there in both cases, so the list has not changed size.
        assertEquals(before, top("015"))
        text("Cancel").performClick()
        text("Download the other 11").assertIsDisplayed()
        scrollTo("042")
        row("042").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `a list scrolled by a little stays too`() {
        val slow = Slow()
        start(Screens.inner, container(slow))
        row("030")
        compose.onNodeWithTag("chapters").performTouchInput { swipeUp(startY = centerY, endY = centerY - 60f, durationMillis = 1_000) }
        compose.waitForIdle()
        val before = top("028")
        arrives(slow)
        assertEquals(before, top("028"))
    }

    @Test @Config(qualifiers = Screens.COVER) fun `at the top the list stays at the top`() {
        val slow = Slow()
        start(Screens.cover, container(slow))
        row("030")
        arrives(slow)
        text("30 of 42 on this phone").assertIsDisplayed()
        row("042").assertIsDisplayed()
    }

    /** Nothing but the saved state survives a restore: the second process has its own view model and [slow]. */
    private fun dying(slow: Slow): StateRestorationTester = StateRestorationTester(compose).apply {
        val containers = ArrayDeque(listOf(container(), container(slow)))
        setContent { Screen(Screens.cover, remember { containers.removeFirst() }, store = remember { ViewModelStore() }) }
    }

    @Test @Config(qualifiers = Screens.COVER) fun `after process death the list is where it was before the source answers`() {
        val slow = Slow()
        val restoration = dying(slow)
        row("042")
        text("Download the other 11")
        scrollTo("012")
        val before = top("015")
        restoration.emulateSavedInstanceStateRestore()
        row("015")
        text("Looking for more…")
        assertEquals(before, top("015"), 1f)
        slow.answer.complete(Demo.chapters(Demo.harbor))
        text("Download the other 11")
        assertEquals(before, top("015"), 1f)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `after process death a place the device lacks comes back with the source`() {
        downloads.library.value = downloads.library.value.copy(manga = emptyList())
        downloads.save(Demo.harbor, Demo.chapters(Demo.harbor).filter { it.number > 37 })
        val slow = Slow()
        val restoration = dying(slow)
        row("042")
        text("Download the other 36")
        scrollTo("012")
        val before = top("015")
        restoration.emulateSavedInstanceStateRestore()
        text("Looking for more…")
        slow.answer.complete(Demo.chapters(Demo.harbor))
        row("015")
        assertEquals(before, top("015"), 1f)
    }

    @Test @Config(qualifiers = Screens.COVER) fun `nothing saved and offline can be tried again`() {
        val sources = FakeSources().apply { failure = EngineException(EngineError.NetworkUnavailable) }
        start(Screens.cover, container(sources), Demo.engine)
        compose.saveScreenshot("manga-error")
        text("Chapters could not be loaded").assertIsDisplayed()
        text("Read").assertIsNotEnabled()
        sources.failure = null
        text("Try again").performClick()
        row("012").assertIsDisplayed()
        text("Read").assertIsEnabled()
    }

    @Test @Config(qualifiers = Screens.COVER) fun `a failed refresh keeps the list`() {
        val sources = FakeSources()
        start(Screens.cover, container(sources))
        text("30 of 42 on this phone")
        sources.failure = EngineException(EngineError.RateLimited)
        compose.onNodeWithTag("chapters").performTouchInput { swipeDown(startY = top + 20f, endY = bottom) }
        text("Not refreshed. The source wants a break. Try again in a moment.").assertIsDisplayed()
        text("30 of 42 on this phone").assertIsDisplayed()
        sources.failure = null
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions) and hasText("Chapters")).fetchSemanticsNode()
            .config[SemanticsActions.CustomActions].first { it.label == "Refresh" }.let { compose.runOnUiThread { it.action() } }
        compose.waitForIdle()
        gone("Not refreshed.")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `several scanlators, decimals and no numbers`() {
        nothingSaved()
        val list = listOf(
            Chapter("e", Demo.harbor.id, 1000.5, "Between", "Hoshi Scans"),
            Chapter("d", Demo.harbor.id, 1000.0, "Thousand", "Hoshi Scans"),
            Chapter("d", Demo.harbor.id, 1000.0, "Thousand", "Hoshi Scans"),
            Chapter("c", Demo.harbor.id, 1000.0, "Thousand", "Kumo Reads"),
            Chapter("b", Demo.harbor.id, 7.0, "A title so long that it can never fit on one line of any phone", null),
            Chapter("a", Demo.harbor.id, -1.0, "Special", "Kumo Reads"),
        )
        start(Screens.cover, container(Listing(FakeSources(), list)))
        text("Kumo Reads").assertIsDisplayed()
        text("Hoshi Scans").assertIsDisplayed()
        text("1000.5").assertIsDisplayed()
        described("Download Special").assertExists()
        compose.saveScreenshot("manga-scanlators")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `two thousand chapters`() {
        nothingSaved()
        val list = (2000 downTo 1).map { Chapter("c$it", Demo.harbor.id, it.toDouble(), "Chapter $it") }
        start(Screens.cover, container(Listing(FakeSources(), list)))
        row("2000")
        scrollTo("999")
        row("999").assertIsDisplayed()
        text("Download all 2000").performClick()
        assertTrue(queued().size == 2000)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `folding keeps the chapter, the selection and the question`() {
        var layout by mutableStateOf(Screens.inner)
        val container = container()
        compose.setContent { Screen(layout, container) }
        text("Select").performClick()
        compose.onNodeWithTag("chapters").performScrollToIndex(20)
        box("024").performClick()
        text("Delete 1 chapter").performClick()
        compose.runOnUiThread { layout = Screens.cover.copy() }
        text("Delete 1 chapter?").assertIsDisplayed()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        box("024").assertIsOn()
        text("1 selected").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `a long description opens, and stays open when folded`() {
        val long = Demo.harbor.copy(description = "Evening falls over the harbor. ".repeat(20))
        val sources = object : SourcesFacade by FakeSources() {
            override suspend fun details(mangaId: String): Manga = long
        }
        var layout by mutableStateOf(Screens.inner)
        val container = container(sources)
        compose.setContent { Screen(layout, container) }
        val toggle = hasText("Evening falls", substring = true) and hasClickAction()
        wait(toggle).performClick()
        wait(toggle and hasStateDescription("Expanded"))
        compose.runOnUiThread { layout = Screens.cover }
        wait(toggle and hasStateDescription("Expanded"))
        compose.saveScreenshot("manga-description")
    }

    @Test @Config(qualifiers = Screens.COVER) fun `process death keeps position and selection`() {
        val restoration = StateRestorationTester(compose)
        val container = container(FakeSources(delayMillis = 50))
        restoration.setContent { Screen(Screens.cover, container) }
        row("042")
        scrollTo("020")
        row("020").performTouchInput { longClick() }
        store.clear()
        restoration.emulateSavedInstanceStateRestore()
        box("020").assertIsDisplayed().assertIsOn()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `nothing sits on a half-opened hinge`() {
        start(Screens.halfOpened, container())
        described("Remove from this phone").performClick()
        for (node in compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
            val bounds = node.boundsInRoot
            assertTrue(bounds.right <= 480f || bounds.left >= 480f, "$bounds ${node.config.getOrNull(SemanticsProperties.Text)}")
        }
    }

    @Test @Config(qualifiers = Screens.COVER) fun coverDark() = shots("cover-dark", Screens.cover)
    @Test @Config(qualifiers = Screens.COVER) fun coverLight() = shots("cover-light", Screens.cover, dark = false)
    @Test @Config(qualifiers = Screens.COVER) fun coverLarge() = shots("cover-large", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.PHONE) fun phoneDark() = shots("phone-dark", Screens.phone)
    @Test @Config(qualifiers = Screens.PHONE) fun phoneLarge() = shots("phone-large", Screens.phone, dark = false, fontScale = 2f)
    @Test @Config(qualifiers = Screens.INNER) fun innerDark() = shots("inner-dark", Screens.inner)
    @Test @Config(qualifiers = Screens.INNER) fun innerLight() = shots("inner-light", Screens.inner, dark = false)
    @Test @Config(qualifiers = Screens.INNER) fun innerLarge() = shots("inner-large", Screens.inner, fontScale = 2f)

    private fun shots(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        start(layout, FakeContainer.forApp(ApplicationProvider.getApplicationContext(), delayMillis = 0), dark = dark, fontScale = fontScale)
        wait(hasText("The Lamp Seller"))
        compose.saveScreenshot("manga-$name")
        compose.onNodeWithTag("chapters").performScrollToIndex(6)
        compose.saveScreenshot("manga-$name-scrolled")
        compose.onNode(hasText("Select") and hasClickAction()).performClick()
        compose.onNode(hasText("All") and hasClickAction()).performClick()
        compose.saveScreenshot("manga-$name-selecting")
    }
}
