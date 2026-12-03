package shiori.android

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.waitUntilAtLeastOneExists
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Runs on shiori-inner; skipped on devices without a fold. `android-avds.sh posture half` first to see HALF_OPENED. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class FoldTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun theSystemReportsAVerticalFoldInTheMiddle() {
        compose.waitUntilAtLeastOneExists(hasText("Downloaded"), 10_000)
        val activity = compose.activity
        val fold = runBlocking {
            withTimeoutOrNull(5_000) {
                WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity)
                    .first { info -> info.displayFeatures.any { it is FoldingFeature } }
                    .displayFeatures.filterIsInstance<FoldingFeature>().first()
            }
        }
        assumeTrue("no fold", fold != null)
        println("fold: $fold separating=${fold!!.isSeparating}")
        assertEquals(FoldingFeature.Orientation.VERTICAL, fold.orientation)
        assertTrue(abs(fold.bounds.centerX() - activity.window.decorView.width / 2) <= 1, "${fold.bounds}")
    }
}
