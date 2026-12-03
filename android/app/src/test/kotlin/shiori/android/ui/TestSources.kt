package shiori.android.ui

import kotlinx.coroutines.flow.MutableStateFlow
import shiori.android.fake.Demo
import shiori.android.fake.FakeSources
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Source
import shiori.engine.ExtensionRepository
import shiori.engine.SourceExtension
import shiori.engine.SourcePage
import shiori.engine.SourcePreference
import shiori.engine.SourcePreferenceValue
import shiori.engine.SourcesFacade

/** [FakeSources] with the calls these screens' tests steer. */
class TestSources(private val base: FakeSources = FakeSources()) : SourcesFacade by base {
    val requests = mutableListOf<String>()
    var pages: ((Int) -> SourcePage<Manga>)? = null
    var failure: Throwable? = null
    var countCalls = 0
    var chapters: suspend (String) -> List<Chapter> = { id -> Demo.manga.firstOrNull { it.id == id }?.let(Demo::chapters).orEmpty() }
    var catalog: List<SourceExtension>? = null
    var noRepositories = false
    val installed = MutableStateFlow<List<Source>?>(Demo.sources)
    var preferences: List<SourcePreference> = emptyList()
    val set = mutableListOf<Pair<String, SourcePreferenceValue>>()
    val calls = mutableListOf<String>()

    override val installedSources get() = installed

    private suspend fun answer(name: String, page: Int, load: suspend () -> SourcePage<Manga>): SourcePage<Manga> {
        requests += "$name:$page"
        failure?.let { throw it }
        return pages?.invoke(page) ?: load()
    }

    override suspend fun searchPage(sourceId: String, query: String, page: Int) = answer("$sourceId/search/$query", page) { base.searchPage(sourceId, query, page) }
    override suspend fun popularPage(sourceId: String, page: Int) = answer("$sourceId/popular", page) { base.popularPage(sourceId, page) }
    override suspend fun latestPage(sourceId: String, page: Int) = answer("$sourceId/latest", page) { base.latestPage(sourceId, page) }
    override suspend fun chapters(mangaId: String): List<Chapter> {
        countCalls++
        return chapters.invoke(mangaId)
    }

    override suspend fun listRepositories(): List<ExtensionRepository> = if (noRepositories) emptyList() else base.listRepositories()
    override suspend fun listExtensions(language: String?) = catalog ?: base.listExtensions(language)
    override suspend fun refreshExtensions(language: String?) = listExtensions(language)
    override suspend fun installExtension(packageName: String) {
        calls += "install $packageName"
        base.installExtension(packageName)
    }

    override suspend fun trust(signer: shiori.engine.ExtensionSigner) {
        calls += "trust ${signer.fingerprint}"
        base.trust(signer)
    }

    override suspend fun sourcePreferences(sourceId: String) = preferences
    override suspend fun setSourcePreference(sourceId: String, key: String, value: SourcePreferenceValue) {
        set += key to value
    }
}

/** As many extensions as a large repository lists. */
fun manyExtensions(count: Int = 1_700): List<SourceExtension> = List(count) { i ->
    val languages = listOf("en", "es", "ja", "pt-BR", "fr", "all", "de", "id")
    SourceExtension(
        "demo.many.x$i", "Example Source ${i.toString().padStart(4, '0')}", languages[i % languages.size], "1.4.$i",
        isInstalled = i < 3, hasUpdate = i == 1, isObsolete = false, "https://repo.example/index.min.json", isNsfw = i % 7 == 0,
    )
}
