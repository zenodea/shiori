package shiori.android.ui.browse

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import shiori.android.catalog.forUser
import shiori.android.design.parts.ErrorState
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import java.io.IOException
import java.time.Duration

/** What stands in the way of a list, and the one thing that helps. */
internal data class SourceProblem(val title: String, val message: String, val help: Help) {
    sealed interface Help {
        data object Retry : Help
        data class Wait(val millis: Long) : Help
        data class Challenge(val url: String, val userAgent: String) : Help
        data object Extensions : Help
    }
}

internal fun Throwable.asProblem(sourceName: String): SourceProblem {
    if (this is ExtensionNotTrustedException) {
        return SourceProblem("$sourceName is not trusted", forUser(), SourceProblem.Help.Extensions)
    }
    val error = (this as? EngineException)?.error ?: if (this is IOException) EngineError.NetworkUnavailable else null
    return when (error) {
        EngineError.NetworkUnavailable -> SourceProblem("$sourceName can’t be reached", error.forUser(), SourceProblem.Help.Retry)
        EngineError.RateLimited -> {
            val wait = (this as? EngineException)?.retryAfter ?: Duration.ofSeconds(30)
            SourceProblem("Too many requests", "$sourceName asks you to wait ${wait.inWords()}.", SourceProblem.Help.Wait(wait.toMillis()))
        }
        is EngineError.CloudflareChallenge -> SourceProblem(
            "Browser check needed",
            "$sourceName wants to see that you are a person. Open the check, finish it, and Shiori carries on.",
            SourceProblem.Help.Challenge(error.url, error.userAgent),
        )
        is EngineError.IncompatibleExtension -> SourceProblem("$sourceName needs an update", error.forUser(), SourceProblem.Help.Extensions)
        is EngineError.ExtensionFailed -> SourceProblem("$sourceName had a problem", error.forUser(), SourceProblem.Help.Retry)
        else -> SourceProblem("That didn’t work", forUser(), SourceProblem.Help.Retry)
    }
}

internal fun Duration.inWords(): String {
    val seconds = maxOf(1, toMillis().plus(999).div(1000))
    val minutes = (seconds + 59) / 60
    return when {
        seconds < 90 -> if (seconds == 1L) "1 second" else "$seconds seconds"
        minutes < 90 -> "$minutes minutes"
        else -> "${(minutes + 59) / 60} hours"
    }
}

@Composable
internal fun SourceProblemState(
    problem: SourceProblem,
    failedAt: Long,
    onRetry: () -> Unit,
    onExtensions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val challenge = rememberLauncherForActivityResult(ChallengeContract()) { passed -> if (passed) onRetry() }
    when (val help = problem.help) {
        SourceProblem.Help.Retry -> ErrorState(problem.title, problem.message, modifier, onAction = onRetry)
        SourceProblem.Help.Extensions ->
            ErrorState(problem.title, problem.message, modifier, "Open extensions", onExtensions)
        is SourceProblem.Help.Challenge ->
            ErrorState(problem.title, problem.message, modifier, "Open browser check") { challenge.launch(help) }
        is SourceProblem.Help.Wait -> {
            val until = failedAt + help.millis
            var over by remember(until) { mutableStateOf(System.currentTimeMillis() >= until) }
            LaunchedEffect(until) {
                delay(until - System.currentTimeMillis())
                over = true
            }
            if (over) {
                ErrorState(problem.title, "You can try again now.", modifier, onAction = onRetry)
            } else {
                ErrorState(problem.title, problem.message, modifier)
            }
        }
    }
}

/** Opens the browser check of :android:sourceapi; true when the site let the user through. */
private class ChallengeContract : ActivityResultContract<SourceProblem.Help.Challenge, Boolean>() {
    override fun createIntent(context: Context, input: SourceProblem.Help.Challenge): Intent =
        Intent().setClassName(context, "shiori.sourceapi.ChallengeActivity")
            .putExtra("url", input.url)
            .putExtra("userAgent", input.userAgent)

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean = resultCode == Activity.RESULT_OK
}
