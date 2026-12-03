package shiori.android.sources

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import shiori.engine.EngineError
import shiori.engine.EngineException
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.seconds

class RunningExtensionsTest {
    private val running = RunningExtensions()

    private fun stopped(block: suspend () -> Unit) = runBlocking(Dispatchers.Default) {
        val started = CompletableDeferred<Unit>()
        val call = async {
            runCatching { Isolation.call(running.start("a.one", "k1"), 60.seconds) { started.complete(Unit); block() } }.exceptionOrNull()
        }
        val other = async { Isolation.call(running.start("a.two", "k2"), 60.seconds) { delay(300); "goes on" } }
        started.await()
        running.stop { it.fingerprint == "k1" }
        val error = withTimeout(2.seconds) { call.await() } as EngineException
        assertEquals(EngineError.ExtensionFailed("The extension was stopped."), error.error)
        assertEquals("goes on", other.await())
    }

    @Test
    fun `stopping ends running requests at once, and only those`() = runBlocking {
        val cancelled = CompletableDeferred<Unit>()
        stopped { try { awaitCancellation() } finally { cancelled.complete(Unit) } }
        withTimeout(2.seconds) { cancelled.await() }
    }

    @Test
    fun `callers do not wait for code that ignores being stopped`() {
        val never = CountDownLatch(1)
        stopped { never.await() }
        never.countDown()
    }

    @Test
    fun `nothing runs in a stopped scope, and trusting again starts a new one`() = runBlocking {
        val old = running.start("a.one", "k1")
        assertEquals(old, running.start("a.one", "k1")) // An update can be stopped together with what it replaced.
        running.stop { it.packageName == "a.one" }
        var ran = false
        assertTrue(runCatching { Isolation.call(old, 2.seconds) { ran = true } }.exceptionOrNull() is EngineException)
        assertFalse(ran)
        assertEquals(1, Isolation.call(running.start("a.one", "k1"), 2.seconds) { 1 })
    }

    @Test
    fun `a restart is needed only for code that started, and until the process ends`() {
        running.forget { it.packageName == "a.one" }
        assertFalse(running.restartNeeded.value)
        running.start("a.one", "k1")
        running.stop { it.packageName == "a.one" }
        assertFalse("not saved yet", running.restartNeeded.value)
        running.forget { it.packageName == "a.two" }
        assertFalse(running.restartNeeded.value)
        running.forget { it.packageName == "a.one" }
        assertTrue(running.restartNeeded.value)
        running.start("a.one", "k1")
        assertTrue(running.restartNeeded.value)
    }
}
