package shiori.android.sources

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.interceptor.CloudflareChallengeException
import shiori.engine.EngineError
import shiori.engine.EngineException
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.net.SocketException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLException

/** Turns whatever an extension threw into the typed error the UI shows. */
internal object ErrorMapping {
    private val HTTP_429 = Regex("""\b(?:HTTP(?: error)?|code|status)\D{0,3}429\b""", RegexOption.IGNORE_CASE)

    fun map(error: Throwable, now: Instant = Instant.now()): EngineException {
        val chain = generateSequence(error) { it.cause }.take(20).toList()
        chain.firstNotNullOfOrNull { it as? EngineException }?.let { return it }
        chain.firstNotNullOfOrNull { it as? CloudflareChallengeException }
            ?.let { return EngineException(EngineError.CloudflareChallenge(it.url, it.userAgent), error) }
        chain.firstNotNullOfOrNull { it as? HttpException }?.let { http ->
            val retryAfter = retryAfter(http.retryAfter, now)
            if (http.code == 429 || (http.code == 503 && retryAfter != null)) {
                return EngineException(EngineError.RateLimited, error, retryAfter)
            }
            return failed("The site answered with HTTP error ${http.code}.", error)
        }
        if (chain.any { HTTP_429.containsMatchIn(it.message.orEmpty()) }) {
            return EngineException(EngineError.RateLimited, error)
        }
        if (chain.any(::isNetworkFailure)) return EngineException(EngineError.NetworkUnavailable, error)
        if (chain.any { it is LinkageError || it is ClassNotFoundException }) {
            return failed("The extension needs something this app does not provide.", error)
        }
        // The deepest cause says what went wrong; wrapped messages repeat it.
        val root = chain.last()
        val words = root.message?.trim().orEmpty().ifEmpty { return failed("The extension stopped with ${root.javaClass.simpleName}.", error) }
        // Marked as the extension's: it may ask for things, such as installing an app, that Shiori would not.
        return failed("The extension says: “${words.take(400)}”", error)
    }

    private fun failed(message: String, cause: Throwable) =
        EngineException(EngineError.ExtensionFailed(message.take(500)), cause)

    private fun isNetworkFailure(error: Throwable) = error is UnknownHostException ||
        error is SocketException ||
        error is InterruptedIOException || // includes SocketTimeoutException
        error is SSLException ||
        error is ProtocolException ||
        error is EOFException ||
        error is TimeoutException ||
        // Internal to OkHttp, matched by name so that this file does not depend on its internals.
        (error is IOException && error.javaClass.simpleName in setOf("StreamResetException", "ConnectionShutdownException"))

    /** `Retry-After` is either seconds or an HTTP date. */
    fun retryAfter(header: String?, now: Instant): Duration? {
        val value = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        value.toLongOrNull()?.let { return if (it >= 0) Duration.ofSeconds(it.coerceAtMost(86_400)) else null }
        return runCatching {
            val at = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()
            Duration.between(now, at).coerceIn(Duration.ZERO, Duration.ofDays(1))
        }.getOrNull()
    }
}
