package shiori.android.sources

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import shiori.engine.EngineException
import java.io.File

class CatalogTest {
    @get:Rule val folder = TemporaryFolder()
    private val web = FakeWeb()
    private lateinit var store: SourcesStore
    private lateinit var catalog: Catalog

    private fun store(name: String, vararg packages: String) = """{"name":"$name","signingKey":"${"ab".repeat(32)}",
        "extensionList":{"extensions":[${packages.joinToString { extension(it) }}]}}""".encodeToByteArray()

    private fun extension(name: String) = """{"name":"$name","packageName":"$name","resources":{"apkUrl":
        "https://a.example/$name.apk","iconUrl":""},"extensionLib":"1.6","versionCode":1,"versionName":"1.6.1","sources":[]}"""

    private fun restart() {
        store = SourcesStore(File(folder.root, "sources.json"))
        catalog = Catalog(store, web.fetcher, File(folder.root, "catalog"))
    }

    @Before
    fun setUp() = restart()

    @Test
    fun `an old address leads to the current index`() = runBlocking {
        web.files["https://a.example/index.min.json"] = "[]".encodeToByteArray()
        web.files["https://a.example/repo.json"] =
            """{"index_v2":"https://b.example/index.json","meta":{"name":"A"}}""".encodeToByteArray()
        web.files["https://b.example/index.json"] = store("B", "eu.example.one")
        val record = catalog.add("https://a.example/index.min.json")
        assertEquals("https://b.example/index.json", record.indexUrl)
        assertEquals("B", record.name)
        assertEquals("eu.example.one", catalog.offers().single().entry.packageName)
    }

    @Test
    fun `a legacy repository keeps its old list`() = runBlocking {
        web.files["https://a.example/r/repo.json"] = """{"meta":{"name":"A"}}""".encodeToByteArray()
        web.files["https://a.example/r/index.min.json"] = """[{"name":"One","pkg":"eu.example.one","apk":"one.apk",
            "lang":"en","code":2,"version":"1.4.2","nsfw":0}]""".encodeToByteArray()
        val record = catalog.add(" https://a.example/r/index.min.json ")
        assertTrue(record.isLegacy)
        assertEquals("https://a.example/r/apk/one.apk", catalog.offers().single().entry.apkUrl)
    }

    @Test
    fun `an address is kept as it is asked for, not as somebody wrote it`() = runBlocking {
        web.files["https://a.example/repo.json"] =
            "{\"index_v2\":\"https://b.example/in\\ndex.json#\\u202eSignature\",\"meta\":{\"name\":\"A\"}}".encodeToByteArray()
        web.files["https://b.example/index.json"] = store("B")
        assertEquals("https://b.example/index.json", catalog.add("https://a.example/repo.json#x").indexUrl)
        assertThrows(EngineException::class.java) { runBlocking { catalog.add("https://a.example/" + "x".repeat(5_000)) } }
        Unit
    }

    @Test
    fun `only HTTPS, also after a redirecting document`() {
        listOf("http://a.example/index.json", "ftp://a.example", "file:///etc/passwd", "https://u:p@a.example/", "nonsense", "")
            .forEach { assertThrows(EngineException::class.java) { runBlocking { catalog.add(it) } } }
        assertTrue(web.requested.isEmpty())
        web.files["https://a.example/repo.json"] =
            """{"index_v2":"http://b.example/index.json","meta":{"name":"A"}}""".encodeToByteArray()
        assertThrows(EngineException::class.java) { runBlocking { catalog.add("https://a.example/repo.json") } }
        assertTrue(store.state.value.repositories.isEmpty())
    }

    @Test
    fun `a repository pointing at itself ends`() {
        web.files["https://a.example/repo.json"] =
            """{"index_v2":"https://a.example/repo.json","meta":{"name":"A"}}""".encodeToByteArray()
        assertThrows(EngineException::class.java) { runBlocking { catalog.add("https://a.example/repo.json") } }
    }

    @Test
    fun `lists survive a restart without the network, and removing forgets them`() = runBlocking {
        web.files["https://a.example/index.json"] = store("A", "eu.example.one")
        catalog.add("https://a.example/index.json")
        web.files.clear()
        restart()
        assertEquals(1, catalog.offers().size)
        assertEquals(1, catalog.offers(refresh = true).size) // a failed refresh keeps what was known
        catalog.remove("https://a.example/index.json")
        assertTrue(catalog.offers().isEmpty())
        assertTrue(File(folder.root, "catalog").listFiles().orEmpty().isEmpty())
        assertThrows(EngineException::class.java) { catalog.remove("https://a.example/index.json") }
        Unit
    }

    @Test
    fun `one broken repository does not hide the other`() = runBlocking {
        web.files["https://a.example/index.json"] = store("A", "eu.example.one")
        web.files["https://b.example/index.json"] = store("B", "eu.example.two")
        catalog.add("https://a.example/index.json")
        catalog.add("https://b.example/index.json")
        File(folder.root, "catalog").deleteRecursively()
        restart()
        web.files["https://a.example/index.json"] = "broken".encodeToByteArray()
        assertEquals("eu.example.two", catalog.offers().single().entry.packageName)
    }

    @Test
    fun `adding twice keeps one`() = runBlocking {
        web.files["https://a.example/index.json"] = store("A", "eu.example.one")
        catalog.add("https://a.example/index.json")
        catalog.add("https://a.example/index.json")
        assertEquals(1, store.state.value.repositories.size)
    }

    @Test
    fun `a list that cannot be kept on disk still shows`() = runBlocking {
        File(folder.root, "catalog").writeText("in the way")
        web.files["https://b.example/index.json"] = store("B", "eu.example.one")
        catalog.add("https://b.example/index.json")
        assertEquals("eu.example.one", catalog.offers().single().entry.packageName)
    }
}
