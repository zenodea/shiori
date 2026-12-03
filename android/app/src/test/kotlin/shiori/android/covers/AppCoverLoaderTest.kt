package shiori.android.covers

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import shiori.android.design.parts.CoverSource
import shiori.android.testing.png
import shiori.core.Manga
import shiori.engine.EngineError
import shiori.engine.EngineException
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class AppCoverLoaderTest {
    private val source = CoverSource("T", remote = Manga(id = "m", sourceId = "1", title = "T", coverUrl = "https://a.example/c", url = "u"))
    private val fetches = AtomicInteger()

    private fun loader(answer: (attempt: Int) -> ByteArray) = AppCoverLoader { answer(fetches.incrementAndGet()) }

    @Test fun `a cover comes back after a short outage`() = runTest {
        val covers = loader { if (it < 4) throw EngineException(EngineError.NetworkUnavailable) else png(400, 560) }
        assertNotNull(covers.load(source, 200))
        assertEquals(4, fetches.get())
    }

    @Test fun `an outage that lasts is not asked about for ever`() = runTest {
        assertNull(loader { throw EngineException(EngineError.NetworkUnavailable) }.load(source, 200))
        assertTrue("${fetches.get()}", fetches.get() in 2..8)
    }

    @Test fun `a cover that is missing is asked for once`() = runTest {
        assertNull(loader { throw EngineException(EngineError.ExtensionFailed("The site answered with HTTP error 404.")) }.load(source, 200))
        assertEquals(1, fetches.get())
    }

    @Test fun `a small copy from a list is replaced where more is shown`() = runTest {
        val covers = loader { png(1_000, 1_400) }
        val small = covers.load(source, 200)!!.width
        assertTrue("$small", small < 700)
        assertEquals(1_000, covers.load(source, 700)!!.width)
        assertEquals(1_000, covers.cached(source)!!.width)
        assertEquals(1_000, covers.load(source, 200)!!.width)
        assertEquals(2, fetches.get())
    }

    @Test fun `a picture that has no more to give is fetched once`() = runTest {
        val covers = loader { png(256, 360) }
        assertEquals(256, covers.load(source, 200)!!.width)
        assertEquals(256, covers.load(source, 700)!!.width)
        assertEquals(1, fetches.get())
    }
}
