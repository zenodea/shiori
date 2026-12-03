package shiori.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import shiori.core.Manga
import shiori.core.Source

/**
 * Everything a mobile UI needs from the component that runs extensions in-process.
 *
 * Manga and chapter ids are stable and self-contained: they survive process death and reinstalling
 * an extension. [shiori.core.Page.imageUrl] is an opaque token; only [fetchPageImage] understands it.
 * Failures are [EngineException]s, or [ExtensionNotTrustedException] when a signature is refused.
 */
interface SourcesFacade : PagedSourceEngine, RepositoryManager, ExtensionTrust {
    /** Sources of installed, trusted extensions; null until the first load has finished. */
    val installedSources: StateFlow<List<Source>?>

    /**
     * Code of an extension the user stopped trusting or removed ran in this process. Its requests are cancelled, but
     * only ending the process removes it. Stays true until then.
     */
    val restartNeeded: StateFlow<Boolean> get() = NoRestart

    /** The manga's cover, fetched with its source's headers and cookies. */
    suspend fun fetchCover(manga: Manga): ByteArray

    /** Loads an installed extension again after [SourceExtension.loadError]. */
    suspend fun retryExtension(packageName: String)

    /** The source's own settings, empty when it has none. */
    suspend fun sourcePreferences(sourceId: String): List<SourcePreference>

    suspend fun setSourcePreference(sourceId: String, key: String, value: SourcePreferenceValue)
}

private val NoRestart = MutableStateFlow(false)

/** One setting an extension declares for a source. */
sealed interface SourcePreference {
    val key: String
    val title: String
    val summary: String?
    val enabled: Boolean

    data class Toggle(
        override val key: String,
        override val title: String,
        override val summary: String?,
        override val enabled: Boolean,
        val checked: Boolean,
    ) : SourcePreference

    data class Choice(
        override val key: String,
        override val title: String,
        override val summary: String?,
        override val enabled: Boolean,
        /** Label to stored value. */
        val entries: List<Pair<String, String>>,
        val selected: String?,
    ) : SourcePreference

    data class MultiChoice(
        override val key: String,
        override val title: String,
        override val summary: String?,
        override val enabled: Boolean,
        /** Label to stored value. */
        val entries: List<Pair<String, String>>,
        val selected: Set<String>,
    ) : SourcePreference

    data class Text(
        override val key: String,
        override val title: String,
        override val summary: String?,
        override val enabled: Boolean,
        val value: String,
    ) : SourcePreference
}

sealed interface SourcePreferenceValue {
    data class Bool(val value: Boolean) : SourcePreferenceValue
    data class Text(val value: String) : SourcePreferenceValue
    data class Choices(val values: Set<String>) : SourcePreferenceValue
}
