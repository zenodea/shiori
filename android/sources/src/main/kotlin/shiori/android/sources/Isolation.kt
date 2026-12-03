package shiori.android.sources

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import shiori.engine.EngineError
import shiori.engine.EngineException
import kotlin.time.Duration

/**
 * Runs extension code on its own threads, in a scope of its own ([scope] must be a supervisor). The caller gets an
 * answer, a typed error, a timeout or its own cancellation at once, even when the extension ignores being cancelled.
 */
internal class Isolation(private val scope: CoroutineScope) {
    suspend fun <T> call(dispatcher: CoroutineDispatcher, timeout: Duration, block: suspend () -> T): T {
        val work = scope.async(dispatcher) { block() }
        try {
            return withTimeout(timeout) { work.await() }
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive() // The caller was cancelled: let that through.
            if (e is TimeoutCancellationException) throw EngineException(EngineError.NetworkUnavailable, e)
            throw EngineException(EngineError.ExtensionFailed("The extension stopped working on this."), e)
        } catch (e: Throwable) {
            throw ErrorMapping.map(e)
        } finally {
            work.cancel()
        }
    }
}
