package shiori.android.covers

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import shiori.android.design.parts.CoverSource
import shiori.android.testing.png
import shiori.android.ui.repositories.IconLoader
import shiori.core.Manga
import java.io.File

/** A few kilobytes of picture can ask for hundreds of megabytes; Android closes an app that draws one. */
@RunWith(RobolectricTestRunner::class)
class HostileImageTest {
    @get:Rule val folder = TemporaryFolder()

    private val manga = Manga(id = "m", sourceId = "1", title = "T", author = null, coverUrl = "https://a.example/c", url = "u")
    private val bombs = listOf(400 to 150_000, 150_000 to 400, 1 to 200_000, 9_900 to 9_900)

    private suspend fun remote(bytes: () -> ByteArray) = AppCoverLoader { bytes() }.load(CoverSource("T", remote = manga), 360)

    @Test fun `an absurd cover is no cover`() = runTest {
        bombs.forEach { (w, h) -> assertNull("$w x $h", remote { png(w, h) }) }
    }

    @Test fun `an absurd saved cover is no cover`() = runTest {
        val file = File(folder.root, "cover.jpg").apply { writeBytes(png(400, 150_000)) }
        assertNull(AppCoverLoader { error("not asked") }.load(CoverSource("T", file = file.path), 360))
    }

    @Test fun `an absurd icon is no icon and is not kept`() = runTest {
        bombs.forEach { (w, h) ->
            val icons = File(folder.root, "$w")
            assertNull("$w x $h", IconLoader(icons) { png(w, h) }.load("https://a.example/i.png"))
            assertEquals(0, icons.list().orEmpty().size)
        }
    }

    @Test fun `running out of memory is no image`() = runTest {
        assertNull(remote { throw OutOfMemoryError("pretend") })
        assertNull(IconLoader(folder.root) { throw OutOfMemoryError("pretend") }.load("https://a.example/i.png"))
    }

    @Test fun `what is shown is small`() = runTest {
        listOf(400 to 600, 4_000 to 6_000, 320 to 9_000, 9_000 to 320).forEach { (w, h) ->
            val cover = remote { png(w, h) }
            assertNotNull("$w x $h", cover)
            assertTrue("$w x $h is ${cover!!.width} x ${cover.height}", cover.width <= 2_048 && cover.height <= 2_048)
        }
        val icon = IconLoader(folder.root) { png(512, 512) }.load("https://a.example/i.png")!!
        assertEquals(256, icon.width)
    }
}
