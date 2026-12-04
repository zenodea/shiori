package shiori.android.reader

import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.hasScrollAction
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.design.layout.WindowLayout
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import shiori.android.testing.saveScreenshot
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [ReaderContent] for tests of this module. A chapter has as many pages as [pagesPerChapter] says. */
class FakeReaderContent(private val pagesPerChapter: List<Int> = listOf(5, 5, 5), private val landscape: Set<Int> = emptySet(), private val tall: Set<Int> = emptySet()) : ReaderContent {
    override val mangaTitle = "Harbor of Paper Lanterns"
    private val titles = listOf("Lanterns Out", "The Ferryman’s Debt", "Night Market", "Stones for Luck")
    private val states = listOf(ChapterState.Saved, ChapterState.Downloading(64), ChapterState.Missing, ChapterState.Queued)
    private val loaded = pagesPerChapter.indices.map {
        ReaderChapter("c${it + 1}", "%03d".format(it + 1), titles[it % titles.size], states[it % states.size])
    }
    override val chapters = MutableStateFlow<List<ReaderChapter>?>(loaded)
    override val chaptersError = MutableStateFlow<String?>(null)
    override val networkReturns = MutableStateFlow(0)
    val openedChapters = mutableListOf<String>()
    override fun opened(chapterId: String) {
        openedChapters += chapterId
    }
    val downloaded = mutableListOf<String>()
    var offline = false
    var damaged = emptySet<Int>()
    var failing = emptySet<Int>()
    var action: ReaderAction? = null
    var chapterLoads = 0
    val asked = mutableListOf<Int>()
    /** Pages that never arrive, and whether the wait for one was ended. */
    var hanging = emptySet<Int>()
    var ended = false
    override val chaptersAction = MutableStateFlow<ReaderAction?>(null)
    override fun actionFor(error: Throwable) = action

    /** When set, what [neighbour] answers going forward and back. */
    var neighbours: Pair<String, String>? = null
    override fun neighbour(chapterId: String, forward: Boolean): String? =
        neighbours?.let { if (forward) it.first else it.second } ?: super.neighbour(chapterId, forward)

    override fun retryChapters() {
        chaptersError.value = null
        chaptersAction.value = null
        chapters.value = loaded
    }

    /** The source cannot be reached: only the saved chapters are known. */
    fun onlySaved() {
        chaptersError.value = "Check your connection and try again."
        chapters.value = loaded.filter { it.state == ChapterState.Saved }
    }

    override suspend fun loadPages(chapterId: String): List<ReaderPage> {
        chapterLoads++
        if (offline) throw IOException()
        return List(pagesPerChapter[chapterId.drop(1).toInt() - 1]) { ReaderPage("$it") }
    }

    override suspend fun loadImage(page: ReaderPage): ByteArray = when (val index = page.key.toInt().also { synchronized(asked) { asked += it } }) {
        in hanging -> try { awaitCancellation() } finally { ended = true }
        in failing -> throw IOException()
        in damaged -> byteArrayOf(1, 2, 3)
        in landscape -> image(300, 200)
        in tall -> image(400, 9_000)
        else -> image(400, 600, color = Color.HSVToColor(floatArrayOf(index * 40f % 360, 0.15f, 0.95f)))
    }

    override fun download(chapterIds: List<String>) {
        downloaded += chapterIds
    }

    override fun describe(error: Throwable) = "Check your connection and try again."
}

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = Screens.COVER)
class ReaderTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val volumeKeys = VolumeKeys()
    private var backs = 0
    private val strips = mutableListOf<Boolean>()
    private var settingsOpened = 0
    private var layout by mutableStateOf(Screens.cover)
    private var direction = LayoutDirection.Ltr
    private var away by mutableStateOf(false)
    private val store = ViewModelStore()

    private fun show(
        content: FakeReaderContent = FakeReaderContent(),
        chapter: String? = "c1",
        settings: ReaderSettings = ReaderSettings(),
        dark: Boolean = true,
        fontScale: Float = 1f,
        restoration: StateRestorationTester? = null,
    ) {
        val body: @Composable () -> Unit = {
            // As in the app: the view models and what is saved stay while another screen is on top.
            val screens = rememberSaveableStateHolder()
            // A new process has no view models.
            val viewModels = remember { if (restoration == null) store else ViewModelStore() }
            val owner = remember { object : ViewModelStoreOwner { override val viewModelStore = viewModels } }
            TestWindow(layout, dark, fontScale) {
                CompositionLocalProvider(LocalVolumeKeys provides volumeKeys, LocalViewModelStoreOwner provides owner, LocalLayoutDirection provides direction) {
                    if (!away) screens.SaveableStateProvider("reader") {
                        Reader(content, chapter, settings, onBack = { backs++ }, onOpenSettings = { settingsOpened++ }, onStrip = { strips += it })
                    }
                }
            }
        }
        if (restoration != null) restoration.setContent(body) else compose.setContent(body)
        compose.waitForIdle()
    }

    private fun awaitPage(text: String) = compose.waitUntilAtLeastOneExists(hasContentDescription(text), 10_000)
    private fun awaitLoaded() = compose.waitUntil(10_000) {
        compose.onAllNodes(hasContentDescription("Loading page", substring = true)).fetchSemanticsNodes().isEmpty()
    }
    private fun pages() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.CustomActions))
    private fun showControls() = pages().performSemanticsAction(SemanticsActions.OnClick)
    private fun exists(text: String) = compose.onAllNodes(hasContentDescription(text)).fetchSemanticsNodes().isNotEmpty()

    @Test fun `opens the chapter it was given and goes back`() {
        show(chapter = "c2")
        compose.onNodeWithContentDescription("Chapter 002 The Ferryman’s Debt").assertExists()
        compose.onNodeWithContentDescription("Back to Harbor of Paper Lanterns").performClick()
        compose.onNodeWithContentDescription("Reading settings").performClick()
        assertEquals(1 to 1, backs to settingsOpened)
    }

    private val strip = ReaderSettings(strip = true)

    @Test fun `a long strip scrolls down through the pages`() {
        show(settings = strip)
        awaitPage("Page 1 of 5")
        awaitLoaded()
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        compose.waitForIdle()
        compose.waitUntil(5_000) { !exists("Page 1 of 5") }
    }

    @Test fun `in a long strip the volume keys scroll and at its end open the next chapter`() {
        val content = FakeReaderContent()
        show(content, settings = strip)
        awaitPage("Page 1 of 5")
        awaitLoaded()
        for (i in 1..30) {
            if (content.openedChapters.last() == "c2") break
            compose.runOnUiThread { volumeKeys.handler!!(false) }
            compose.waitForIdle()
        }
        assertEquals("c2", content.openedChapters.last())
        awaitPage("Page 1 of 5")
    }

    @Test fun `a tall page of a long strip is shown in pieces`() {
        show(FakeReaderContent(listOf(3), tall = setOf(0, 1)), settings = strip)
        awaitPage("Page 1 of 3")
        awaitLoaded()
        // Two windows further it is still the first page, ten times as tall as the window is wide.
        repeat(2) {
            compose.runOnUiThread { volumeKeys.handler!!(false) }
            compose.waitForIdle()
        }
        assertTrue(exists("Page 1 of 3"))
        compose.saveScreenshot("strip-tall")
    }

    @Test fun `changing between pages and a long strip stays at the page`() {
        var settings by mutableStateOf(ReaderSettings())
        val content = FakeReaderContent()
        compose.setContent {
            TestWindow(layout, true, 1f) {
                CompositionLocalProvider(LocalVolumeKeys provides volumeKeys) {
                    Reader(content, "c1", settings, onBack = {}, onOpenSettings = {}, initialPage = 2, onStrip = { strips += it })
                }
            }
        }
        awaitPage("Page 3 of 5")
        compose.onNodeWithContentDescription("Read as a long strip").performClick()
        assertEquals(listOf(true), strips)
        settings = strip
        compose.waitForIdle()
        awaitPage("Page 3 of 5")
        awaitLoaded()
        compose.onNodeWithContentDescription("Read as pages").assertExists()
        val x = { label: String -> compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot.left }
        assertTrue(x("Scroll up") < x("Scroll down"))
        settings = ReaderSettings()
        compose.waitForIdle()
        awaitPage("Page 3 of 5")
    }

    @Test fun `a tap beside the middle of a long strip only shows the controls`() {
        show(settings = strip)
        awaitPage("Page 1 of 5")
        awaitLoaded()
        compose.onNode(hasScrollAction()).performTouchInput { click(centerLeft + Offset(20f, 0f)) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertTrue(exists("Page 1 of 5"))
        assertFalse(exists("Reading settings"))
    }

    @Test fun `taps at the sides turn, right to left and left to right`() {
        show()
        awaitPage("Page 1 of 5")
        pages().performTouchInput { click(centerLeft + Offset(20f, 0f)) }
        awaitPage("Page 2 of 5")
        pages().performTouchInput { click(centerRight - Offset(20f, 0f)) }
        awaitPage("Page 1 of 5")
    }

    @Test fun `left to right mirrors everything`() {
        show(settings = ReaderSettings(rightToLeft = false))
        awaitPage("Page 1 of 5")
        pages().performTouchInput { swipeLeft() }
        awaitPage("Page 2 of 5")
        pages().performTouchInput { swipeRight() }
        awaitPage("Page 1 of 5")
    }

    @Test fun `swipes turn and the first page of the first chapter springs back`() {
        show()
        awaitPage("Page 1 of 5")
        pages().performTouchInput { swipeLeft() }
        awaitPage("Page 1 of 5")
        pages().performTouchInput { swipeRight() }
        awaitPage("Page 2 of 5")
    }

    @Test fun `a short slow drag springs back`() {
        show()
        awaitPage("Page 1 of 5")
        pages().performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(5f, 0f), 100) }
            advanceEventTime(500)
            up()
        }
        compose.waitForIdle()
        awaitPage("Page 1 of 5")
    }

    @Test fun `turning hides the controls, a tap in the middle shows them`() {
        show()
        awaitPage("Page 1 of 5")
        assertTrue(exists("Reading settings"))
        pages().performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertFalse(exists("Reading settings"))
        pages().performTouchInput { click() }
        compose.waitUntilAtLeastOneExists(hasContentDescription("Reading settings"), 5_000)
    }

    @Test fun `zoomed pages turn only from their edge`() {
        show()
        awaitPage("Page 1 of 5")
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Loading page 1")).fetchSemanticsNodes().isEmpty() }
        pages().performTouchInput { doubleClick() }
        compose.waitForIdle()
        pages().performTouchInput { swipeRight(startX = 200f, endX = 300f, durationMillis = 400) }
        compose.waitForIdle()
        awaitPage("Page 1 of 5")
        // To the edge, then beyond it.
        pages().performTouchInput { swipeRight() }
        compose.waitForIdle()
        awaitPage("Page 1 of 5")
        pages().performTouchInput { swipeRight() }
        awaitPage("Page 2 of 5")
    }

    @Test fun `a pinch zooms`() {
        show()
        awaitPage("Page 1 of 5")
        pages().performTouchInput {
            pinch(center - Offset(20f, 0f), center - Offset(150f, 0f), center + Offset(20f, 0f), center + Offset(150f, 0f))
        }
        compose.waitForIdle()
        // Zoomed: a tap at the side no longer turns.
        pages().performTouchInput { click(centerLeft + Offset(20f, 0f)) }
        compose.waitForIdle()
        awaitPage("Page 1 of 5")
    }

    @Test fun `volume keys turn pages when the setting is on`() {
        show()
        awaitPage("Page 1 of 5")
        compose.runOnIdle { assertTrue(assertNotNull(volumeKeys.handler)(false)) }
        awaitPage("Page 2 of 5")
        compose.runOnIdle { volumeKeys.handler!!(true) }
        awaitPage("Page 1 of 5")
    }

    @Test fun `volume keys are left alone when the setting is off`() {
        show(settings = ReaderSettings(volumeKeys = false))
        awaitPage("Page 1 of 5")
        assertNull(volumeKeys.handler)
    }

    @Test fun `arrow keys follow the page order`() {
        show()
        awaitPage("Page 1 of 5")
        pages().performKeyInput { pressKey(Key.DirectionLeft) }
        awaitPage("Page 2 of 5")
        pages().performKeyInput { pressKey(Key.DirectionRight) }
        awaitPage("Page 1 of 5")
        pages().performKeyInput { pressKey(Key.Spacebar) }
        awaitPage("Page 2 of 5")
    }

    @Test fun `TalkBack can turn pages`() {
        show()
        awaitPage("Page 1 of 5")
        pages().performCustomAccessibilityActionWithLabel("Next page")
        awaitPage("Page 2 of 5")
        pages().performCustomAccessibilityActionWithLabel("Previous page")
        awaitPage("Page 1 of 5")
    }

    @Test fun `the slider goes to a page`() {
        show()
        awaitPage("Page 1 of 5")
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo) and hasContentDescription("Page"))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
        awaitPage("Page 4 of 5")
        assertEquals("Page 4 of 5", compose.onNodeWithContentDescription("Page").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
    }

    @Test fun `the end leads to the next chapter and back to the last page`() {
        show()
        awaitPage("Page 1 of 5")
        repeat(4) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        awaitPage("Page 5 of 5")
        awaitLoaded()
        // The next chapter follows like a page.
        pages().performCustomAccessibilityActionWithLabel("Next page")
        awaitPage("Page 1 of 5")
        showControls()
        compose.onNodeWithContentDescription("Chapter 002 The Ferryman’s Debt").assertExists()
        pages().performCustomAccessibilityActionWithLabel("Previous page")
        awaitPage("Page 5 of 5")
        showControls()
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out").assertExists()
    }

    @Test fun `the content decides which chapter is next and previous`() {
        val content = FakeReaderContent(listOf(2, 2, 2, 2)).apply { neighbours = "c4" to "c1" }
        show(content, chapter = "c2")
        awaitPage("Page 1 of 2")
        repeat(2) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        compose.onNodeWithText("004 Stones for Luck").assertExists()
        repeat(3) { pages().performCustomAccessibilityActionWithLabel("Previous page") }
        compose.onNodeWithText("001 Lanterns Out").assertExists()
    }

    @Test fun `a saved chapter is named after the device`() {
        show(settings = ReaderSettings(savedLabel = "On this tablet"))
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("On this tablet"), 5_000)
    }

    @Test fun `the last chapter ends`() {
        show(chapter = "c3")
        awaitPage("Page 1 of 5")
        repeat(7) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        compose.onNodeWithText("That was the last chapter").assertExists()
        compose.onNodeWithText("Back to manga").performClick()
        assertEquals(1, backs)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `spreads pair pages and landscape pages are alone`() {
        layout = Screens.inner
        show(FakeReaderContent(listOf(7), landscape = setOf(3)))
        awaitPage("Page 1 of 7")
        for (text in listOf("Pages 2 and 3 of 7", "Page 4 of 7", "Pages 5 and 6 of 7", "Page 7 of 7")) {
            pages().performCustomAccessibilityActionWithLabel("Next pages")
            awaitPage(text)
            compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Loading page", substring = true)).fetchSemanticsNodes().isEmpty() }
        }
    }

    @Test fun `folding and unfolding keep the page`() {
        show(FakeReaderContent(listOf(9)))
        awaitPage("Page 1 of 9")
        repeat(4) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        awaitPage("Page 5 of 9")
        layout = Screens.inner
        awaitPage("Pages 4 and 5 of 9")
        layout = Screens.cover
        awaitPage("Page 5 of 9")
    }

    @Test fun `process death keeps the chapter and page`() {
        val restoration = StateRestorationTester(compose)
        show(chapter = "c2", restoration = restoration)
        awaitPage("Page 1 of 5")
        repeat(2) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        awaitPage("Page 3 of 5")
        restoration.emulateSavedInstanceStateRestore()
        awaitPage("Page 3 of 5")
        showControls()
        compose.onNodeWithContentDescription("Chapter 002 The Ferryman’s Debt").assertExists()
    }

    @Test fun `another screen on top keeps the chapter, page, zoom and images`() {
        val content = FakeReaderContent()
        show(content, chapter = "c2")
        awaitPage("Page 1 of 5")
        repeat(2) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        awaitLoaded()
        pages().performTouchInput { doubleClick() }
        compose.waitForIdle()
        val asked = content.asked.toList()
        away = true
        compose.waitForIdle()
        content.offline = true
        content.failing = setOf(0, 1, 2, 3, 4)
        away = false
        awaitPage("Page 3 of 5")
        awaitLoaded()
        compose.onNodeWithText("Page 3 didn’t load").assertDoesNotExist()
        // This chapter, and the next one ahead of time.
        assertEquals(2, content.chapterLoads)
        assertEquals(asked, content.asked.toList())
        // Still zoomed: only moves the page.
        pages().performTouchInput { swipeRight(startX = 200f, endX = 300f, durationMillis = 400) }
        compose.waitForIdle()
        awaitPage("Page 3 of 5")
        pages().performTouchInput { swipeRight() }
        compose.waitForIdle()
        pages().performTouchInput { swipeRight() }
        awaitPage("Page 4 of 5")
    }

    @Test fun `closing the reader ends what it loads`() {
        val content = FakeReaderContent().apply { hanging = setOf(1) }
        show(content)
        awaitPage("Page 1 of 5")
        compose.waitUntil(5_000) { 1 in content.asked.toList() }
        away = true
        compose.waitForIdle()
        assertFalse(content.ended)
        store.clear()
        compose.waitUntil(5_000) { content.ended }
    }

    @Test fun `another chapter in the list does not load the open one again`() {
        val content = FakeReaderContent()
        content.onlySaved()
        show(content)
        awaitPage("Page 1 of 5")
        content.retryChapters()
        compose.waitForIdle()
        awaitPage("Page 1 of 5")
        assertEquals(1, content.chapterLoads)
    }

    @Test fun `a page that failed ahead of time is asked for again when it is turned to`() {
        val content = FakeReaderContent().apply { failing = setOf(1, 2) }
        show(content)
        awaitPage("Page 1 of 5")
        compose.waitUntil(5_000) { content.asked.toList().containsAll(listOf(1, 2)) }
        awaitLoaded()
        content.failing = emptySet()
        pages().performCustomAccessibilityActionWithLabel("Next page")
        awaitLoaded()
        compose.onNodeWithText("Page 2 didn’t load").assertDoesNotExist()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `a page that failed is asked for again when another one loads`() {
        layout = Screens.inner
        val content = FakeReaderContent().apply { failing = setOf(1, 2, 3, 4) }
        show(content)
        awaitPage("Page 1 of 5")
        pages().performCustomAccessibilityActionWithLabel("Next pages")
        compose.waitUntilAtLeastOneExists(hasText("Page 2 didn’t load"), 5_000)
        compose.waitUntilAtLeastOneExists(hasText("Page 3 didn’t load"), 5_000)
        content.failing = emptySet()
        compose.onAllNodes(hasText("Try again")).onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("didn’t load", substring = true)).fetchSemanticsNodes().isEmpty() }
    }

    private fun nothingFailed() = compose.waitUntil(5_000) { compose.onAllNodes(hasText("didn’t load", substring = true)).fetchSemanticsNodes().isEmpty() }

    @Test fun `a page that failed or hangs loads when the network returns, each time once`() {
        val content = FakeReaderContent().apply { failing = setOf(0); hanging = setOf(1); damaged = setOf(2) }
        show(content)
        compose.waitUntilAtLeastOneExists(hasText("Page 1 didn’t load"), 5_000)
        compose.waitUntil(5_000) { content.asked.toList().containsAll(listOf(0, 1, 2)) }
        // It is still away.
        content.networkReturns.value++
        compose.waitUntil(5_000) { content.asked.count { it == 0 } == 2 && content.asked.count { it == 1 } == 2 }
        compose.waitUntilAtLeastOneExists(hasText("Page 1 didn’t load"), 5_000)
        repeat(5) { Thread.sleep(30); compose.waitForIdle() }
        assertEquals(2, content.asked.count { it == 0 })
        content.failing = emptySet()
        content.hanging = emptySet()
        content.networkReturns.value++
        nothingFailed()
        awaitLoaded()
        assertEquals(listOf(3, 3, 1), listOf(0, 1, 2).map { page -> content.asked.count { it == page } })
        content.networkReturns.value++
        compose.waitForIdle()
        assertEquals(3, content.asked.count { it == 0 })
    }

    @Test fun `what failed also recovers when the network returned behind another screen`() {
        val content = FakeReaderContent().apply { offline = true }
        show(content)
        compose.waitUntilAtLeastOneExists(hasText("Couldn’t open this chapter"), 5_000)
        away = true
        compose.waitForIdle()
        content.offline = false
        content.networkReturns.value++
        compose.waitForIdle()
        away = false
        awaitPage("Page 1 of 5")
    }

    @Test fun `the chapters load when the network returns`() {
        val content = FakeReaderContent()
        content.onlySaved()
        show(content, chapter = "c2")
        compose.onNodeWithText("Couldn’t open this chapter").assertExists()
        content.networkReturns.value++
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 002 The Ferryman’s Debt").assertExists()
    }

    private fun openList() {
        compose.onNode(hasContentDescription("Chapter 001 Lanterns Out") and SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions)).performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Close chapter list"), 5_000)
        compose.waitForIdle()
    }

    @Test fun `the list says that only saved chapters are shown and tries again`() {
        val content = FakeReaderContent()
        content.onlySaved()
        show(content)
        awaitPage("Page 1 of 5")
        openList()
        compose.onNodeWithText("Showing only the chapters on this phone. Check your connection and try again.").assertExists()
        compose.saveScreenshot("list-only-saved")
        val heading = compose.onNodeWithText("Chapters").getUnclippedBoundsInRoot()
        val notice = compose.onNodeWithText("Showing only", substring = true).getUnclippedBoundsInRoot()
        assertTrue(notice.top - heading.bottom >= 8.dp, "${notice.top - heading.bottom}")
        compose.onNodeWithText("Try again").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Night Market"), 5_000)
        compose.onNodeWithText("Showing only", substring = true).assertDoesNotExist()
        assertEquals(1, content.chapterLoads)
    }

    @Test fun `the list offers the browser check when that is what helps`() {
        var checks = 0
        val content = FakeReaderContent()
        content.onlySaved()
        content.chaptersAction.value = ReaderAction("Open browser check") { ++checks > 0 }
        show(content)
        awaitPage("Page 1 of 5")
        openList()
        compose.onNodeWithText("Open browser check").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Night Market"), 5_000)
        assertEquals(1, checks)
    }

    @Test fun `the list's heading has room above a single chapter`() {
        val content = FakeReaderContent(listOf(5))
        show(content)
        awaitPage("Page 1 of 5")
        openList()
        val heading = compose.onNodeWithText("Chapters").getUnclippedBoundsInRoot()
        val row = compose.onNode(hasText("Lanterns Out") and hasClickAction()).getUnclippedBoundsInRoot()
        assertTrue(row.top - heading.bottom >= 8.dp, "${row.top - heading.bottom}")
    }

    @Test @Config(qualifiers = Screens.INNER) fun `the list that says so, unfolded and with large text`() {
        layout = Screens.inner
        val content = FakeReaderContent()
        content.onlySaved()
        show(content, dark = false, fontScale = 2f)
        awaitPage("Page 1 of 5")
        openList()
        compose.onNodeWithText("Try again").assertExists()
        compose.saveScreenshot("list-only-saved-inner-large")
    }

    @Test fun `a page that keeps failing is not asked for without end`() {
        val content = FakeReaderContent(listOf(40)).apply { failing = setOf(1) }
        show(content)
        awaitPage("Page 1 of 40")
        compose.waitUntil(5_000) { content.asked.toList().containsAll(listOf(0, 1, 2)) }
        awaitLoaded()
        repeat(2) { pages().performCustomAccessibilityActionWithLabel("Next page"); awaitLoaded() }
        val before = content.asked.count { it == 1 }
        // The first time, up to three times with others, and once when it was turned to.
        assertTrue(before <= 5, "$before")
        repeat(20) { pages().performCustomAccessibilityActionWithLabel("Next page"); awaitLoaded() }
        assertTrue(content.asked.count { it == 1 } <= 6)
    }

    @Test fun `a page that needs a browser check opens it and then loads`() {
        var passes = false
        var opened = 0
        val content = FakeReaderContent(listOf(1)).apply {
            failing = setOf(0)
            action = ReaderAction("Open browser check") { opened++; if (passes) failing = emptySet(); passes }
        }
        show(content)
        compose.waitUntilAtLeastOneExists(hasText("Open browser check"), 5_000)
        compose.onNodeWithText("Open browser check").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Page 1 didn’t load").assertExists()
        assertEquals(1, content.asked.count { it == 0 })
        passes = true
        compose.onNodeWithText("Open browser check").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Page 1 didn’t load")).fetchSemanticsNodes().isEmpty() }
        awaitLoaded()
        assertEquals(2, opened)
    }

    @Test fun `a browser check outlives another screen on top`() {
        val passed = CompletableDeferred<Boolean>()
        val content = FakeReaderContent().apply {
            offline = true
            action = ReaderAction("Open browser check") { passed.await() }
        }
        show(content)
        compose.onNodeWithText("Open browser check").performClick()
        away = true
        compose.waitForIdle()
        content.offline = false
        passed.complete(true)
        compose.waitForIdle()
        away = false
        awaitPage("Page 1 of 5")
    }

    @Test fun `chapters that need a browser check open it and then load`() {
        val content = FakeReaderContent()
        content.chapters.value = null
        content.chaptersError.value = "The source asks for a browser check."
        content.chaptersAction.value = ReaderAction("Open browser check") { true }
        show(content)
        compose.onNodeWithText("Open browser check").performClick()
        awaitPage("Page 1 of 5")
    }

    @Test fun `a chapter that cannot be loaded keeps the chapter list in reach`() {
        val content = FakeReaderContent(listOf(8, 2))
        show(content, chapter = "c1")
        awaitPage("Page 1 of 8")
        content.offline = true
        // Turning hides the controls.
        repeat(9) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        compose.waitUntilAtLeastOneExists(hasText("Couldn’t open this chapter"), 5_000)
        compose.onNode(hasContentDescription("Chapter 002 The Ferryman’s Debt") and SemanticsMatcher.keyNotDefined(SemanticsActions.CustomActions)).performClick()
        content.offline = false
        compose.waitUntilAtLeastOneExists(hasText("Lanterns Out"), 5_000)
        compose.onNodeWithText("Lanterns Out").performClick()
        awaitPage("Page 1 of 8")
    }

    @Test fun `when only saved chapters are known the wanted one is not swapped for another`() {
        val content = FakeReaderContent()
        content.onlySaved()
        show(content, chapter = "c2")
        compose.onNodeWithText("Couldn’t open this chapter").assertExists()
        compose.saveScreenshot("missing-chapter")
        assertEquals(0, content.chapterLoads)
        compose.onNodeWithContentDescription("Chapters").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Lanterns Out"), 5_000)
        compose.onNodeWithText("Lanterns Out").performClick()
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out").assertExists()
    }

    @Test fun `the wanted chapter opens once it is known`() {
        val content = FakeReaderContent()
        content.onlySaved()
        show(content, chapter = "c2")
        compose.onNodeWithText("Try again").performClick()
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 002 The Ferryman’s Debt").assertExists()
    }

    private fun twoVersions() = FakeReaderContent().apply {
        chapters.value = listOf(
            ReaderChapter("c1", "001", "Lanterns Out", ChapterState.Missing, "Lamplight Scans"),
            ReaderChapter("c2", "001", "Lanterns Out", ChapterState.Missing, "Tidewater"),
            ReaderChapter("c3", "1002.5", "Night Market", ChapterState.Saved, "Tidewater"),
        )
    }

    @Test fun `versions of one chapter are told apart by who translated them`() {
        show(twoVersions())
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out, Lamplight Scans").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Tidewater"), 5_000)
        compose.onNodeWithText("Lamplight Scans").assertExists()
        compose.onNodeWithContentDescription("Download chapter 001 Lanterns Out, Tidewater").assertExists()
        // Only where it tells them apart.
        compose.onAllNodes(hasText("Tidewater")).assertCountEquals(1)
        compose.saveScreenshot("reader-two-versions")
    }

    @Test fun `all titles of the chapter list start at one line`() {
        show(twoVersions(), fontScale = 2f)
        awaitPage("Page 1 of 5")
        compose.onNode(hasContentDescription("Chapter 001 Lanterns Out", substring = true)).performClick()
        compose.waitUntilAtLeastOneExists(hasText("Night Market"), 5_000)
        fun left(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).onFirst().getUnclippedBoundsInRoot().left
        assertEquals(left("Night Market").value, left("Lanterns Out").value, 1f)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `the drawer follows the finger to the side it is on in a right-to-left language`() {
        layout = Screens.inner
        direction = LayoutDirection.Rtl
        show()
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Download all"), 5_000)
        fun right() = compose.onNodeWithText("Chapters").getUnclippedBoundsInRoot().right
        val before = right()
        assertTrue(before < layout.size.width / 2, "$before")
        compose.onNodeWithText("Chapters").performTouchInput {
            down(center)
            repeat(6) { moveBy(Offset(-40f, 0f), 40) }
        }
        compose.waitForIdle()
        assertTrue(right() < before - 20.dp, "${right()} $before")
        compose.onNodeWithText("Chapters").performTouchInput { up() }
    }

    @Test fun `a chapter that cannot be loaded offers another try`() {
        val content = FakeReaderContent().apply { offline = true }
        show(content)
        compose.onNodeWithText("Check your connection and try again.").assertExists()
        content.offline = false
        compose.onNodeWithText("Try again").performClick()
        awaitPage("Page 1 of 5")
    }

    @Test fun `a damaged page offers another try and the others still show`() {
        val content = FakeReaderContent().apply { damaged = setOf(1) }
        show(content)
        awaitPage("Page 1 of 5")
        pages().performCustomAccessibilityActionWithLabel("Next page")
        compose.waitUntilAtLeastOneExists(hasText("Page 2 didn’t load"), 10_000)
        compose.saveScreenshot("damaged-page")
        content.damaged = emptySet()
        compose.onNode(hasText("Try again")).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Page 2 didn’t load")).fetchSemanticsNodes().isEmpty() }
    }

    @Test fun `an empty chapter leads on`() {
        show(FakeReaderContent(listOf(0, 4)))
        compose.onNodeWithText("No pages").assertExists()
        compose.onNodeWithText("Next chapter").performClick()
        awaitPage("Page 1 of 4")
    }

    @Test fun `chapters that cannot be loaded offer another try`() {
        val content = FakeReaderContent()
        content.chapters.value = null
        content.chaptersError.value = "Check your connection and try again."
        show(content)
        compose.onNodeWithText("Try again").performClick()
        awaitPage("Page 1 of 5")
    }

    @Test fun `the chapter list opens, downloads and switches`() {
        val content = FakeReaderContent(listOf(5, 5, 5, 5))
        show(content)
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Download all"), 5_000)
        compose.onNodeWithContentDescription("On this phone").assertExists()
        compose.onNodeWithContentDescription("Downloading, 64 percent").assertExists()
        compose.onNodeWithText("Queued").assertExists()
        compose.onNodeWithContentDescription("Download chapter 003 Night Market").performClick()
        compose.onNodeWithText("Download all").performClick()
        assertEquals(listOf("c3", "c3"), content.downloaded)
        assertNull(volumeKeys.handler)
        compose.onNodeWithText("Night Market").performClick()
        compose.waitUntilAtLeastOneExists(hasContentDescription("Chapter 003 Night Market"), 5_000)
        assertFalse(exists("Close chapter list"))
    }

    @Test fun `back closes the chapter list first`() {
        show()
        awaitPage("Page 1 of 5")
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Chapters"), 5_000)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Chapters")).fetchSemanticsNodes().isEmpty() }
        assertEquals(0, backs)
    }

    @Test @Config(qualifiers = Screens.INNER) fun `controls are large enough and stay off the hinge`() {
        layout = Screens.halfOpened
        show()
        awaitPage("Page 1 of 5")
        for (label in listOf("Back to Harbor of Paper Lanterns", "Chapter 001 Lanterns Out", "Reading settings", "Next pages", "Previous pages", "Page")) {
            val node = compose.onNodeWithContentDescription(label)
            node.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            val bounds = node.getUnclippedBoundsInRoot()
            assertTrue(bounds.right < 480.dp || bounds.left > 480.dp, "$label is on the hinge: $bounds")
        }
    }

    @Test @Config(qualifiers = Screens.INNER) fun `messages with a button stay off the hinge`() {
        layout = Screens.halfOpened
        show(FakeReaderContent(listOf(1, 0)))
        awaitPage("Page 1 of 1")
        pages().performCustomAccessibilityActionWithLabel("Next pages")
        val next = compose.onNode(hasText("Next chapter") and hasClickAction())
        assertTrue(next.getUnclippedBoundsInRoot().left > 480.dp)
        next.performClick()
        compose.waitUntilAtLeastOneExists(hasText("No pages"), 5_000)
        assertTrue(compose.onNodeWithText("Try again").getUnclippedBoundsInRoot().left > 480.dp)
    }

    @Test fun `screenshots cover dark`() = screenshot("cover-dark", Screens.cover, true, 1f)
    @Test fun `screenshots cover light large text`() = screenshot("cover-light-200", Screens.cover, false, 2f)
    @Test @Config(qualifiers = Screens.PHONE) fun `screenshots phone light`() = screenshot("phone-light", Screens.phone, false, 1f)
    @Test @Config(qualifiers = Screens.PHONE) fun `screenshots phone dark large text`() = screenshot("phone-dark-200", Screens.phone, true, 2f)
    @Test @Config(qualifiers = Screens.INNER) fun `screenshots inner dark`() = screenshot("inner-dark", Screens.inner, true, 1f)
    @Test @Config(qualifiers = Screens.INNER) fun `screenshots half opened light large text`() = screenshot("half-light-200", Screens.halfOpened, false, 2f)

    private fun screenshot(name: String, window: WindowLayout, dark: Boolean, fontScale: Float) {
        layout = window
        show(FakeReaderContent(listOf(23, 5, 5, 5, 5, 5, 5, 5)), dark = dark, fontScale = fontScale)
        awaitPage("Page 1 of 23")
        pages().performCustomAccessibilityActionWithLabel(if (window.useRail) "Next pages" else "Next page")
        showControls()
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Loading page", substring = true)).fetchSemanticsNodes().isEmpty() }
        compose.saveScreenshot("reader-$name")
        compose.onNodeWithContentDescription("Chapter 001 Lanterns Out").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Chapters"), 5_000)
        compose.saveScreenshot("reader-$name-chapters")
    }
}
