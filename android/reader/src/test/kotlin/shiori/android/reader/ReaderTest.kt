package shiori.android.reader

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import kotlin.test.assertEquals

/** [ReaderContent] for tests of this module: plain lists, nothing loads. */
class FakeReaderContent(chapterCount: Int = 3) : ReaderContent {
    override val mangaTitle = "Harbor of Paper Lanterns"
    override val chapters = MutableStateFlow<List<ReaderChapter>?>(
        (1..chapterCount).map { ReaderChapter("c$it", "%03d".format(it), "Chapter $it", ChapterState.Saved) },
    )
    override val chaptersError = MutableStateFlow<String?>(null)
    val downloaded = mutableListOf<String>()
    override fun retryChapters() = Unit
    override suspend fun loadPages(chapterId: String) = List(5) { ReaderPage("$chapterId/$it") }
    override suspend fun loadImage(page: ReaderPage) = byteArrayOf()
    override fun download(chapterIds: List<String>) {
        downloaded += chapterIds
    }

    override fun describe(error: Throwable) = "Something went wrong. Try again."
}

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = Screens.COVER)
class ReaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `opens the chapter it was given and goes back`() {
        var backs = 0
        compose.setContent {
            TestWindow(Screens.cover) { Reader(FakeReaderContent(), "c2", ReaderSettings(), onBack = { backs++ }, onOpenSettings = {}) }
        }
        compose.onNodeWithText("002 Chapter 2").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(1, backs)
    }
}
