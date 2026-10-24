package shiori.app

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import shiori.core.Page
import shiori.engine.SuwayomiEngine
import shiori.engine.SuwayomiEngineConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong

/** Optional live measurement; run with SHIORI_COVER_BENCHMARK=1 and an isolated data directory. */
@EnabledIfEnvironmentVariable(named = "SHIORI_COVER_BENCHMARK", matches = "1")
class CoverImageLoaderBenchmarkTest {
    @Test
    fun firstMangaDexPopularPageLoadsAllDownsampledCovers() = runBlocking {
        val appDataDirectory = Path.of(requireNotNull(System.getenv("SHIORI_DATA_DIR")))
        val jarPath = Path.of(requireNotNull(System.getenv("SHIORI_SUWAYOMI_JAR")))
        val engine = SuwayomiEngine(SuwayomiEngineConfig(appDataDirectory = appDataDirectory, jarOverride = jarPath))
        try {
            engine.start()
            if (engine.listRepositories().none { it.name.equals("Keiyoushi", ignoreCase = true) }) {
                engine.addRepository("https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json")
            }
            val mangaDexExtension = engine.listExtensions("en").first { it.name.equals("MangaDex", ignoreCase = true) }
            if (!mangaDexExtension.isInstalled) engine.installExtension(mangaDexExtension.packageName)
            val source = engine.listSources().first { it.name.equals("MangaDex", ignoreCase = true) && it.lang == "en" }
            val fetchedBytes = AtomicLong()
            val loader = CoverImageLoader(
                cacheDirectory = appDataDirectory.resolve("cache").resolve("covers"),
                fetchImage = { url ->
                    engine.fetchPageImage(Page(index = -1, imageUrl = url)).also { fetchedBytes.addAndGet(it.size.toLong()) }
                },
            )

            val started = System.nanoTime()
            engine.initializeLowQualityCoverPreference(source.id)
            val preferenceFinished = System.nanoTime()
            val page = engine.popularPage(source.id, 1)
            val pageFinished = System.nanoTime()
            val covers = page.results.mapNotNull { it.coverUrl }
            val images = coroutineScope {
                covers.map { url -> async { loader.load(url, maxWidthPx = 116, maxHeightPx = 160) } }.awaitAll()
            }
            val finished = System.nanoTime()
            val diskBytes = Files.list(appDataDirectory.resolve("cache").resolve("covers")).use { paths ->
                paths.mapToLong { Files.size(it) }.sum()
            }

            assertEquals(page.results.size, images.size)
            assertTrue(images.all { it.width <= 116 && it.height <= 160 })
            println(
                "COVER_BENCHMARK first-load: covers=${images.size}, fetchedBytes=${fetchedBytes.get()}, cachedJpegBytes=$diskBytes, " +
                    "preferenceMs=${elapsedMillis(started, preferenceFinished)}, popularMs=${elapsedMillis(preferenceFinished, pageFinished)}, " +
                    "coversMs=${elapsedMillis(pageFinished, finished)}, timeToAllCoversMs=${elapsedMillis(started, finished)}",
            )

            val fetchedBeforeScrollBack = fetchedBytes.get()
            val scrollBackStarted = System.nanoTime()
            covers.take(8).map { url -> loader.load(url, maxWidthPx = 116, maxHeightPx = 160) }
            val scrollBackFinished = System.nanoTime()
            assertEquals(fetchedBeforeScrollBack, fetchedBytes.get(), "Scrolling back to loaded cards should hit the memory cache")
            println("COVER_BENCHMARK scroll-back: covers=8, elapsedMs=${elapsedMillis(scrollBackStarted, scrollBackFinished)}")

            engine.close()
            val freshStart = System.nanoTime()
            val restartedEngine = SuwayomiEngine(SuwayomiEngineConfig(appDataDirectory = appDataDirectory, jarOverride = jarPath))
            try {
                restartedEngine.start()
                val freshStarted = System.nanoTime()
                val restartedSource = restartedEngine.listSources().first { it.id == source.id }
                val restartedFetchedBytes = AtomicLong()
                val restartedLoader = CoverImageLoader(
                    cacheDirectory = appDataDirectory.resolve("cache").resolve("covers"),
                    fetchImage = { url ->
                        restartedEngine.fetchPageImage(Page(index = -1, imageUrl = url)).also { restartedFetchedBytes.addAndGet(it.size.toLong()) }
                    },
                )
                restartedEngine.initializeLowQualityCoverPreference(restartedSource.id)
                val restartedPage = restartedEngine.popularPage(restartedSource.id, 1)
                val restartedPageFinished = System.nanoTime()
                val restartedImages = coroutineScope {
                    restartedPage.results.mapNotNull { it.coverUrl }
                        .map { url -> async { restartedLoader.load(url, maxWidthPx = 116, maxHeightPx = 160) } }
                        .awaitAll()
                }
                val freshFinished = System.nanoTime()
                assertEquals(page.results.map { it.id }, restartedPage.results.map { it.id })
                assertEquals(page.results.size, restartedImages.size)
                assertEquals(0L, restartedFetchedBytes.get(), "A fresh loader should read the warmed disk cache without refetching covers")
                println(
                    "COVER_BENCHMARK fresh-start-disk-warm: covers=${restartedImages.size}, fetchedBytes=${restartedFetchedBytes.get()}, " +
                        "startupMs=${elapsedMillis(freshStart, freshStarted)}, popularMs=${elapsedMillis(freshStarted, restartedPageFinished)}, " +
                        "coversMs=${elapsedMillis(restartedPageFinished, freshFinished)}, timeToAllCoversMs=${elapsedMillis(freshStart, freshFinished)}",
                )
            } finally {
                restartedEngine.close()
            }
        } finally {
            engine.close()
        }
    }

    private fun elapsedMillis(start: Long, end: Long): Long = (end - start) / 1_000_000
}
