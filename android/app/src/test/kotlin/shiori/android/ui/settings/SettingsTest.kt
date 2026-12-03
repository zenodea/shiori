package shiori.android.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Test
import org.robolectric.annotation.Config
import shiori.android.design.layout.WindowLayout
import shiori.android.fake.FakeContainer
import shiori.android.fake.FakeSettings
import shiori.android.nav.Route
import shiori.android.settings.PageOrder
import shiori.android.settings.ShioriSettings
import shiori.android.settings.ThemeMode
import shiori.android.testing.Screens
import shiori.android.ui.ScreenTestBase
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@Config(qualifiers = Screens.COVER)
class SettingsTest : ScreenTestBase() {
    private val settings = FakeSettings()
    private val container = FakeContainer(settings = settings)

    private fun start(layout: WindowLayout = Screens.cover, dark: Boolean = true, fontScale: Float = 1f) =
        show(layout, dark, fontScale) { SettingsScreen(container, it) }

    @Test fun `every setting is stored`() {
        start()
        listOf("Light", "Left to right", "Two pages when unfolded or sideways", "Volume keys turn pages", "Keep screen on", "Download on Wi-Fi only")
            .forEach { compose.onNodeWithText(it).performScrollTo().performClick() }
        compose.waitForIdle()
        assertEquals(
            ShioriSettings(ThemeMode.LIGHT, PageOrder.LEFT_TO_RIGHT, twoPagesWhenWide = false, volumeKeysTurnPages = false, keepScreenOn = false, downloadOnWifiOnly = false),
            settings.settings.value,
        )
    }

    @Test fun `sums up downloads and sources and leads on`() {
        start()
        compose.onNodeWithText("4 manga · 84 chapters", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("1 repository · 3 sources installed").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Version", substring = true).assertExists()
        compose.onNodeWithText("Open source licences").performScrollTo().performClick()
        assertEquals(Route.Licences, navigator.current)
    }

    @Test fun `licences open in full and back returns to the list`() {
        show(Screens.cover) { LicencesScreen(container, it) }
        compose.onNodeWithText("jsoup").performScrollTo().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Jonathan Hedley", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        screenshot("licences-text")
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Open source licences").assertIsDisplayed()
    }

    @Test @Config(qualifiers = Screens.INNER) fun `licences show both when unfolded`() {
        show(Screens.inner) { LicencesScreen(container, it) }
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("TERMS AND CONDITIONS", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        screenshot("licences-inner")
    }

    @Test fun `every licence has its text, and everything packaged or noticed is listed`() {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        fun text(name: String) = assets.open("licenses/$name").bufferedReader().use { it.readText() }
        licences.forEach { assertTrue(paragraphs(text(it.asset)).isNotEmpty(), it.title) }
        assertEquals(File("../../LICENSE").readText(), text("Apache-2.0.txt"))
        val notices = File("../../THIRD_PARTY_NOTICES.md").readText()
        assertEquals(notices, text("THIRD_PARTY_NOTICES.md"))
        assertEquals(File("../sourceapi/NOTICE.md").readText(), text("Mihon-NOTICE.md"))

        val listed = licences.map { it.asset }.toSet()
        assertEquals(assets.list("licenses")!!.toSet(), listed)
        val android = notices.substringAfter("## Android app").substringBefore("\n## ")
        val named = Regex("`([\\w.-]+\\.txt)`").findAll(android).map { it.groupValues[1] }.toSet()
        assertEquals(named, listed.filter { it.endsWith(".txt") }.toSet())
    }

    @Test fun `hard line breaks are undone, lists are kept`() {
        assertEquals(
            listOf(Paragraph("Title", heading = true), Paragraph("one two"), Paragraph("• a b\n• c")),
            paragraphs("# Title\n\none\n  two\n\n- **a**\n  b\n- c\n\n-----\n"),
        )
    }

    @Test fun coverDark() = shot("cover-dark", Screens.cover)
    @Test fun coverLargeText() = shot("cover-200", Screens.cover, fontScale = 2f)
    @Test @Config(qualifiers = Screens.INNER) fun inner() = shot("inner-light", Screens.inner, dark = false)
    @Test @Config(qualifiers = Screens.INNER) fun innerLargeText() = shot("inner-200", Screens.inner, fontScale = 2f)

    private fun shot(name: String, layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f) {
        start(layout, dark, fontScale)
        screenshot("settings-$name")
    }
}
