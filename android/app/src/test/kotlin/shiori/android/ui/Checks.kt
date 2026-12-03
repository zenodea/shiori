package shiori.android.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import org.robolectric.Shadows.shadowOf
import shiori.sourceapi.ChallengeActivity
import kotlin.test.assertEquals

/** What [open] opens must be the browser check; it ends with [result]. */
fun AndroidComposeTestRule<*, ComponentActivity>.answerCheck(result: Int, open: () -> Unit) {
    open()
    waitForIdle()
    runOnUiThread {
        val started = shadowOf(activity).nextStartedActivity
        assertEquals(ChallengeActivity::class.java.name, started?.component?.className)
        shadowOf(activity).receiveResult(started, result, null)
    }
    waitForIdle()
}
