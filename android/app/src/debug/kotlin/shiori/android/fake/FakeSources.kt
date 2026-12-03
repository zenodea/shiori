package shiori.android.fake

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.core.Source
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.ExtensionRepository
import shiori.engine.ExtensionSigner
import shiori.engine.SourceExtension
import shiori.engine.SourcePage
import shiori.engine.SourcePreference
import shiori.engine.SourcePreferenceValue
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck

/**
 * [SourcesFacade] with the [Demo] manga. Tests steer it: [failure] makes every call fail,
 * [delayMillis] slows it down, and [untrusted]/[changed] decide what `check` answers.
 */
class FakeSources(
    private val asset: suspend (String) -> ByteArray = { byteArrayOf() },
    var delayMillis: Long = 0,
    /** More extensions to list, for a catalog as long as a real one. */
    moreExtensions: Int = 0,
) : SourcesFacade {
    var failure: EngineException? = null
    val untrusted = mutableSetOf("demo.tide")
    val changed = mutableSetOf("demo.reef")

    override val installedSources = MutableStateFlow<List<Source>?>(Demo.sources)
    override val restartNeeded = MutableStateFlow(false)
    private val repositories = MutableStateFlow(
        listOf(ExtensionRepository("https://repo.example/index.min.json", "Harbor repository", isLegacy = false)),
    )
    private val signers = MutableStateFlow(
        listOf(ExtensionSigner("demo.reef", "Reef Reader", "https://old.example/index.min.json", "Old repository", OLD)),
    )
    override val trustedSigners: Flow<List<ExtensionSigner>> = signers
    private val extensions = MutableStateFlow(
        Demo.sources.mapIndexed { i, it -> extension(it.extensionPackageName!!, it.name, installed = true, update = i == 1) } +
            extension("demo.tide", "Tide Pool") + extension("demo.reef", "Reef Reader") +
            List(moreExtensions) { extension("demo.more.x$it", "Example Source ${it.toString().padStart(4, '0')}") },
    )

    private suspend fun step() {
        delay(delayMillis)
        failure?.let { throw it }
    }

    private suspend fun page(list: List<Manga>, page: Int): SourcePage<Manga> {
        step()
        return SourcePage(if (page == 1) list else emptyList(), hasNextPage = false)
    }

    override suspend fun listSources(): List<Source> = installedSources.value.orEmpty()
    override suspend fun searchPage(sourceId: String, query: String, page: Int) =
        page(Demo.manga.filter { it.title.contains(query.trim(), ignoreCase = true) }, page)

    override suspend fun popularPage(sourceId: String, page: Int) = page(Demo.manga, page)
    override suspend fun latestPage(sourceId: String, page: Int) = page(Demo.manga.asReversed(), page)

    override suspend fun details(mangaId: String): Manga {
        step()
        return Demo.manga.first { it.id == mangaId }
    }

    override suspend fun chapters(mangaId: String): List<Chapter> = Demo.chapters(details(mangaId))

    override suspend fun pages(chapterId: String): List<Page> {
        step()
        return List(23) { Page(it, "demo/page-${it % 3 + 1}.webp#$chapterId/$it") }
    }

    override suspend fun fetchPageImage(page: Page): ByteArray {
        step()
        return asset(page.imageUrl.substringBefore('#'))
    }

    override suspend fun fetchCover(manga: Manga): ByteArray {
        step()
        return asset(manga.coverUrl ?: throw EngineException(EngineError.NetworkUnavailable))
    }

    override suspend fun listRepositories(): List<ExtensionRepository> = repositories.value

    override suspend fun addRepository(indexUrl: String): ExtensionRepository {
        step()
        if (!indexUrl.startsWith("https://")) throw EngineException(EngineError.Other("Repositories must use https."))
        return ExtensionRepository(indexUrl, indexUrl.removePrefix("https://").substringBefore('/'), isLegacy = false)
            .also { added -> repositories.update { it + added } }
    }

    override suspend fun removeRepository(indexUrl: String) = repositories.update { list -> list.filterNot { it.indexUrl == indexUrl } }
    override suspend fun listExtensions(language: String?): List<SourceExtension> {
        step()
        return extensions.value
    }

    override suspend fun refreshExtensions(language: String?) = listExtensions(language)

    override suspend fun installExtension(packageName: String) {
        step()
        val check = check(packageName)
        if (check !is TrustCheck.Trusted) throw ExtensionNotTrustedException(check)
        change(packageName) { it.copy(isInstalled = true) }
        val name = extensions.value.first { it.packageName == packageName }.name
        installedSources.update { it.orEmpty() + Source(packageName, name, "en", extensionPackageName = packageName) }
    }

    override suspend fun updateExtension(packageName: String) {
        step()
        change(packageName) { it.copy(hasUpdate = false) }
    }

    override suspend fun uninstallExtension(packageName: String) {
        restartNeeded.value = true
        change(packageName) { it.copy(isInstalled = false, hasUpdate = false) }
        installedSources.update { list -> list.orEmpty().filterNot { it.extensionPackageName == packageName } }
    }

    override suspend fun retryExtension(packageName: String) = change(packageName) { it.copy(loadError = null) }

    override suspend fun check(packageName: String): TrustCheck {
        step()
        val signer = ExtensionSigner(
            packageName = packageName,
            extensionName = extensions.value.first { it.packageName == packageName }.name,
            repositoryIndexUrl = repositories.value.firstOrNull()?.indexUrl.orEmpty(),
            repositoryName = repositories.value.firstOrNull()?.name.orEmpty(),
            fingerprint = "5f".repeat(32),
        )
        return when (packageName) {
            // Removing it and no longer trusting the old signature is the way back, as with the real sources.
            in changed -> if (extensions.value.any { it.packageName == packageName && it.isInstalled } || signers.value.any { it.fingerprint == OLD }) {
                TrustCheck.SignatureChanged(OLD, signer)
            } else {
                TrustCheck.NeedsConfirmation(signer)
            }
            in untrusted -> TrustCheck.NeedsConfirmation(signer)
            else -> TrustCheck.Trusted(signer)
        }
    }

    override suspend fun trust(signer: ExtensionSigner) {
        untrusted -= signer.packageName
        changed -= signer.packageName
        signers.update { it + signer }
    }

    override suspend fun revoke(signer: ExtensionSigner) {
        untrusted += signer.packageName
        signers.update { it - signer }
    }

    override suspend fun sourcePreferences(sourceId: String): List<SourcePreference> = listOf(
        SourcePreference.Toggle("low", "Smaller covers", null, enabled = true, checked = false),
    )

    override suspend fun setSourcePreference(sourceId: String, key: String, value: SourcePreferenceValue) = Unit

    private fun change(packageName: String, block: (SourceExtension) -> SourceExtension) =
        extensions.update { list -> list.map { if (it.packageName == packageName) block(it) else it } }

    private fun extension(id: String, name: String, installed: Boolean = false, update: Boolean = false) =
        SourceExtension(id, name, "en", "1.4.2", installed, update, isObsolete = false, "https://repo.example/index.min.json")
}

private val OLD = "a1".repeat(32)
