package shiori.engine

import shiori.core.Manga
import shiori.core.MangaSourceEngine
import java.time.Duration

/** Lifecycle of the component that runs source extensions (on desktop, the Suwayomi child process). */
sealed interface EngineState {
    /** Nothing is running. */
    data object Stopped : EngineState

    /** A required component is being downloaded; progress is a fraction in [0.0, 1.0], or null if unknown. */
    data class Downloading(val progress: Double?) : EngineState

    /** Started, and readiness is being checked. */
    data object Starting : EngineState

    /** Ready. [baseUrl] is the loopback URL of the server on desktop. */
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

    /** The site wants a browser check. The app opens the challenge screen with these values, then retries. */
    data class CloudflareChallenge(val url: String, val userAgent: String) : EngineError

    /** The extension was built for an extension library this app cannot run. */
    data class IncompatibleExtension(val libVersion: String) : EngineError

    /** The engine is not ready yet, or is no longer running. */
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

/** A single page from a source operation, retaining its pagination signal. */
data class SourcePage<T>(
    val results: List<T>,
    val hasNextPage: Boolean,
)

/** A registered extension repository. Use its canonical [indexUrl] when removing it. */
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
    val iconUrl: String? = null,
    val isNsfw: Boolean = false,
    /** Set when the extension is installed but could not be loaded. */
    val loadError: EngineError? = null,
)

/**
 * Repository and extension controls exposed to the Sources UI.
 * All catalog and installation state is owned and persisted by the engine.
 */
interface RepositoryManager {
    /** Return repositories currently registered. */
    suspend fun listRepositories(): List<ExtensionRepository>

    /** Add a repository URL and return its canonicalized record. */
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

/** A source engine that also serves latest updates and says whether more pages follow. Pages are 1-based. */
interface PagedSourceEngine : MangaSourceEngine {
    suspend fun searchPage(sourceId: String, query: String, page: Int): SourcePage<Manga>

    suspend fun popularPage(sourceId: String, page: Int): SourcePage<Manga>

    /** Recently updated manga. Check [shiori.core.Source.supportsLatest] first. */
    suspend fun latestPage(sourceId: String, page: Int): SourcePage<Manga>

    override suspend fun search(sourceId: String, query: String, page: Int): List<Manga> =
        searchPage(sourceId, query, page).results

    override suspend fun popular(sourceId: String, page: Int): List<Manga> = popularPage(sourceId, page).results

    suspend fun latest(sourceId: String, page: Int): List<Manga> = latestPage(sourceId, page).results
}
