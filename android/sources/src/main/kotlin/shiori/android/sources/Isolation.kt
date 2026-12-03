package shiori.android.sources

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import shiori.engine.EngineError
import shiori.engine.EngineException
import kotlin.time.Duration

/**
 * Runs extension code on its own threads, in the scope of its extension (which must be a supervisor). The caller gets an
 * answer, a typed error, a timeout or its own cancellation at once, even when the extension ignores being cancelled.
 */
internal object Isolation {
    suspend fun <T> call(extension: CoroutineScope, timeout: Duration, block: suspend () -> T): T {
        // Not the work itself: that is only over once its code returns, while this ends as soon as the extension is stopped.
        val answer = CompletableDeferred<T>(extension.coroutineContext.job)
        val work = extension.launch {
            try {
                answer.complete(block())
            } catch (e: Throwable) {
                answer.completeExceptionally(e)
            }
        }
        try {
            return withTimeout(timeout) { answer.await() }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive() // The caller was cancelled: let that through.
            if (e is TimeoutCancellationException) throw EngineException(EngineError.NetworkUnavailable, e)
            val words = if (extension.isActive) "The extension stopped working on this." else "The extension was stopped."
            throw EngineException(EngineError.ExtensionFailed(words), e)
        } catch (e: Throwable) {
            throw ErrorMapping.map(e)
        } finally {
            work.cancel()
            answer.cancel()
        }
    }
}
