package shiori.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import shiori.core.Page
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertFailsWith
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

class SuwayomiGraphQlClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: SuwayomiGraphQlClient

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = SuwayomiGraphQlClient(server.url("/"))
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun repositoryAddRemoveAndListUseCanonicalRecords() = runBlocking {
        enqueue("repository-added.json")
        enqueue("repository-removed.json")
        enqueue("repositories.json")

        val repository = client.addRepository("https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json")
        assertEquals("https://github.com/keiyoushi/extensions/raw/repo/index.pb", repository.indexUrl)
        assertEquals("Keiyoushi", repository.name)
        assertEquals(false, repository.isLegacy)
        client.removeRepository(repository.indexUrl)
        assertEquals(emptyList(), client.listRepositories())

        assertTrue(server.takeRequest().body.readUtf8().contains("AddExtensionRepository"))
        assertTrue(server.takeRequest().body.readUtf8().contains("RemoveExtensionRepository"))
        assertTrue(server.takeRequest().body.readUtf8().contains("ListRepositories"))
    }

    @Test
    fun extensionCatalogFilterAndInstallUpdateUninstallAreTyped() = runBlocking {
        enqueue("extension-catalog.json")
        enqueue("extension-catalog.json")
        enqueue("extension-installed.json")
        enqueue("extension-updated.json")
        enqueue("extension-uninstalled.json")

        val packageName = "eu.kanade.tachiyomi.extension.all.mangadex"
        val englishCatalog = client.listExtensions("en")
        assertEquals(listOf(packageName), englishCatalog.map { it.packageName })
        assertEquals("all", englishCatalog.single().language)
        assertEquals(englishCatalog, client.listExtensions("en"))
        assertEquals(englishCatalog, client.listExtensions("en", forceRefresh = true))
        client.setExtension(packageName, ExtensionAction.INSTALL)
        client.setExtension(packageName, ExtensionAction.UPDATE)
        client.setExtension(packageName, ExtensionAction.UNINSTALL)

        assertTrue(server.takeRequest().body.readUtf8().contains("RefreshExtensions"))
        assertTrue(server.takeRequest().body.readUtf8().contains("RefreshExtensions"))
        assertTrue(server.takeRequest().body.readUtf8().contains("\"install\":true"))
        assertTrue(server.takeRequest().body.readUtf8().contains("\"update\":true"))
        assertTrue(server.takeRequest().body.readUtf8().contains("\"uninstall\":true"))
    }

    @Test
    fun coverQualityPreferenceIsLoweredOnceWhileStillAtItsDefault() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"source":{"preferences":[{"key":"thumbnailQuality_en","title":"Cover quality","currentValue":"","default":"","entries":["Original","Medium","Low"],"entryValues":["",".512.jpg",".256.jpg"]}]}}}""",
            ),
        )
        server.enqueue(MockResponse().setBody("""{"data":{"updateSourcePreference":{"clientMutationId":null}}}"""))

        client.initializeLowQualityCoverPreference("2499283573021220255")
        client.initializeLowQualityCoverPreference("2499283573021220255")

        val preferenceRequest = server.takeRequest().body.readUtf8()
        assertTrue(preferenceRequest.contains("SourcePreferences"))
        assertTrue(preferenceRequest.contains("2499283573021220255"))
        val updateRequest = server.takeRequest().body.readUtf8()
        assertTrue(updateRequest.contains("UpdateSourcePreference"))
        assertTrue(updateRequest.contains("\"position\":0"))
        assertTrue(updateRequest.contains("\"listState\":\".256.jpg\""))
        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
    }

    @Test
    fun coverQualityPreferencePreservesValueCustomizedFromDefault() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """{"data":{"source":{"preferences":[{"key":"thumbnailQuality_en","title":"Cover quality","currentValue":".512.jpg","default":"","entries":["Original","Medium","Low"],"entryValues":["",".512.jpg",".256.jpg"]}]}}}""",
            ),
        )

        client.initializeLowQualityCoverPreference("2499283573021220255")

        assertTrue(server.takeRequest().body.readUtf8().contains("SourcePreferences"))
        assertNull(server.takeRequest(100, TimeUnit.MILLISECONDS))
    }

    @Test
    fun sourceBrowseOperationsPreservePaginationAndMapManga() = runBlocking {
        enqueue("sources.json")
        enqueue("search-bleach.json")
        enqueue("popular.json")
        enqueue("latest.json")

        val source = client.listSources().single()
        assertEquals("2499283573021220255", source.id)
        assertEquals("MangaDex", source.name)
        assertEquals("en", source.lang)
        assertNull(source.iconUrl)

        val search = client.fetchSourceManga(source.id, FetchSourceMangaType.SEARCH, 1, "Bleach")
        val popular = client.fetchSourceManga(source.id, FetchSourceMangaType.POPULAR, 1, null)
        val latest = client.fetchSourceManga(source.id, FetchSourceMangaType.LATEST, 1, null)

        assertEquals(true, search.hasNextPage)
        assertEquals(listOf("Bleach (Pre-Serialization)", "Bleach"), search.results.map { it.title })
        assertEquals("2499283573021220255", search.results.last().sourceId)
        assertEquals("No Taste for Gyaru and Vegetables", popular.results.single().title)
        assertEquals("Miss Kobayashi's Dragon Maid", latest.results.single().title)
        assertTrue(server.takeRequest().body.readUtf8().contains("ListSources"))
        val searchRequest = server.takeRequest().body.readUtf8()
        assertTrue(searchRequest.contains("SEARCH"))
        assertTrue(searchRequest.contains("Bleach"))
        assertTrue(server.takeRequest().body.readUtf8().contains("POPULAR"))
        assertTrue(server.takeRequest().body.readUtf8().contains("LATEST"))
    }

    @Test
    fun detailsChaptersPagesAndImageBytesAreMapped() = runBlocking {
        enqueue("manga-details.json")
        enqueue("chapters.json")
        enqueue("chapter-pages.json")
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x01, 0x02, 0xff.toByte(), 0xd9.toByte()))),
        )

        val details = client.fetchMangaDetails("129")
        val chapters = client.fetchChapters("129")
        val pages = client.fetchChapterPages("2")
        val image = client.fetchPageImage(pages.first())

        assertEquals("Bleach", details.title)
        assertEquals("Kubo Tite", details.author)
        assertEquals("2499283573021220255", details.sourceId)
        assertTrue(details.coverUrl!!.endsWith("/api/v1/manga/129/thumbnail"))
        assertEquals(336.0, chapters.single().number)
        assertEquals("Ju-Ni", chapters.single().scanlator)
        assertNull(chapters.single().pageCount)
        assertEquals(Instant.ofEpochMilli(1518123163000), chapters.single().uploadDate)
        assertEquals(listOf(0, 1), pages.map { it.index })
        assertEquals("/api/v1/manga/129/chapter/1/page/0", pages.first().imageUrl.removePrefix(server.url("/").toString().trimEnd('/')))
        assertContentEquals(byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0x01, 0x02, 0xff.toByte(), 0xd9.toByte()), image)
    }

    @Test
    fun imageRateLimitExposesRetryAfterHeader() {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "5"))

        val error = assertFailsWith<EngineException> {
            runBlocking { client.fetchPageImage(Page(0, server.url("/image.jpg").toString())) }
        }

        assertIs<EngineError.RateLimited>(error.error)
        assertEquals(Duration.ofSeconds(5), error.retryAfter)
    }

    @Test
    fun cancellingPageImageRequestCancelsItsHttpCall() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val job = async(Dispatchers.IO) {
            client.fetchPageImage(Page(0, server.url("/slow-image.jpg").toString()))
        }
        assertTrue(server.takeRequest(2, TimeUnit.SECONDS) != null)
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
    }

    @Test
    fun graphqlSourceFailuresMapToExtensionFailed() {
        server.enqueue(
            MockResponse().setBody(
                """{"errors":[{"message":"HTTP error 404 from MangaDex","path":["fetchChapterPages"]}]}""",
            ),
        )

        val failure = assertFailsWith<EngineException> {
            runBlocking { client.fetchChapterPages("2") }
        }
        assertIs<EngineError.ExtensionFailed>(failure.error)
    }

    private fun enqueue(fixture: String) {
        val body = requireNotNull(javaClass.getResource("/fixtures/$fixture")) { "Missing fixture $fixture" }
            .readText()
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }
}
