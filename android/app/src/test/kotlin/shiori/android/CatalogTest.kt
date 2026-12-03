package shiori.android

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Test
import shiori.android.catalog.MangaRef
import shiori.android.catalog.forUser
import shiori.android.catalog.numberText
import shiori.android.catalog.toRef
import shiori.android.downloads.toItem
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.fake.FakeDownloads
import shiori.android.fake.FakeSources
import shiori.android.reader.ChapterState
import shiori.android.readerhost.chapterState
import shiori.app.library.DownloadJob
import shiori.app.library.DownloadStatus
import shiori.core.Chapter
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.ExtensionSigner
import shiori.engine.TrustCheck
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CatalogTest {
    private fun chapter(number: Double) = Chapter("c", "m", number, "Name")

    @Test fun `chapter numbers`() {
        assertEquals(listOf("007", "010.5", "1200", ""), listOf(7.0, 10.5, 1200.0, -1.0).map { chapter(it).numberText() })
    }

    @Test fun `a manga route survives saving`() {
        val ref = Demo.harbor.toRef()
        assertEquals(ref, Json.decodeFromString<MangaRef>(Json.encodeToString(ref)))
        assertEquals(Demo.harbor.copy(description = null), ref.toManga())
    }

    @Test fun `offline, saved chapters stand in for the source`() = runTest {
        val sources = FakeSources()
        val catalog = FakeContainer(sources = sources).catalog
        assertEquals(42, catalog.chapters(Demo.harbor).size)
        sources.failure = EngineException(EngineError.NetworkUnavailable)
        val offline = catalog.chapters(Demo.harbor)
        assertEquals(listOf(30.0, 1.0), listOf(offline.first().number, offline.last().number))
        val error = assertFailsWith<EngineException> { catalog.chapters(Demo.engine) }
        assertEquals("Check your connection and try again.", error.forUser())
    }

    @Test fun `every failure has a sentence`() {
        val signer = ExtensionSigner("p", "Reef", "https://r", "Repo", "5f".repeat(32))
        val errors = listOf(
            EngineError.NetworkUnavailable, EngineError.RateLimited, EngineError.ServerNotReady, EngineError.ExtensionFailed(""),
            EngineError.CloudflareChallenge("https://x", "ua"), EngineError.IncompatibleExtension("1.7"), EngineError.Other(""),
        )
        val checks = listOf(
            TrustCheck.Trusted(signer), TrustCheck.NeedsConfirmation(signer), TrustCheck.Rejected(""), TrustCheck.SignatureChanged("a1".repeat(32), signer),
        )
        val all = errors.map { EngineException(it) } + checks.map(::ExtensionNotTrustedException) + FileNotFoundException("/secret") + IllegalStateException("secret")
        all.forEach { assertTrue(it.forUser().isNotBlank() && "secret" !in it.forUser(), "$it") }
        assertTrue("Stop trusting" in ExtensionNotTrustedException(checks.last()).forUser())
        // Wrapped on the way: still the same sentence.
        assertEquals("The source wants a break. Try again in a moment.", IOException(EngineException(EngineError.RateLimited)).forUser())
    }

    @Test fun `what a chapter row shows`() {
        val downloads = FakeDownloads.demo()
        fun state(number: Int): ChapterState {
            val chapter = Demo.chapters(Demo.letters).first { it.number == number.toDouble() }
            return chapterState(Demo.letters, chapter, downloads.library.value, downloads.items.value)
        }
        assertEquals(listOf(ChapterState.Saved, ChapterState.Downloading(40), ChapterState.Queued, ChapterState.Missing), listOf(22, 23, 24, 34).map(::state))
    }

    @Test fun `progress counts the pages of the current chapter`() {
        val job = DownloadJob("j", Demo.harbor, DownloadStatus.RUNNING, chapterTotal = 4, chaptersDone = 1, currentPage = 5, currentPageCount = 10)
        assertEquals(0.375f, job.toItem().progress)
        assertEquals(50, job.toItem().currentChapterPercent)
        assertEquals(1f, job.copy(status = DownloadStatus.COMPLETE, chaptersDone = 4).toItem().progress)
    }
}
