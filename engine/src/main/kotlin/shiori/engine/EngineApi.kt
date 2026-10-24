package shiori.engine

import kotlinx.coroutines.flow.StateFlow
import shiori.core.MangaSourceEngine
import java.nio.file.Path
import java.time.Duration

/** Current lifecycle status of the local Suwayomi child process. */
sealed interface EngineState {
    /** No Suwayomi process is running. */
    data object Stopped : EngineState

    /** The pinned server JAR is being downloaded; progress is a fraction in [0.0, 1.0], or null if unknown. */
    data class Downloading(val progress: Double?) : EngineState

    /** The server process has started and GraphQL readiness is being checked. */
    data object Starting : EngineState

    /** The server is ready at this loopback URL. */
    data class Ready(val baseUrl: String) : EngineState

    /** Startup failed and exposes a UI-safe classified error. */
    data class Failed(val reason: EngineError) : EngineState
}

/** Stable error categories for displaying source-engine failures in the UI. */
sealed interface EngineError {
    /** The local server or a remote source could not be reached. */
    data object NetworkUnavailable : EngineError

    /** The server or source rejected a request because of rate limiting. */
    data object RateLimited : EngineError

    /** A Mihon-compatible extension failed while handling its source request. */
    data class ExtensionFailed(val message: String) : EngineError

    /** Suwayomi has not reached GraphQL readiness, or is no longer running. */
    data object ServerNotReady : EngineError

    /** An unexpected server, protocol, or configuration error. */
    data class Other(val message: String) : EngineError
}

/** Exception wrapper used by the suspending API; inspect [error] for a UI-safe category. */
class EngineException(
    val error: EngineError,
    cause: Throwable? = null,
    val retryAfter: Duration? = null,
) : Exception(error.toString(), cause)

/** A single page from a source operation, retaining the server's pagination signal. */
data class SourcePage<T>(
    val results: List<T>,
    val hasNextPage: Boolean,
)

/** A repository returned by Suwayomi. Use its canonical [indexUrl] when removing it. */
data class ExtensionRepository(
    val indexUrl: String,
    val name: String,
    val isLegacy: Boolean,
)

/** An available extension entry from a repository. */
data class SourceExtension(
    val packageName: String,
    val name: String,
    val language: String,
    val versionName: String,
    val isInstalled: Boolean,
    val hasUpdate: Boolean,
    val isObsolete: Boolean,
    val repositoryIndexUrl: String? = null,
)

/**
 * Repository and extension controls exposed to the Sources UI.
 * All catalog and installation state is owned and persisted by Suwayomi.
 */
interface RepositoryManager {
    /** Return repositories currently registered in Suwayomi. */
    suspend fun listRepositories(): List<ExtensionRepository>

    /** Add a repository URL and return Suwayomi's canonicalized repository record. */
    suspend fun addRepository(indexUrl: String): ExtensionRepository

    /** Remove a repository by its canonical URL, such as the value returned by [addRepository]. */
    suspend fun removeRepository(indexUrl: String)

    /**
     * List extensions, optionally filtering by a language code such as `en`.
     * `all`-language entries remain visible for any requested language.
     */
    suspend fun listExtensions(language: String? = null): List<SourceExtension>

    /** Force a repository catalog refresh, then return its extensions with the optional language filter. */
    suspend fun refreshExtensions(language: String? = null): List<SourceExtension>

    /** Install an extension identified by its package name. */
    suspend fun installExtension(packageName: String)

    /** Update an installed extension identified by its package name. */
    suspend fun updateExtension(packageName: String)

    /** Uninstall an extension identified by its package name. */
    suspend fun uninstallExtension(packageName: String)
}

/**
 * Runtime settings for [SuwayomiEngine]. The server database and settings are written only below
 * `<appDataDirectory>/suwayomi`; the cached server JAR is kept separately below
 * `<appDataDirectory>/cache/suwayomi`.
 */
data class SuwayomiEngineConfig(
    val appDataDirectory: Path = defaultShioriAppDataDirectory(),
    val javaExecutable: Path = defaultJavaExecutable(),
    /** Explicit JAR path, defaulting to SHIORI_SUWAYOMI_JAR when that variable is set. */
    val jarOverride: Path? = System.getenv("SHIORI_SUWAYOMI_JAR")?.takeIf(String::isNotBlank)?.let(Path::of),
    val startupTimeout: Duration = Duration.ofSeconds(90),
    val readinessPollInterval: Duration = Duration.ofMillis(300),
)

/**
 * Select Shiori's platform application-data directory.
 * `SHIORI_DATA_DIR` overrides the platform default for isolated runs and diagnostics.
 * macOS uses `~/Library/Application Support/Shiori`; Linux follows XDG_DATA_HOME.
 */
fun defaultShioriAppDataDirectory(): Path {
    System.getenv("SHIORI_DATA_DIR")?.takeIf(String::isNotBlank)?.let { override ->
        return Path.of(override).toAbsolutePath().normalize()
    }
    val home = Path.of(System.getProperty("user.home"))
    val osName = System.getProperty("os.name", "").lowercase()
    return if (osName.contains("mac") || osName.contains("darwin")) {
        home.resolve("Library").resolve("Application Support").resolve("Shiori")
    } else {
        val xdgDataHome = System.getenv("XDG_DATA_HOME")?.takeIf(String::isNotBlank)?.let(Path::of)
        (xdgDataHome ?: home.resolve(".local").resolve("share")).resolve("shiori")
    }
}

private fun defaultJavaExecutable(): Path {
    val executable = if (System.getProperty("os.name", "").lowercase().contains("win")) "java.exe" else "java"
    return Path.of(System.getProperty("java.home"), "bin", executable)
}

/**
 * Run the Suwayomi server process and implement Shiori's source-engine contract.
 * Call [start] before source operations and [stop] when the application exits.
 */
class SuwayomiEngine(
    config: SuwayomiEngineConfig = SuwayomiEngineConfig(),
) : MangaSourceEngine, RepositoryManager, AutoCloseable {
    internal val process = SuwayomiProcess(config)
    private val graphQlClient: SuwayomiGraphQlClient by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        val endpoint = process.endpoint
            ?: throw EngineException(EngineError.ServerNotReady)
        SuwayomiGraphQlClient(endpoint)
    }

    /** Lifecycle events for download, startup, readiness, and failure. */
    val state: StateFlow<EngineState> = process.state

    /** Start the child JVM, wait for GraphQL readiness, and expose [EngineState.Ready]. */
    suspend fun start() = process.start()

    /** Stop Suwayomi gracefully, forcing termination only if it ignores SIGTERM. */
    suspend fun stop() {
        process.stop()
    }

    /** Synchronous lifecycle fallback for Java/Compose application shutdown. */
    override fun close() = process.close()

    override suspend fun listSources() = graphQlClient.listSources()

    override suspend fun search(sourceId: String, query: String, page: Int) =
        searchPage(sourceId, query, page).results

    /** Search a source and retain Suwayomi's `hasNextPage` value. Pages are 1-based. */
    suspend fun searchPage(sourceId: String, query: String, page: Int): SourcePage<shiori.core.Manga> =
        graphQlClient.fetchSourceManga(sourceId, FetchSourceMangaType.SEARCH, page, query)

    override suspend fun popular(sourceId: String, page: Int) = popularPage(sourceId, page).results

    /** Fetch popular manga and retain Suwayomi's `hasNextPage` value. Pages are 1-based. */
    suspend fun popularPage(sourceId: String, page: Int): SourcePage<shiori.core.Manga> =
        graphQlClient.fetchSourceManga(sourceId, FetchSourceMangaType.POPULAR, page, null)

    /** Fetch latest manga and retain Suwayomi's `hasNextPage` value. Pages are 1-based. */
    suspend fun latestPage(sourceId: String, page: Int): SourcePage<shiori.core.Manga> =
        graphQlClient.fetchSourceManga(sourceId, FetchSourceMangaType.LATEST, page, null)

    suspend fun latest(sourceId: String, page: Int): List<shiori.core.Manga> = latestPage(sourceId, page).results

    /** Apply a source's lowest cover-quality option on first use, preserving any customized value. */
    suspend fun initializeLowQualityCoverPreference(sourceId: String) =
        graphQlClient.initializeLowQualityCoverPreference(sourceId)

    override suspend fun details(mangaId: String) = graphQlClient.fetchMangaDetails(mangaId)

    override suspend fun chapters(mangaId: String) = graphQlClient.fetchChapters(mangaId)

    override suspend fun pages(chapterId: String) = graphQlClient.fetchChapterPages(chapterId)

    override suspend fun fetchPageImage(page: shiori.core.Page) = graphQlClient.fetchPageImage(page)

    override suspend fun listRepositories() = graphQlClient.listRepositories()

    override suspend fun addRepository(indexUrl: String) = graphQlClient.addRepository(indexUrl)

    override suspend fun removeRepository(indexUrl: String) = graphQlClient.removeRepository(indexUrl)

    override suspend fun listExtensions(language: String?) = graphQlClient.listExtensions(language)

    override suspend fun refreshExtensions(language: String?) = graphQlClient.listExtensions(language, forceRefresh = true)

    override suspend fun installExtension(packageName: String) = graphQlClient.setExtension(packageName, ExtensionAction.INSTALL)

    override suspend fun updateExtension(packageName: String) = graphQlClient.setExtension(packageName, ExtensionAction.UPDATE)

    override suspend fun uninstallExtension(packageName: String) = graphQlClient.setExtension(packageName, ExtensionAction.UNINSTALL)
}
