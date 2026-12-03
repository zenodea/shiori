package shiori.android.sources

import android.content.Context
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.MangasPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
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
import shiori.sourceapi.SourceApi
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The one entry point for the app. One instance per process: extensions share a network stack and a cookie jar.
 * Cheap to call; extensions start loading in the background.
 */
fun createSourcesFacade(context: Context): SourcesFacade = AndroidSources.get(context)

/** Runs Mihon extensions inside the app. See docs/android/SOURCES.md. */
internal class AndroidSources private constructor(private val context: Context) : SourcesFacade {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val extensionsDirectory = File(context.filesDir, "extensions")
    private val stateDirectory = File(context.filesDir, "sources")

    private val store = SourcesStore(File(stateDirectory, "sources.json"))
    private val fetcher = HttpsFetcher()
    private val catalog = Catalog(store, fetcher, File(stateDirectory, "catalog"))
    private val files = ExtensionFiles(extensionsDirectory, store, fetcher, PackageManagerManifestReader(context))
    private val attempts = LoadAttempts(File(stateDirectory, "loading"))
    private val records = MangaRecords(File(stateDirectory, "manga"))
    private val calls = SourceCalls(records)
    private val running = RunningExtensions()

    /** Guards install, uninstall, trust and load; never held while a source or a repository answers a request. */
    private val lock = Mutex()
    private val loaded = ConcurrentHashMap<String, LoadedExtension>()
    private val coverQualityChecked: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val loadErrors = ConcurrentHashMap<String, Throwable>()

    private val mutableInstalledSources = MutableStateFlow<List<shiori.core.Source>?>(null)
    override val installedSources: StateFlow<List<shiori.core.Source>?> = mutableInstalledSources.asStateFlow()

    private val firstLoad = scope.async {
        SourceApi.init(context)
        CrashGuard.install { loaded.values.map { it.classLoader } }
        lock.withLock {
            try {
                files.tidy()
            } catch (_: IOException) {
                // Nothing was removed that should not be; the next start tries again.
            }
            store.state.value.installs.values.sortedBy { it.installedAt }.forEach { load(it) }
            publish()
        }
    }

    // Repositories

    override suspend fun listRepositories() = manage { store.state.value.repositories.map { it.toRepository() } }

    override suspend fun addRepository(indexUrl: String): ExtensionRepository =
        manage { catalog.add(indexUrl).toRepository() }

    override suspend fun removeRepository(indexUrl: String) = manage { catalog.remove(indexUrl) }

    override suspend fun listExtensions(language: String?) = extensions(language, refresh = false)

    override suspend fun refreshExtensions(language: String?) = extensions(language, refresh = true)

    private suspend fun extensions(language: String?, refresh: Boolean): List<SourceExtension> =
        manage {
            val offers = preferredOffers(refresh)
            val installs = store.state.value.installs
            val available = offers.map { offer ->
                val installed = installs[offer.entry.packageName]
                SourceExtension(
                    packageName = offer.entry.packageName,
                    name = offer.entry.name,
                    language = offer.entry.language,
                    versionName = installed?.versionName ?: offer.entry.versionName,
                    isInstalled = installed != null,
                    hasUpdate = installed != null && offer.entry.versionCode > installed.versionCode,
                    isObsolete = false,
                    repositoryIndexUrl = offer.repository.indexUrl,
                    iconUrl = offer.entry.iconUrl?.takeIf { it.startsWith("https://") },
                    isNsfw = offer.entry.contentWarning != ContentWarning.SAFE,
                    loadError = loadErrors[offer.entry.packageName]?.let { loadError(it, installed) },
                )
            }
            val offered = offers.mapTo(HashSet()) { it.entry.packageName }
            val obsolete = installs.values.filter { it.packageName !in offered }.map {
                SourceExtension(
                    packageName = it.packageName,
                    name = it.name,
                    language = it.language,
                    versionName = it.versionName,
                    isInstalled = true,
                    hasUpdate = false,
                    isObsolete = true,
                    repositoryIndexUrl = it.repositoryIndexUrl,
                    iconUrl = it.iconUrl?.takeIf { url -> url.startsWith("https://") },
                    isNsfw = it.isNsfw,
                    loadError = loadErrors[it.packageName]?.let { error -> loadError(error, it) },
                )
            }
            (available + obsolete).filter {
                language.isNullOrBlank() || it.language.equals("all", ignoreCase = true) ||
                    it.language.equals(language, ignoreCase = true)
            }
        }

    /**
     * One offer per package: an installed extension stays with its own repository, others prefer a repository with the
     * key the package had before, then one whose key is trusted, then the one added first. So a new repository cannot
     * take over a name.
     */
    private suspend fun preferredOffers(refresh: Boolean): List<Catalog.Offer> {
        val state = store.state.value
        val trusted = state.trust.mapTo(HashSet()) { it.fingerprint }
        return catalog.offers(refresh).groupBy { it.entry.packageName }.values.mapNotNull { offers ->
            val installed = state.installs[offers.first().entry.packageName]
            if (installed != null) {
                offers.firstOrNull { it.repository.indexUrl == installed.repositoryIndexUrl }
                    ?: offers.firstOrNull { it.repository.signingKey == installed.fingerprint }
            } else {
                val known = state.signers[offers.first().entry.packageName]?.takeIf { it in trusted }
                offers.firstOrNull { known != null && it.repository.signingKey == known }
                    ?: offers.firstOrNull { it.repository.signingKey in trusted }
                    ?: offers.first()
            }
        }
    }

    // Trust

    override val trustedSigners: Flow<List<ExtensionSigner>> = store.state
        .map { state -> state.trust.map { it.toSigner() } }
        .distinctUntilChanged()

    override suspend fun check(packageName: String): TrustCheck = manage {
        val offer = offer(packageName)
        val file = files.download(offer)
        lock.withLock { files.check(offer, file) }
    }

    override suspend fun trust(signer: ExtensionSigner): Unit = manage {
        val fingerprint = RepositoryIndex.fingerprintOrNull(signer.fingerprint)
            ?: fail(EngineError.Other("This is not a signature fingerprint."))
        lock.withLock {
            store.update { it.confirm(signer.copy(fingerprint = fingerprint)) }
            // Installed copies that were waiting for this confirmation.
            store.state.value.installs.values
                .filter { it.fingerprint == fingerprint && !loaded.containsKey(it.packageName) }
                .forEach { load(it) }
            publish()
        }
    }

    override val restartNeeded: StateFlow<Boolean> get() = running.restartNeeded

    override suspend fun revoke(signer: ExtensionSigner) {
        val isSigned = { work: RunningExtensions.Work -> work.fingerprint.equals(signer.fingerprint, ignoreCase = true) }
        running.stop(isSigned) // At once: what follows waits for other work.
        withContext(NonCancellable) {
            manage {
                lock.withLock {
                    // Stop them first: that must happen even when the change cannot be saved.
                    running.stop(isSigned)
                    loaded.values.filter { it.record.fingerprint.equals(signer.fingerprint, ignoreCase = true) }.forEach {
                        loaded.remove(it.record.packageName)
                        loadErrors[it.record.packageName] =
                            ExtensionNotTrustedException(TrustCheck.NeedsConfirmation(signer))
                    }
                    publish()
                    store.update { it.revoke(signer.fingerprint) }
                    running.forget(isSigned)
                }
            }
        }
    }

    // Install

    override suspend fun installExtension(packageName: String) = place(packageName)

    override suspend fun updateExtension(packageName: String) {
        if (packageName !in store.state.value.installs) fail(EngineError.Other("This extension is not installed."))
        place(packageName)
    }

    private suspend fun place(packageName: String): Unit = manage {
        val offer = offer(packageName)
        val file = files.download(offer)
        lock.withLock {
            val record = files.install(offer, file)
            attempts.clear(packageName)
            loaded.remove(packageName)
            load(record)
            publish()
        }
        loadErrors[packageName]?.let { throw it }
    }

    override suspend fun uninstallExtension(packageName: String): Unit = manage {
        lock.withLock {
            files.uninstall(packageName)
            running.stop { it.packageName == packageName }
            running.forget { it.packageName == packageName }
            val sources = loaded.remove(packageName)?.sources.orEmpty()
            attempts.clear(packageName)
            loadErrors.remove(packageName)
            coverQualityChecked.removeAll(sources.map { it.id.toString() }.toSet())
            sources.forEach { runCatching { context.deleteSharedPreferences("source_${it.id}") } }
            publish()
        }
    }

    override suspend fun retryExtension(packageName: String): Unit = manage {
        lock.withLock {
            val record = store.state.value.installs[packageName]
                ?: fail(EngineError.Other("This extension is not installed."))
            attempts.clear(packageName)
            loaded.remove(packageName)
            load(record)
            publish()
        }
        loadErrors[packageName]?.let { throw it }
    }

    /** Repository and extension work: off the main thread, after the first load, with typed errors only. */
    private suspend fun <T> manage(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        firstLoad.await()
        if (store.isUnreadable) fail(EngineError.Other("Shiori could not read its list of extensions. Restart the app."))
        try {
            block()
        } catch (e: IOException) {
            fail(EngineError.Other("This could not be saved. The storage may be full."), e)
        }
    }

    private suspend fun offer(packageName: String): Catalog.Offer =
        preferredOffers(refresh = false).firstOrNull { it.entry.packageName == packageName }
            ?: fail(EngineError.Other("No repository offers this extension."))

    /** Never throws: a failure is kept for this extension alone. */
    private suspend fun load(record: InstallRecord) {
        val name = record.packageName
        loadErrors.remove(name)
        if (attempts.isBlocked(name)) {
            loadErrors[name] = EngineException(
                EngineError.ExtensionFailed("The extension stopped the app while it was starting."),
            )
            return
        }
        try {
            val staged = files.verified(record)
            val extension = ExtensionLoader.prepare(context, staged, record, running.start(name, record.fingerprint))
            attempts.begin(name)
            Isolation.call(extension.scope, LOAD_TIMEOUT) { ExtensionLoader.start(extension, staged.manifest) }
            attempts.clear(name)
            val taken = loaded.values.flatMap { it.sources }.mapTo(HashSet()) { it.id }
            extension.sources = extension.sources.distinctBy { it.id }.filterNot { it.id in taken }
            loaded[name] = extension
        } catch (e: CancellationException) {
            attempts.clear(name)
            throw e
        } catch (e: ExtensionNotTrustedException) {
            loadErrors[name] = e
        } catch (e: Throwable) {
            val tookTooLong = e.cause is TimeoutCancellationException
            if (!tookTooLong) attempts.clear(name) // It failed cleanly, so it is safe to try on the next launch.
            loadErrors[name] = if (tookTooLong) {
                EngineException(EngineError.ExtensionFailed("The extension took too long to start."), e)
            } else {
                ErrorMapping.map(e)
            }
        }
    }

    private fun publish() {
        mutableInstalledSources.value = loaded.values.sortedBy { it.record.installedAt }.flatMap { extension ->
            extension.sources.map { source ->
                shiori.core.Source(
                    id = source.id.toString(),
                    name = cleanName(source.name).ifEmpty { extension.record.packageName },
                    lang = cleanName(source.lang, RepositoryIndex.MAX_WORD),
                    iconUrl = extension.record.iconUrl?.takeIf { it.startsWith("https://") },
                    extensionPackageName = extension.record.packageName,
                    supportsLatest = source.supportsLatest,
                )
            }
        }
    }

    private fun loadError(error: Throwable, record: InstallRecord?): EngineError = when (error) {
        is EngineException -> error.error
        is ExtensionNotTrustedException -> EngineError.Other(
            when (val check = error.check) {
                is TrustCheck.Rejected -> check.reason
                is TrustCheck.SignatureChanged -> "The extension is signed with another key than before."
                else -> if (record?.recovered == true) {
                    "Shiori's list of trusted signatures was damaged. Confirm this extension's signature again to use it."
                } else {
                    "The extension's signature is not trusted."
                }
            },
        )
        else -> EngineError.ExtensionFailed("The extension could not be loaded.")
    }

    // Reading

    override suspend fun listSources(): List<shiori.core.Source> {
        firstLoad.await()
        return installedSources.value.orEmpty()
    }

    override suspend fun searchPage(sourceId: String, query: String, page: Int): SourcePage<Manga> =
        list(sourceId) { it.getSearchManga(page, query, it.getFilterList()) }

    override suspend fun popularPage(sourceId: String, page: Int): SourcePage<Manga> =
        list(sourceId) { it.getPopularManga(page) }

    override suspend fun latestPage(sourceId: String, page: Int): SourcePage<Manga> = list(sourceId) {
        if (!it.supportsLatest) fail(EngineError.ExtensionFailed("This source has no list of latest updates."))
        it.getLatestUpdates(page)
    }

    private suspend fun list(sourceId: String, block: suspend (Source) -> MangasPage): SourcePage<Manga> {
        lowerCoverQuality(sourceId)
        return ask(sourceId) { calls.page(it, block(it)) }
    }

    override suspend fun details(mangaId: String): Manga =
        ask(Ids.manga(mangaId).sourceId.toString()) { calls.details(it, mangaId) }

    override suspend fun chapters(mangaId: String): List<Chapter> =
        ask(Ids.manga(mangaId).sourceId.toString()) { calls.chapters(it, mangaId) }

    override suspend fun pages(chapterId: String): List<Page> =
        ask(Ids.chapter(chapterId).manga.sourceId.toString()) { calls.pages(it, chapterId) }

    override suspend fun fetchPageImage(page: Page): ByteArray =
        ask(Ids.page(page.imageUrl).chapter.manga.sourceId.toString(), IMAGE_TIMEOUT) { calls.image(it, page) }

    override suspend fun fetchCover(manga: Manga): ByteArray {
        val url = manga.coverUrl ?: fail(EngineError.Other("This manga has no cover."))
        return ask(manga.sourceId, IMAGE_TIMEOUT) { calls.cover(it, url) }
    }

    override suspend fun sourcePreferences(sourceId: String): List<SourcePreference> =
        onMain(sourceId) {
            SourcePreferences.lowerCoverQuality(context, it)
            SourcePreferences.read(context, it)
        }

    override suspend fun setSourcePreference(sourceId: String, key: String, value: SourcePreferenceValue): Unit =
        onMain(sourceId) { SourcePreferences.write(context, it, key, value) }

    /** A list shows many covers, and some sources send originals of several megabytes unless told otherwise. */
    private suspend fun lowerCoverQuality(sourceId: String) {
        if (!coverQualityChecked.add(sourceId)) return
        try {
            onMain(sourceId) { SourcePreferences.lowerCoverQuality(context, it) }
        } catch (_: EngineException) {
            // Only a saving; the list itself reports what is wrong.
        }
    }

    private suspend fun <T> ask(sourceId: String, timeout: Duration = REQUEST_TIMEOUT, block: suspend (Source) -> T): T {
        val (extension, source) = find(sourceId)
        return Isolation.call(extension.scope, timeout) { block(source) }
    }

    /** Extensions build their settings from Android views' preference classes, which belong on the main thread. */
    private suspend fun <T> onMain(sourceId: String, block: (Source) -> T): T {
        val (_, source) = find(sourceId)
        return withContext(Dispatchers.Main) {
            try {
                block(source)
            } catch (e: Throwable) {
                throw ErrorMapping.map(e)
            }
        }
    }

    private suspend fun find(sourceId: String): Pair<LoadedExtension, Source> {
        firstLoad.await()
        loaded.values.forEach { extension ->
            extension.sources.firstOrNull { it.id.toString() == sourceId }?.let { return extension to it }
        }
        fail(EngineError.Other("The source is not installed or did not load."))
    }

    private fun RepositoryRecord.toRepository() = ExtensionRepository(indexUrl, name, isLegacy)

    private fun TrustRecord.toSigner() =
        ExtensionSigner(packageName, extensionName, repositoryIndexUrl, repositoryName, fingerprint)

    companion object {
        private val LOAD_TIMEOUT = 15.seconds
        private val REQUEST_TIMEOUT = 90.seconds
        private val IMAGE_TIMEOUT = 120.seconds

        @Volatile
        private var instance: AndroidSources? = null

        fun get(context: Context): AndroidSources = instance ?: synchronized(this) {
            instance ?: AndroidSources(context.applicationContext).also { instance = it }
        }
    }
}
