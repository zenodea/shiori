package shiori.android.sources

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import shiori.engine.EngineError
import shiori.engine.EngineException
import java.util.concurrent.CountDownLatch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class IsolationTest {
    private val isolation = Isolation(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    private val bad = Dispatchers.IO.limitedParallelism(2)
    private val good = Dispatchers.IO.limitedParallelism(2)

    private fun failure(block: suspend () -> Unit) =
        assertThrows(EngineException::class.java) { runBlocking { isolation.call(bad, 5.seconds, block) } }.error

    @Test
    fun `every kind of failure becomes a typed error and the next call works`() {
        fun overflow(depth: Int): Int = overflow(depth + 1) + 1
        val failures = listOf<suspend () -> Unit>(
            { error("boom") },
            { throw NoClassDefFoundError("x") },
            { overflow(0) },
            { throw OutOfMemoryError("pretend") },
            { throw CancellationException("the extension cancelled itself") },
        )
        failures.forEach { assertTrue(failure(it) is EngineError.ExtensionFailed) }
        assertEquals(1, runBlocking { isolation.call(bad, 5.seconds) { 1 } })
    }

    @Test
    fun `an extension that blocks its threads for good does not hold up the caller or another extension`() {
        val never = CountDownLatch(1)
        val waited = measureTime {
            repeat(4) {
                val error = assertThrows(EngineException::class.java) {
                    runBlocking { isolation.call(bad, 100.milliseconds) { never.await() } }
                }
                assertEquals(EngineError.NetworkUnavailable, error.error)
            }
        }
        assertTrue("waited $waited", waited < 4.seconds)
        assertEquals("ok", runBlocking { isolation.call(good, 2.seconds) { "ok" } })
        never.countDown()
    }

    @Test
    fun `cancelling returns at once even when the extension ignores it`() = runBlocking {
        val never = CountDownLatch(1)
        val job = launch(Dispatchers.Default) { isolation.call(bad, 60.seconds) { never.await() } }
        delay(100.milliseconds)
        val waited = measureTime { job.cancelAndJoin() }
        assertTrue("waited $waited", waited < 2.seconds)
        never.countDown()
    }

    @Test
    fun `the extension's own timeout is a network failure`() {
        val error = failure { kotlinx.coroutines.withTimeout(10.milliseconds) { delay(5.seconds) } }
        assertEquals(EngineError.NetworkUnavailable, error)
    }

    @Test
    fun `only exceptions from an extension's own classes are dropped`() {
        // A class the app does not have: this test's own little class under another name of the same length.
        val real = ProbeInApp::class.java
        val bytes = String(real.getResourceAsStream("ProbeInApp.class")!!.readBytes(), Charsets.ISO_8859_1)
            .replace("ProbeInApp", "ProbeInExt").toByteArray(Charsets.ISO_8859_1)
        val renamed = real.name.replace("ProbeInApp", "ProbeInExt")
        val loader = object : ClassLoader(real.classLoader) {
            override fun findClass(name: String): Class<*> =
                if (name == renamed) defineClass(name, bytes, 0, bytes.size) else throw ClassNotFoundException(name)
        }
        fun at(name: String) = Exception("x").apply { stackTrace = arrayOf(StackTraceElement(name, "m", "f", 1)) }
        assertTrue(CrashGuard.comesFrom(RuntimeException(at(renamed)), listOf(loader)))
        assertTrue(!CrashGuard.comesFrom(at("shiori.android.sources.Isolation"), listOf(loader)))
        assertTrue(!CrashGuard.comesFrom(at("nowhere.AtAll"), listOf(loader)))
        assertTrue(!CrashGuard.comesFrom(at(renamed), emptyList()))
    }
}

internal class ProbeInApp
