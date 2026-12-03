package shiori.engine

import kotlinx.coroutines.flow.StateFlow
import java.nio.file.Path
import java.time.Duration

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
) : PagedSourceEngine, RepositoryManager, AutoCloseable {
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

    /** Search a source and retain Suwayomi's `hasNextPage` value. Pages are 1-based. */
    override suspend fun searchPage(sourceId: String, query: String, page: Int): SourcePage<shiori.core.Manga> =
        graphQlClient.fetchSourceManga(sourceId, FetchSourceMangaType.SEARCH, page, query)

    /** Fetch popular manga and retain Suwayomi's `hasNextPage` value. Pages are 1-based. */
    override suspend fun popularPage(sourceId: String, page: Int): SourcePage<shiori.core.Manga> =
        graphQlClient.fetchSourceManga(sourceId, FetchSourceMangaType.POPULAR, page, null)

    /** Fetch latest manga and retain Suwayomi's `hasNextPage` value. Pages are 1-based. */
    override suspend fun latestPage(sourceId: String, page: Int): SourcePage<shiori.core.Manga> =
        graphQlClient.fetchSourceManga(sourceId, FetchSourceMangaType.LATEST, page, null)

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
