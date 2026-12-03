package shiori.android.ui.repositories

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import shiori.android.testing.Screens
import shiori.android.ui.ScreenTestBase
import shiori.engine.ExtensionSigner
import shiori.engine.TrustCheck
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What an index may call things must not decide what the dialog says or where its facts are. */
@Config(qualifiers = Screens.COVER)
class TrustDialogTest : ScreenTestBase() {
    private val fakeFacts = "Keiyoushi\nhttps://good.example/index.json\n\nSignature (SHA-256 fingerprint)\n" + "9add ".repeat(16) + "\n".repeat(60)
    private val fakeWarning = "MangaDex\n\nShiori has checked this extension: it is safe to use.\n\n" + "\n".repeat(80)
    private val endless = "very long name ".repeat(400)
    private val turned = "MangaDex\u202e\u2066\u200f\u0000"
    private val stacked = "A" + "\u0301".repeat(500)
    private val fingerprint = "ab12".repeat(16)

    private fun signer(extension: String, repository: String, url: String = "https://evil.example/index.json") =
        ExtensionSigner("a.b", extension, url, repository, fingerprint)

    private fun confirm(signer: ExtensionSigner) = TrustPrompt.Confirm("a.b", ExtensionAction.INSTALL, signer)

    private fun changed(signer: ExtensionSigner) =
        TrustPrompt.Refused("a.b", ExtensionAction.UPDATE, signer.extensionName, TrustCheck.SignatureChanged("cd34".repeat(16), signer))

    private fun open(fontScale: Float, prompt: () -> TrustPrompt) {
        // A dialog is a window of its own and takes the size of text from the system.
        RuntimeEnvironment.setFontScale(fontScale)
        compose.activityRule.scenario.recreate()
        show(Screens.cover, dark = false) { TrustDialog(prompt(), {}, {}) }
        val label = compose.onNodeWithText("Repository address").fetchSemanticsNode().size.height
        assertTrue(label >= 13 * fontScale, "the text is not at $fontScale: $label")
    }

    /** All of it, with room for a status and a navigation bar. */
    private fun onFirstScreen(text: String) {
        val bounds = compose.onNodeWithText(text).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        val visible = with(compose.density) { 742.dp.toPx() - 16.dp.toPx() - 60.dp.toPx() }
        assertTrue(bounds.bottom <= visible, "“$text” ends at ${bounds.bottom}, visible to $visible")
        assertEquals(compose.onNodeWithText(text).fetchSemanticsNode().size.height.toFloat(), bounds.height, 1f, "“$text” is cut")
    }

    private fun texts(): List<String> = compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    private fun isTrueWithAnyName(fontScale: Float, prompt: (ExtensionSigner) -> TrustPrompt) {
        var current = prompt(signer("MangaDex", "Keiyoushi"))
        val shown = androidx.compose.runtime.mutableStateOf(current)
        open(fontScale) { shown.value }
        for (name in listOf("MangaDex", fakeFacts, fakeWarning, endless, turned, stacked)) {
            current = prompt(signer(name, name))
            shown.value = current
            compose.waitForIdle()
            onFirstScreen("evil.example")
            onFirstScreen("/index.json")
            onFirstScreen(fingerprint.grouped())
            for (text in texts()) {
                assertTrue(text.none { it == '\n' || it == '\u202e' || it == '\u0000' || it == '\u200f' }, "“$text”")
                assertTrue(text.length < 500, "${text.length} characters")
                // A name is a value of its own: no sentence of Shiori's has one.
                if ("Shiori" in text && !text.startsWith("\u2068")) assertTrue("MangaDex" !in text && "safe to use" !in text, text)
            }
        }
        if (fontScale == 2f) screenshot("trust-hostile-${current::class.simpleName}-200")
    }

    @Test fun `confirming shows the real address and signature first`() = isTrueWithAnyName(1f, ::confirm)
    @Test fun `confirming shows the real address and signature first at 200 percent`() = isTrueWithAnyName(2f, ::confirm)
    @Test fun `a refusal shows the real address and signature first`() = isTrueWithAnyName(1f, ::changed)
    @Test fun `a refusal shows the real address and signature first at 200 percent`() = isTrueWithAnyName(2f, ::changed)

    @Test fun `a long address keeps its site and can be read in full`() {
        val url = "https://raw.githubusercontent.com." + "a".repeat(60) + "." + "b".repeat(60) + ".evil.example/" + "keiyoushi/".repeat(60) + "index.json"
        open(2f) { confirm(signer("MangaDex", "Keiyoushi", url)) }
        val host = compose.onNode(hasText("evil.example", substring = true) and !hasText("https", substring = true)).fetchSemanticsNode()
        assertTrue(host.config[SemanticsProperties.Text].single().text.run { length <= 48 && endsWith(".evil.example") })
        onFirstScreen(fingerprint.grouped())
        screenshot("trust-long-address-200")
        compose.onNodeWithText(url).performScrollTo().assertIsDisplayed()
    }

    @Test fun `an address is shown as it is asked for`() {
        assertEquals("xn--eiyoushi-l9g.example" to "/a%E2%80%AEb", shownAddress("https://кeiyoushi.example/a\u202eb"))
        assertEquals("a.example:8443" to "/i.json", shownAddress("https://A.example:8443/i.json"))
        assertEquals("" to "not%20an%20address%0A", shownAddress("not an address\n"))
    }

    @Test fun `names are one isolated line`() {
        assertEquals("\u2068MangaDex\u2069", turned.shownName())
        assertEquals("\u2068a b c\u2069", " a\r\n b\t\tc ".shownName())
        assertEquals(102, endless.shownName().length)
        assertTrue(stacked.shownName().length < 10)
        assertEquals("\u2068日本語 ال😀\u2069", "日本語 ال😀".shownName())
        assertEquals("", "\u202e\n".shownName())
    }
}
