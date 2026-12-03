package shiori.android.ui.activity

import android.app.Activity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.robolectric.annotation.Config
import shiori.android.catalog.toRef
import shiori.android.design.layout.WindowLayout
import shiori.android.downloads.DownloadItem
import shiori.android.downloads.WaitReason
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.fake.FakeDownloads
import shiori.android.nav.Route
import shiori.android.testing.Screens
import shiori.android.ui.ScreenTestBase
import shiori.android.ui.answerCheck
import shiori.app.library.DownloadStatus
import shiori.engine.EngineError
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Config(qualifiers = Screens.COVER)
class ActivityTest : ScreenTestBase() {
    private val downloads = FakeDownloads.demo().also {
        it.items.value += DownloadItem(
            "failed", Demo.manga.last(), DownloadStatus.FAILED, chapterTotal = 5, chaptersDone = 2, error = "The site answered with HTTP error 500.",
        )
    }
    private val container = FakeContainer(downloads = downloads)

    private fun start(layout: WindowLayout = Screens.cover, dark: Boolean = true, fontScale: Float = 1f) =
        show(layout, dark, fontScale) { ActivityScreen(container, it) }

    private fun status(id: String) = downloads.items.value.firstOrNull { it.id == id }?.status

    @Test fun `says what runs, what waits and why, and what finished`() {
        start()
        compose.onNodeWithText("Chapter 7 of 12", substring = true, useUnmergedTree = true).assertExists()
        compose.onNodeWithText("58%", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("12 chapters, waiting for Wi-Fi", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("14 chapters on this phone", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun `cancels, retries and reads`() {
        start()
        compose.onNodeWithContentDescription("Cancel Quiet Engine").performScrollTo().performClick()
        assertEquals(DownloadStatus.CANCELLED, status("engine"))
        compose.onNodeWithText("Try again").performScrollTo().performClick()
        assertEquals(DownloadStatus.QUEUED, status("failed"))
        compose.onNodeWithContentDescription("Read Moonlit Market").performScrollTo().performClick()
        assertTrue(navigator.current is Route.Reader)
    }

    @Test fun `Read opens the first chapter that was saved by this download`() {
        val all = Demo.chapters(Demo.market)
        downloads.items.value = listOf(
            DownloadItem("market", Demo.market, DownloadStatus.COMPLETE, 2, 2, savedChapterIds = setOf("${Demo.market.id}:16", "${Demo.market.id}:15")),
        )
        start()
        compose.onNodeWithContentDescription("Read Moonlit Market").performClick()
        assertEquals(Route.Reader(Demo.market.toRef(), "${Demo.market.id}:15"), navigator.current)
        // One that was deleted since does not count.
        runBlocking { downloads.removeChapters(Demo.market, listOf("${Demo.market.id}:15")) }
        assertEquals("${Demo.market.id}:16", downloads.items.value.single().firstChapter(downloads.library.value))
        runBlocking { downloads.removeChapters(Demo.market, all.map { it.id } - "${Demo.market.id}:9") }
        assertEquals("${Demo.market.id}:9", downloads.items.value.single().firstChapter(downloads.library.value))
        runBlocking { downloads.removeManga(Demo.market) }
        assertEquals(null, downloads.items.value.single().firstChapter(downloads.library.value))
    }

    @Test fun `a browser check is opened, and passing it tries again`() {
        downloads.items.value = listOf(
            DownloadItem(
                "failed", Demo.market, DownloadStatus.FAILED, 2, error = "The source asks for a browser check.",
                browserCheck = EngineError.CloudflareChallenge("https://example.org", "agent"),
            ),
        )
        start()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.answerCheck(Activity.RESULT_CANCELED) { compose.onNodeWithText("Open browser check").performClick() }
        assertEquals(DownloadStatus.FAILED, status("failed"))
        compose.answerCheck(Activity.RESULT_OK) { compose.onNodeWithText("Open browser check").performClick() }
        assertEquals(DownloadStatus.QUEUED, status("failed"))
    }

    @Test fun `clearing finished keeps running and failed downloads`() {
        start()
        compose.onNodeWithText("Clear finished").performScrollTo().performClick()
        assertEquals(listOf("letters", "harbor", "engine", "failed"), downloads.items.value.map { it.id })
        compose.onNodeWithText("Finished").assertDoesNotExist()
    }

    @Test fun `empty says what will show up here`() {
        show(Screens.cover) { ActivityScreen(FakeContainer(downloads = FakeDownloads()), it) }
        compose.onNodeWithText("Nothing downloaded yet").assertIsDisplayed()
        screenshot("activity-empty")
    }

    @Test fun `every wait has its reason`() {
        val item = DownloadItem("x", Demo.harbor, DownloadStatus.QUEUED, 1)
        assertEquals("1 chapter, waiting", item.waiting())
        assertEquals("1 chapter, waiting for a connection", item.copy(waitingFor = WaitReason.NETWORK).waiting())
        assertEquals("1 chapter, waiting for free space", item.copy(waitingFor = WaitReason.STORAGE).waiting())
    }

    @Test fun coverDark() = shot("cover-dark", Screens.cover)
    @Test fun coverLight() = shot("cover-light", Screens.cover, dark = false)
    @Test fun coverLargeText() = shot("cover-200", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.PHONE) fun phone() = shot("phone-dark", Screens.phone)
    @Test @Config(qualifiers = Screens.INNER) fun inner() = shot("inner-dark", Screens.inner)
    @Test @Config(qualifiers = Screens.INNER) fun innerLargeText() = shot("inner-200", Screens.inner, fontScale = 2f, dark = false)

    private fun shot(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        start(layout, dark, fontScale)
        screenshot("activity-$name")
    }
}
