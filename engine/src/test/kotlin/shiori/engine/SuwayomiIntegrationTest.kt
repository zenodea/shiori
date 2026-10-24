package shiori.engine

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

/**
 * End-to-end contract test against a real Suwayomi process and MangaDex extension.
 * Run with SHIORI_INTEGRATION=1; set SHIORI_SUWAYOMI_JAR to reuse a local pinned JAR.
 */
@EnabledIfEnvironmentVariable(named = "SHIORI_INTEGRATION", matches = "1")
class SuwayomiIntegrationTest {
    @TempDir
    lateinit var temporaryDirectory: Path

    @Test
    fun searchesMangaDexAndDownloadsAChapterPage() = runBlocking {
        val packageName = "eu.kanade.tachiyomi.extension.all.mangadex"
        val engine = SuwayomiEngine(
            SuwayomiEngineConfig(
                appDataDirectory = temporaryDirectory.resolve("app-data"),
                jarOverride = System.getenv("SHIORI_SUWAYOMI_JAR")
                    ?.takeIf(String::isNotBlank)
                    ?.let(Path::of),
            ),
        )
        var repositoryUrl: String? = null
        var extensionInstalled = false
        try {
            engine.start()
            repositoryUrl = engine.addRepository(
                "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json",
            ).indexUrl
            val extension = engine.listExtensions(language = "en")
                .firstOrNull { it.packageName == packageName }
            assertTrue(extension != null, "Keiyoushi catalog must include the MangaDex extension")
            engine.installExtension(packageName)
            extensionInstalled = true

            val source = engine.listSources().firstOrNull { it.name == "MangaDex" && it.lang == "en" }
            assertTrue(source != null, "Installed MangaDex extension must expose an English source")
            val search = engine.searchPage(source!!.id, "Bleach", 1)
            assertTrue(search.results.isNotEmpty(), "MangaDex search should return manga titles")
            val manga = search.results.firstOrNull { it.title == "Bleach" } ?: search.results.first()
            val details = engine.details(manga.id)
            assertTrue(details.title.isNotBlank(), "Manga details should include a title")
            val chapter = engine.chapters(manga.id).firstOrNull()
            assertTrue(chapter != null, "Bleach should expose at least one chapter")
            val page = engine.pages(chapter!!.id).firstOrNull()
            assertTrue(page != null, "The selected chapter should expose at least one page")
            val imageBytes = engine.fetchPageImage(page!!)
            assertTrue(imageBytes.isNotEmpty(), "The local Suwayomi image route should return bytes")

            println("MangaDex search titles: ${search.results.joinToString { it.title }}")
            println("Downloaded first page bytes: ${imageBytes.size}")
        } finally {
            if (extensionInstalled) runCatching { engine.uninstallExtension(packageName) }
            repositoryUrl?.let { url -> runCatching { engine.removeRepository(url) } }
            engine.stop()
        }
    }
}
