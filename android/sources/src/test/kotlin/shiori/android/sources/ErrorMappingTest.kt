package shiori.android.sources

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.network.interceptor.CloudflareChallengeException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import shiori.engine.EngineError
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import javax.net.ssl.SSLHandshakeException

class ErrorMappingTest {
    private val now = Instant.parse("2026-12-03T10:00:00Z")

    private fun client(code: Int, vararg headers: Pair<String, String>) = OkHttpClient.Builder().addInterceptor { chain ->
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
            .apply { headers.forEach { header(it.first, it.second) } }.body("".toResponseBody()).build()
    }.build()

    private fun failure(client: OkHttpClient): Throwable = runBlocking {
        runCatching { client.newCall(Request.Builder().url("https://a.example/").build()).awaitSuccess() }
    }.exceptionOrNull()!!

    @Test
    fun `429 keeps how long to wait`() {
        val mapped = ErrorMapping.map(failure(client(429, "Retry-After" to "37")), now)
        assertEquals(EngineError.RateLimited, mapped.error)
        assertEquals(Duration.ofSeconds(37), mapped.retryAfter)
    }

    @Test
    fun `429 without a wait, or in an extension's own words, is still a rate limit`() {
        val plain = ErrorMapping.map(failure(client(429)), now)
        assertEquals(EngineError.RateLimited, plain.error)
        assertNull(plain.retryAfter)
        assertEquals(EngineError.RateLimited, ErrorMapping.map(IOException("HTTP error 429")).error)
        assertTrue(ErrorMapping.map(Exception("Chapter 429 is locked")).error is EngineError.ExtensionFailed)
    }

    @Test
    fun `503 is a rate limit only when it says when to come back`() {
        assertEquals(EngineError.RateLimited, ErrorMapping.map(failure(client(503, "Retry-After" to "5")), now).error)
        assertTrue(ErrorMapping.map(failure(client(503)), now).error is EngineError.ExtensionFailed)
    }

    @Test
    fun `retry-after dates and nonsense`() {
        assertEquals(Duration.ofSeconds(90), ErrorMapping.retryAfter("Thu, 03 Dec 2026 10:01:30 GMT", now))
        assertEquals(Duration.ZERO, ErrorMapping.retryAfter("Thu, 03 Dec 2026 09:00:00 GMT", now))
        assertEquals(Duration.ofDays(1), ErrorMapping.retryAfter("999999999", now))
        assertNull(ErrorMapping.retryAfter("soon", now))
        assertNull(ErrorMapping.retryAfter("-5", now))
        assertNull(ErrorMapping.retryAfter(null, now))
    }

    @Test
    fun `cloudflare keeps what the challenge screen needs through wrapping`() {
        val wrapped = IOException(RuntimeException(CloudflareChallengeException("https://a.example/x", "agent")))
        assertEquals(EngineError.CloudflareChallenge("https://a.example/x", "agent"), ErrorMapping.map(wrapped).error)
    }

    @Test
    fun `network failures`() {
        listOf(UnknownHostException("a"), SocketTimeoutException(), SSLHandshakeException("x")).forEach {
            assertEquals(EngineError.NetworkUnavailable, ErrorMapping.map(IOException(it.message, it)).error)
        }
        val offline = OkHttpClient.Builder().addInterceptor { throw UnknownHostException("a.example") }.build()
        val error = runBlocking {
            runCatching { offline.newCall(Request.Builder().url("https://a.example/").build()).await() }
        }.exceptionOrNull()!!
        assertEquals(EngineError.NetworkUnavailable, ErrorMapping.map(error).error)
    }

    @Test
    fun `extension failures`() {
        assertEquals(
            EngineError.ExtensionFailed("The site answered with HTTP error 404."),
            ErrorMapping.map(HttpException(404)).error,
        )
        assertEquals(EngineError.ExtensionFailed("The extension says: “Log in first”"), ErrorMapping.map(IOException("Log in first")).error)
        assertEquals(EngineError.ExtensionFailed("The extension stopped with NullPointerException."), ErrorMapping.map(NullPointerException()).error)
        assertEquals(
            EngineError.ExtensionFailed("The extension needs something this app does not provide."),
            ErrorMapping.map(NoSuchMethodError("foo")).error,
        )
        assertTrue(ErrorMapping.map(StackOverflowError()).error is EngineError.ExtensionFailed)
    }

    @Test
    fun `a cause that points to itself ends`() {
        val a = Exception("a")
        val b = Exception("b", a)
        a.initCause(b)
        assertTrue(ErrorMapping.map(a).error is EngineError.ExtensionFailed)
    }

    @Test
    fun `an extension's own words reach the user`() {
        // What extensions that need the Keiyoushi Runtime throw.
        class RuntimeUnavailableException(message: String) : IOException(message)
        val message = "Keiyoushi Runtime isn't installed or didn't load."
        val mapped = ErrorMapping.map(RuntimeUnavailableException(message))
        assertEquals(EngineError.ExtensionFailed("The extension says: “$message”"), mapped.error)
    }
}
