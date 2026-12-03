package shiori.android

import android.os.Bundle
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Only a real system ends an app for a saved state that is too large. */
@RunWith(AndroidJUnit4::class)
class SavedStateTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun leavingWithAHugeStateIsNoCrash() {
        compose.activityRule.scenario.onActivity { activity ->
            activity.savedStateRegistry.registerSavedStateProvider("huge") { Bundle().apply { putString("x", "a".repeat(600_000)) } }
        }
        InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent 3").close()
        Thread.sleep(6_000)
        assertEquals(Lifecycle.State.CREATED, compose.activityRule.scenario.state)
    }
}
