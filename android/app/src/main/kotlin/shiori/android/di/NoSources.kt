package shiori.android.di

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.core.Source
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionRepository
import shiori.engine.ExtensionSigner
import shiori.engine.SourceExtension
import shiori.engine.SourcePage
import shiori.engine.SourcePreference
import shiori.engine.SourcePreferenceValue
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck

/** Nothing installed and nothing installable. Delete once :android:sources is wired in. */
internal object NoSources : SourcesFacade {
    override val installedSources: StateFlow<List<Source>?> = MutableStateFlow(emptyList())
    override val trustedSigners: Flow<List<ExtensionSigner>> = flowOf(emptyList())
    override suspend fun listSources(): List<Source> = emptyList()
    override suspend fun listRepositories(): List<ExtensionRepository> = emptyList()
    override suspend fun listExtensions(language: String?): List<SourceExtension> = emptyList()
    override suspend fun refreshExtensions(language: String?): List<SourceExtension> = emptyList()
    override suspend fun sourcePreferences(sourceId: String): List<SourcePreference> = emptyList()
    override suspend fun searchPage(sourceId: String, query: String, page: Int): SourcePage<Manga> = none()
    override suspend fun popularPage(sourceId: String, page: Int): SourcePage<Manga> = none()
    override suspend fun latestPage(sourceId: String, page: Int): SourcePage<Manga> = none()
    override suspend fun details(mangaId: String): Manga = none()
    override suspend fun chapters(mangaId: String): List<Chapter> = none()
    override suspend fun pages(chapterId: String): List<Page> = none()
    override suspend fun fetchPageImage(page: Page): ByteArray = none()
    override suspend fun fetchCover(manga: Manga): ByteArray = none()
    override suspend fun addRepository(indexUrl: String): ExtensionRepository = none()
    override suspend fun removeRepository(indexUrl: String) = none()
    override suspend fun installExtension(packageName: String) = none()
    override suspend fun updateExtension(packageName: String) = none()
    override suspend fun uninstallExtension(packageName: String) = none()
    override suspend fun retryExtension(packageName: String) = none()
    override suspend fun check(packageName: String): TrustCheck = none()
    override suspend fun trust(signer: ExtensionSigner) = none()
    override suspend fun revoke(signer: ExtensionSigner) = none()
    override suspend fun setSourcePreference(sourceId: String, key: String, value: SourcePreferenceValue) = none()

    private fun none(): Nothing = throw EngineException(EngineError.ServerNotReady)
}
