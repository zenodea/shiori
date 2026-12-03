package shiori.android.sources

import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import shiori.engine.EngineError
import shiori.engine.EngineException
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Downloads repository files: HTTPS only, redirects included, with a size limit and without any cookies. */
internal class HttpsFetcher(client: OkHttpClient = OkHttpClient()) {
    private val client = client.newBuilder()
        .followSslRedirects(false)
        .connectTimeout(30.seconds)
        .readTimeout(30.seconds)
        .callTimeout(3.minutes)
        .build()

    suspend fun bytes(url: String, limit: Long): ByteArray {
        val out = Buffer()
        read(url, limit) { buffer, count -> out.write(buffer, count) }
        return out.readByteArray()
    }

    suspend fun file(url: String, target: File, limit: Long) {
        target.outputStream().use { out ->
            read(url, limit) { buffer, count -> buffer.writeTo(out, count) }
        }
    }

    /** Only reading counts as a network failure: a full disk in [write] is the caller's to report. */
    private suspend fun read(url: String, limit: Long, write: (Buffer, Long) -> Unit) = withContext(Dispatchers.IO) {
        val call = client.newCall(Request.Builder().url(httpsUrl(url)).build())
        network { call.await() }.use { response ->
            check(response)
            val source = response.body.source()
            val buffer = Buffer()
            var total = 0L
            while (true) {
                ensureActive()
                val count = network { source.read(buffer, 64 * 1024) }
                if (count < 0) break
                total += count
                if (total > limit) fail(EngineError.Other("The file is larger than allowed."))
                write(buffer, count)
            }
        }
    }

    private inline fun <T> network(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        fail(EngineError.NetworkUnavailable, e)
    }

    private fun check(response: Response) {
        if (!response.request.url.isHttps || response.isRedirect) {
            fail(EngineError.Other("The address does not stay on HTTPS."))
        }
        if (response.code == 429) {
            val retryAfter = ErrorMapping.retryAfter(response.header("Retry-After"), Instant.now())
            throw EngineException(EngineError.RateLimited, retryAfter = retryAfter)
        }
        if (!response.isSuccessful) fail(EngineError.Other("The repository answered with HTTP error ${response.code}."))
    }

    companion object {
        const val MAX_URL = 2_000

        fun httpsUrl(text: String): HttpUrl {
            val url = text.trim().takeIf { it.length <= MAX_URL }?.toHttpUrlOrNull()
            if (url == null || !url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) {
                fail(EngineError.Other("Only HTTPS addresses are allowed."))
            }
            return url
        }
    }
}
