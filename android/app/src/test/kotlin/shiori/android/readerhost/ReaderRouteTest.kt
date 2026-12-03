package shiori.android.readerhost

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import kotlinx.coroutines.CompletableDeferred
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import shiori.android.catalog.toRef
import shiori.android.di.AppContainer
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.fake.FakeDownloads
import shiori.android.fake.FakeSources
import shiori.android.nav.rememberNavigator
import shiori.android.testing.Screens
import shiori.android.testing.TestWindow
import shiori.core.Chapter
import shiori.engine.SourcesFacade

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = Screens.COVER)
class ReaderRouteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val answer = CompletableDeferred<List<Chapter>>()
    private val all = Demo.chapters(Demo.harbor)

    private fun container(): AppContainer {
        val sources = object : SourcesFacade by FakeSources() {
            override suspend fun chapters(mangaId: String) = answer.await()
        }
        return FakeContainer(sources, FakeDownloads().apply { save(Demo.harbor, all.filter { it.number in 5.0..10.0 }) })
    }

    @androidx.compose.runtime.Composable
    private fun Route(container: AppContainer, chapterId: String?) {
        val store = remember { ViewModelStore() }
        val owner = object : ViewModelStoreOwner { override val viewModelStore = store }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            TestWindow(Screens.cover) { ReaderRoute(container, rememberNavigator(), Demo.harbor.toRef(), chapterId) }
        }
    }

    private fun shows(number: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(number, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun name(number: Int) = all.first { it.number == number.toDouble() }.name

    @Test fun `without a chapter it stays with the first one known when earlier ones arrive`() {
        val container = container()
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Route(container, null) }
        shows(name(5))
        answer.complete(all)
        // Let the longer list arrive.
        repeat(10) { Thread.sleep(50); compose.waitForIdle() }
        shows(name(5))
        restoration.emulateSavedInstanceStateRestore()
        shows(name(5))
    }

    @Test fun `a chapter that is not saved waits for the source`() {
        val container = container()
        compose.setContent { Route(container, "${Demo.harbor.id}:2") }
        repeat(6) { Thread.sleep(50); compose.waitForIdle() }
        compose.onNode(hasText(name(5), substring = true)).assertDoesNotExist()
        answer.complete(all)
        shows(name(2))
    }
}
