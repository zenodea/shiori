package shiori.android.ui.repositories

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTextInput
import org.junit.Test
import org.robolectric.annotation.Config
import shiori.android.design.layout.WindowLayout
import shiori.android.fake.FakeContainer
import shiori.android.testing.Screens
import shiori.android.ui.ScreenTestBase
import shiori.android.ui.TestSources
import shiori.android.ui.manyExtensions
import shiori.engine.SourcePreference
import shiori.engine.SourcePreferenceValue
import kotlin.test.assertEquals

@Config(qualifiers = Screens.COVER)
class RepositoriesTest : ScreenTestBase() {
    private val sources = TestSources()
    private val container = FakeContainer(sources = sources)
    private val fingerprint = "5f5f ".repeat(16).trim()

    private fun start(layout: WindowLayout = Screens.cover, dark: Boolean = true, fontScale: Float = 1f) {
        show(layout, dark, fontScale) { RepositoriesScreen(container, it) }
        settle()
    }

    /** The list is built on another thread. */
    private fun settle() = compose.waitUntil(5_000) { compose.onAllNodes(hasText("Available", substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun askToInstall() {
        compose.onNodeWithTag("extensions").performScrollToKey("demo.tide")
        compose.onNodeWithContentDescription("Install Tide Pool").performClick()
        compose.waitForIdle()
    }

    @Test fun `installing asks for trust first and names repository and fingerprint`() {
        start()
        askToInstall()
        assertEquals(emptyList(), sources.calls)
        compose.onNodeWithText("Harbor repository", substring = true).assertExists()
        compose.onNodeWithText(fingerprint).assertExists()
        compose.onNode(isFocused()).assertDoesNotExist()
        compose.onNodeWithText("Trust and continue").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(listOf("trust ${"5f".repeat(32)}", "install demo.tide"), sources.calls)
    }

    @Test fun `not trusting changes nothing`() {
        start()
        askToInstall()
        compose.onNodeWithText("Don’t trust").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(emptyList(), sources.calls)
        compose.onNodeWithContentDescription("Install Tide Pool").assertExists()
    }

    @Test fun `a changed signature is refused with no way round`() {
        start()
        compose.onNodeWithTag("extensions").performScrollToKey("demo.reef")
        compose.onNodeWithContentDescription("Install Reef Reader").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("This extension was refused").assertIsDisplayed()
        compose.onNodeWithText("a1a1 ".repeat(16).trim()).assertExists()
        compose.onNodeWithText("Trust and continue").assertDoesNotExist()
        screenshot("repositories-refused")
        compose.onNodeWithText("Close").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(emptyList(), sources.calls)
    }

    @Test fun `the three steps after a changed signature can all be done`() {
        start()
        compose.onNodeWithTag("extensions").performScrollToKey("demo.reef")
        compose.onNodeWithContentDescription("Install Reef Reader").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("choose Remove", substring = true).assertExists()
        compose.onNodeWithText("starts with a1a1 a1a1 and choose Stop trusting", substring = true).assertExists()
        compose.onNodeWithText("choose Install", substring = true).assertExists()
        compose.onNodeWithText("Close").performScrollTo().performClick()
        // Removing an installed one is in "updates and uninstalls"; this one is not installed.
        compose.onNodeWithText("Repositories").performClick()
        compose.onNodeWithText("a1a1 a1a1", substring = true).performScrollTo().performClick()
        compose.onNodeWithText("Stop trusting").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Extensions").performClick()
        settle()
        compose.onNodeWithTag("extensions").performScrollToKey("demo.reef")
        compose.onNodeWithContentDescription("Install Reef Reader").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Trust this signature?").assertExists()
        compose.onNodeWithText(fingerprint).assertExists()
        assertEquals(emptyList(), sources.calls)
    }

    @Test fun `folding in the middle of the trust dialog keeps it open and unanswered`() {
        start()
        askToInstall()
        for (next in listOf(Screens.inner, Screens.halfOpened, Screens.phone, Screens.cover)) {
            layout = next
            compose.waitForIdle()
            compose.onNodeWithText(fingerprint).assertExists()
        }
        assertEquals(emptyList(), sources.calls)
    }

    @Test fun `folding keeps the search, the language and the open extension`() {
        start()
        compose.onNodeWithContentDescription("Search extensions").performClick()
        compose.onNodeWithContentDescription("Search extensions").performTextInput("lantern")
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Tide Pool")).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Lantern Library").performClick()
        compose.onNodeWithText("Remove").performClick()
        for (next in listOf(Screens.inner, Screens.cover, Screens.halfOpened)) {
            layout = next
            compose.waitForIdle()
            compose.onNodeWithText("Remove Lantern Library?").assertExists()
        }
        compose.onNodeWithText("Keep").performClick()
        compose.onNodeWithText("lantern").assertExists()
        compose.onNodeWithText("Source settings").assertExists()
    }

    @Test fun `process death asks again from a fresh check`() {
        val restoration = StateRestorationTester(compose)
        layout = Screens.cover
        restoration.setContent { Window { RepositoriesScreen(container, it) } }
        settle()
        askToInstall()
        compose.runOnUiThread { compose.activity.viewModelStore.clear() }
        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithText(fingerprint).assertExists()
        assertEquals(emptyList(), sources.calls)
    }

    @Test fun `adding a repository warns and checks the address`() {
        start()
        compose.onNodeWithText("Repositories").performClick()
        compose.onNodeWithText("Add repository").performClick()
        compose.onNodeWithText("Extensions are programs other people wrote.", substring = true).assertExists()
        compose.onNodeWithContentDescription("Address").performTextInput("http://repo.example/index.min.json")
        compose.onNodeWithText("Add").performScrollTo().performClick()
        compose.onNodeWithText("The address has to start with https://").assertExists()
        screenshot("repositories-add-error")
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        compose.onNodeWithText("Add repository").performClick()
        compose.onNodeWithContentDescription("Address").performTextInput(" https://other.example/index.min.json ")
        compose.onNodeWithText("Add").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("other.example").assertIsDisplayed()
    }

    @Test fun `removing a repository asks first`() {
        start()
        compose.onNodeWithText("Repositories").performClick()
        compose.onNodeWithContentDescription("Remove Harbor repository").performClick()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Harbor repository").assertDoesNotExist()
    }

    @Test fun `without a repository it opens there`() {
        sources.noRepositories = true
        sources.catalog = emptyList()
        show(Screens.cover) { RepositoriesScreen(container, it) }
        compose.onNodeWithText("Add repository").assertIsDisplayed()
        screenshot("repositories-none")
    }

    @Test fun `language narrows what can be installed`() {
        sources.catalog = manyExtensions(40)
        start()
        compose.onNodeWithText("All languages").performClick()
        compose.onNodeWithText("Japanese").performScrollTo().performClick()
        // Japanese and all-language extensions, and the installed ones.
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Available (9)")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Installed (2)").assertExists()
        compose.onNodeWithText("Updates (1)").assertExists()
    }

    @Test fun `the language dialog opens at the current language`() {
        val codes = listOf("ar", "bg", "cs", "da", "de", "el", "en", "es", "fi", "fr", "he", "hi", "hu", "id", "it", "ja", "ko", "ms", "nl", "no", "pl", "pt", "ro", "ru", "sv", "th", "tr", "uk", "vi", "zh")
        sources.catalog = codes.mapIndexed { i, code -> manyExtensions(40)[i + 3].copy(language = code, isInstalled = false, hasUpdate = false) }
        start()
        compose.onNodeWithText("All languages").performClick()
        compose.onNodeWithText("Vietnamese").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Available (1)")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Vietnamese").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Vietnamese") and isSelected()).assertIsDisplayed()
        compose.onNodeWithText("Arabic").assertIsNotDisplayed()
    }

    @Test fun `a source's settings are shown and set`() {
        val choice = SourcePreference.Choice("q", "Image quality", "Now: %s", true, listOf("High" to "h", "Low" to "l"), "h")
        sources.preferences = listOf(
            SourcePreference.Toggle("t", "Smaller covers", "Saves data", true, checked = true),
            choice,
            SourcePreference.MultiChoice("m", "Groups", null, true, listOf("One" to "1", "Two" to "2"), setOf("1")),
            SourcePreference.Text("x", "Mirror", null, true, "example.org"),
            SourcePreference.Toggle("d", "Not now", null, enabled = false, checked = false),
        )
        start()
        compose.onNodeWithText("Hoshi Scans").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("English").performClick()
        compose.waitForIdle()
        screenshot("repositories-source-settings")
        compose.onNodeWithText("Smaller covers").assertIsOn().performClick()
        compose.onNodeWithText("Now: High").performClick()
        compose.onNodeWithText("Low").performClick()
        compose.onNodeWithText("Groups").performClick()
        compose.onNodeWithText("Two").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Mirror").performClick()
        compose.onNodeWithContentDescription("Mirror").performTextInput("www.")
        compose.onNodeWithText("Save").performClick()
        compose.waitForIdle()
        assertEquals(
            listOf(
                "t" to SourcePreferenceValue.Bool(false),
                "q" to SourcePreferenceValue.Text("l"),
                "m" to SourcePreferenceValue.Choices(setOf("1", "2")),
            ),
            sources.set.take(3),
        )
        assertEquals("x", sources.set.last().first)
    }

    @Test fun `updates and uninstalls`() {
        start()
        compose.onNodeWithContentDescription("Update Lantern Library").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Update Lantern Library")).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Lantern Library").performClick()
        compose.onNodeWithText("Remove").assertIsEnabled().performClick()
        compose.onNodeWithText("Remove Lantern Library?").assertExists()
        compose.onAllNodes(hasText("Remove")).let { it[it.fetchSemanticsNodes().lastIndex].performClick() }
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Install Lantern Library")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun coverDark() = shot("cover-dark", Screens.cover)
    @Test fun coverLight() = shot("cover-light", Screens.cover, dark = false)
    @Test fun coverLargeText() = shot("cover-200", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.INNER) fun inner() = shot("inner-dark", Screens.inner)
    @Test @Config(qualifiers = Screens.INNER) fun halfOpened() = shot("half-opened", Screens.halfOpened)

    private fun shot(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        sources.catalog = manyExtensions()
        start(layout, dark, fontScale)
        screenshot("repositories-$name")
        sources.catalog = null
        compose.onNodeWithTag("extensions").performScrollToKey("demo.many.x9")
        compose.onNodeWithContentDescription("Install Example Source 0009").assertExists()
    }

    @Test fun trustCover() = trustShot("cover-dark", Screens.cover)
    @Test @Config(qualifiers = Screens.INNER) fun trustHalfOpened() = trustShot("half-opened", Screens.halfOpened)

    private fun trustShot(name: String, layout: WindowLayout) {
        start(layout)
        askToInstall()
        screenshot("trust-$name")
    }
}
