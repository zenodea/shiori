package shiori.android.reader

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.compose.ui.unit.dp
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
class FakeReaderContent(private val pagesPerChapter: List<Int> = listOf(5, 5, 5), private val landscape: Set<Int> = emptySet()) : ReaderContent {
    override val mangaTitle = "Harbor of Paper Lanterns"
    private val titles = listOf("Lanterns Out", "The Ferryman’s Debt", "Night Market", "Stones for Luck")
    private val states = listOf(ChapterState.Saved, ChapterState.Downloading(64), ChapterState.Missing, ChapterState.Queued)
    private val loaded = pagesPerChapter.indices.map {
        ReaderChapter("c${it + 1}", "%03d".format(it + 1), titles[it % titles.size], states[it % states.size])
    }
    override val chapters = MutableStateFlow<List<ReaderChapter>?>(loaded)
    override val chaptersError = MutableStateFlow<String?>(null)
    val downloaded = mutableListOf<String>()
    var offline = false
    var damaged = emptySet<Int>()

    /** When set, what [neighbour] answers going forward and back. */
    var neighbours: Pair<String, String>? = null
    override fun neighbour(chapterId: String, forward: Boolean): String? =
        neighbours?.let { if (forward) it.first else it.second } ?: super.neighbour(chapterId, forward)

    override fun retryChapters() {
        chaptersError.value = null
        chapters.value = loaded
    }

    override suspend fun loadPages(chapterId: String): List<ReaderPage> {
        if (offline) throw IOException()
        return List(pagesPerChapter[chapterId.drop(1).toInt() - 1]) { ReaderPage("$it") }
    }

    override suspend fun loadImage(page: ReaderPage): ByteArray = when (val index = page.key.toInt()) {
        in damaged -> byteArrayOf(1, 2, 3)
        in landscape -> image(300, 200)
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
    private var settingsOpened = 0
    private var layout by mutableStateOf(Screens.cover)

    private fun show(
        content: FakeReaderContent = FakeReaderContent(),
        chapter: String? = "c1",
        settings: ReaderSettings = ReaderSettings(),
        dark: Boolean = true,
        fontScale: Float = 1f,
        restoration: StateRestorationTester? = null,
    ) {
        val body: @Composable () -> Unit = {
            TestWindow(layout, dark, fontScale) {
                CompositionLocalProvider(LocalVolumeKeys provides volumeKeys) {
                    Reader(content, chapter, settings, onBack = { backs++ }, onOpenSettings = { settingsOpened++ })
                }
            }
        }
        if (restoration != null) restoration.setContent(body) else compose.setContent(body)
        compose.waitForIdle()
    }

    private fun awaitPage(text: String) = compose.waitUntilAtLeastOneExists(hasContentDescription(text), 10_000)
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
        repeat(5) { pages().performCustomAccessibilityActionWithLabel("Next page") }
        awaitPage("End of the chapter")
        compose.onNode(hasText("Next chapter") and hasClickAction()).performClick()
        awaitPage("Page 1 of 5")
        showControls()
        compose.onNodeWithContentDescription("Chapter 002 The Ferryman’s Debt").assertExists()
        repeat(2) { pages().performCustomAccessibilityActionWithLabel("Previous page") }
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
