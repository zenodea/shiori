package shiori.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisibleMetadataLoaderTest {
    @Test
    fun `bounds requests caches results and cancels offscreen work`() = runBlocking {
        val started = Channel<String>(Channel.UNLIMITED)
        val results = Channel<Pair<String, Result<Int>>>(Channel.UNLIMITED)
        val gates = (1..4).associate { "$it" to CompletableDeferred<Int>() }
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val loader = VisibleMetadataLoader(
            scope = this,
            fetch = { id ->
                val running = active.incrementAndGet()
                peak.updateAndGet { maxOf(it, running) }
                try {
                    started.send(id)
                    gates.getValue(id).await()
                } finally { active.decrementAndGet() }
            },
            onResult = { id, result -> results.trySend(id to result) },
            settleMillis = 0,
        )
        try {
            loader.retain("1")
            loader.retain("2")
            loader.retain("3")
            loader.retain("4")
            withTimeout(2000) { repeat(2) { started.receive() } }
            assertFalse(started.tryReceive().isSuccess)
            loader.release("4") // Queued offscreen work must never start.
            gates.getValue("1").complete(12)
            assertEquals("1" to 12, withTimeout(2000) { results.receive().let { it.first to it.second.getOrThrow() } })
            assertEquals("3", withTimeout(2000) { started.receive() })
            loader.release("1")
            loader.retain("1")
            assertEquals(12, withTimeout(2000) { results.receive().second.getOrThrow() })
            assertFalse(started.tryReceive().isSuccess, "Cache should avoid another source request")
            loader.release("2")
            loader.release("3")
            assertTrue(peak.get() <= 2)
        } finally { loader.close() }
    }

    @Test
    fun `shared consumers do not cancel each other and errors are retryable`() = runBlocking {
        val started = Channel<Unit>(Channel.UNLIMITED)
        val results = Channel<Result<String>>(Channel.UNLIMITED)
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val loader = VisibleMetadataLoader(
            scope = this,
            fetch = { _: String ->
                calls++
                started.send(Unit)
                gate.await()
                if (calls == 1) error("source offline") else "Author Name"
            },
            onResult = { _, result -> results.trySend(result) },
            settleMillis = 0,
        )
        try {
            loader.retain("manga")
            loader.retain("manga")
            withTimeout(2000) { started.receive() }
            loader.release("manga")
            gate.complete(Unit)
            assertTrue(withTimeout(2000) { results.receive() }.isFailure)
            loader.release("manga")
            loader.retain("manga")
            assertEquals("Author Name", withTimeout(2000) { results.receive().getOrThrow() })
            assertEquals(2, calls)
        } finally { loader.close() }
    }

    @Test
    fun `cache is bounded and metadata arriving after release is not published`() = runBlocking {
        val results = Channel<Result<Int>>(Channel.UNLIMITED)
        var calls = 0
        val loader = VisibleMetadataLoader(
            scope = this,
            fetch = { id: String -> calls++; id.toInt() },
            onResult = { _, result -> results.trySend(result) },
            cacheLimit = 1,
            settleMillis = 0,
        )
        try {
            for (id in listOf("1", "2", "1")) {
                loader.retain(id)
                assertEquals(id.toInt(), withTimeout(2000) { results.receive().getOrThrow() })
                loader.release(id)
            }
            assertEquals(3, calls)
            loader.retain("3")
            loader.release("3")
            kotlinx.coroutines.yield()
            assertFalse(results.tryReceive().isSuccess)
        } finally { loader.close() }
    }
}
