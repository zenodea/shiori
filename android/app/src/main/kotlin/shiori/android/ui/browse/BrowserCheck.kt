package shiori.android.ui.browse

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import shiori.engine.EngineError
import shiori.sourceapi.ChallengeActivity

internal const val OPEN_BROWSER_CHECK = "Open browser check"

/** Opens a site's browser check. [onResult] gets true when the site let the user through. */
@Composable
internal fun rememberBrowserCheck(onResult: (passed: Boolean) -> Unit): (EngineError.CloudflareChallenge) -> Unit {
    val launcher = rememberLauncherForActivityResult(BrowserCheck, onResult)
    return remember(launcher) { { check -> launcher.launch(check) } }
}

private object BrowserCheck : ActivityResultContract<EngineError.CloudflareChallenge, Boolean>() {
    override fun createIntent(context: Context, input: EngineError.CloudflareChallenge): Intent =
        ChallengeActivity.intent(context, input.url, input.userAgent)

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean = resultCode == Activity.RESULT_OK
}
