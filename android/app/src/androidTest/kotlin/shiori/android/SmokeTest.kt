package shiori.android

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The real activity on a device or emulator, with the debug build's made-up content. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SmokeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun tab(name: String) = compose.onNode(hasText(name) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test fun walksThroughTheApp() {
        assumeTrue(BuildConfig.USE_FAKES)
        compose.waitUntilAtLeastOneExists(hasText("Harbor of Paper Lanterns"), 10_000)
        tab("Browse").performClick()
        tab("Browse").assertIsSelected()
        pressBack()
        tab("Home").assertIsSelected()
        tab("Updates").performClick()
        tab("Downloads").performClick()
        tab("Downloads").assertIsSelected()
        tab("Library").performClick()
        compose.onNode(hasText("Harbor of Paper Lanterns") and hasAnyAncestor(hasTestTag("shelf"))).performClick()
        // Unfolded, the shelf shows the manga beside the covers; its second button opens the screen.
        if (compose.onAllNodesWithTag("detail").fetchSemanticsNodes().isNotEmpty()) {
            compose.waitUntilAtLeastOneExists(hasText("Get the other", substring = true), 10_000)
            compose.onNodeWithText("Get the other", substring = true).performClick()
        }
        compose.waitUntilAtLeastOneExists(hasText("30 of 42", substring = true), 10_000)
        compose.onNodeWithText("Read").performClick()
        compose.onNodeWithContentDescription("Reading settings").performClick()
        compose.onNodeWithText("Repositories and extensions").performScrollTo().performClick()
        pressBack()
        pressBack()
        pressBack()
        pressBack()
        tab("Library").assertIsSelected()
    }

    @Test fun keepsTheScreenWhenRecreated() {
        assumeTrue(BuildConfig.USE_FAKES)
        compose.waitUntilAtLeastOneExists(hasText("Moonlit Market"), 10_000)
        compose.onNode(hasText("Moonlit Market") and hasAnyAncestor(hasTestTag("home"))).performClick()
        compose.onNodeWithText("Read").assertExists()
        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("Read").assertExists()
    }
}
