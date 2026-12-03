package shiori.android.sources

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.time.Duration
import kotlin.concurrent.thread
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import shiori.engine.EngineError
import shiori.engine.EngineException

class ImageSizeTest {
    /** An endless image of which [limit] bytes at most may be read. */
    private class Endless(private val limit: Long) : Source {
        var given = 0L
        override fun read(sink: Buffer, byteCount: Long): Long {
            given += byteCount
            if (given > limit) throw OutOfMemoryError("pretend")
            sink.write(ByteArray(byteCount.toInt()))
            return byteCount
        }
        override fun timeout() = Timeout.NONE
        override fun close() = Unit
    }

    private fun failure(source: Source, length: Long, limit: Long) =
        assertThrows(EngineException::class.java) { source.buffer().asResponseBody(null, length).limitedBytes(limit) }.error

    private val tooLarge = EngineError.ExtensionFailed("The image is too large.")

    @Test
    fun `an endless body is cut off at the limit`() {
        val body = Endless(Long.MAX_VALUE)
        assertEquals(tooLarge, failure(body, -1, MAX_COVER_BYTES))
        assertEquals(MAX_COVER_BYTES, body.given / MAX_COVER_BYTES * MAX_COVER_BYTES)
    }

    @Test
    fun `cancelling ends a cover whose body stalls`() = runBlocking {
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val answered = CompletableDeferred<Socket>()
            thread(isDaemon = true) {
                val socket = server.accept()
                socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\nsome".toByteArray())
                answered.complete(socket)
            }
            val client = OkHttpClient.Builder().readTimeout(Duration.ofSeconds(30)).build()
            val call = client.newCall(Request.Builder().url("http://127.0.0.1:${server.localPort}/").build())
            val job = launch(Dispatchers.IO) { runCatching { call.limitedBytes(MAX_COVER_BYTES) } }
            // Held to the end: a garbage-collected socket is closed.
            answered.await().use {
                delay(300) // Into the body.
                assertTrue(measureTime { job.cancelAndJoin() } < 5.seconds)
                assertTrue(call.isCanceled())
            }
        }
    }

    @Test
    fun `an announced size is refused before anything is read`() {
        val body = Endless(Long.MAX_VALUE)
        assertEquals(tooLarge, failure(body, 1L shl 40, MAX_PAGE_BYTES))
        assertEquals(0, body.given)
    }

    @Test
    fun `no memory left is the same typed error`() = assertEquals(tooLarge, failure(Endless(100_000), -1, MAX_PAGE_BYTES))

    @Test
    fun `the limits leave room on a small heap, and for the largest pages sites use`() {
        assertEquals(24, MAX_PAGE_BYTES shr 20)
        val body = ByteArray(MAX_PAGE_BYTES.toInt()).apply { this[size - 1] = 7 }
        assertEquals(7, Buffer().write(body).asResponseBody(null, body.size.toLong()).limitedBytes(MAX_PAGE_BYTES).last().toInt())
    }
}
