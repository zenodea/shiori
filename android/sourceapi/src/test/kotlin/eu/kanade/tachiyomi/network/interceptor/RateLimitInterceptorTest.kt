package eu.kanade.tachiyomi.network.interceptor

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

class RateLimitInterceptorTest {
    private fun client(build: OkHttpClient.Builder.() -> Unit) = OkHttpClient.Builder().apply(build).addInterceptor { chain ->
        val answer = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
        // A network response, so the limiter does not take it for a cached one.
        answer.networkResponse(answer.build()).body("".toResponseBody()).build()
    }.build()

    private fun OkHttpClient.get(url: String) = newCall(Request.Builder().url(url).build()).execute().close()

    @Test
    fun `requests over the limit wait for the period to pass`() {
        val client = client { rateLimit(2, 300.milliseconds) }
        val firstTwo = measureTime { repeat(2) { client.get("https://a.example/") } }
        val third = measureTime { client.get("https://a.example/") }
        assertTrue("first two took $firstTwo", firstTwo < 250.milliseconds)
        assertTrue("third took $third", third > 100.milliseconds)
    }

    @Test
    fun `a host limit leaves other hosts alone`() {
        val client = client { rateLimitHost("https://a.example", 1, 5_000.milliseconds) }
        client.get("https://a.example/")
        val other = measureTime { repeat(5) { client.get("https://b.example/") } }
        assertTrue("other host took $other", other < 2_000.milliseconds)
    }
}
