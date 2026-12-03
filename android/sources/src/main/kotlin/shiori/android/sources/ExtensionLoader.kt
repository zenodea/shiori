package shiori.android.sources

import android.content.Context
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import kotlinx.coroutines.CoroutineScope
import mihon.data.dalvik.DelegateLastClassLoaderCompat
import shiori.engine.EngineError

/** A running extension; everything it does runs in [scope]. */
internal class LoadedExtension(
    val record: InstallRecord,
    val classLoader: ClassLoader,
    val scope: CoroutineScope,
) {
    var sources: List<Source> = emptyList()
}

internal object ExtensionLoader {
    fun prepare(context: Context, staged: ExtensionFiles.Staged, record: InstallRecord, scope: CoroutineScope) = LoadedExtension(
        record,
        DelegateLastClassLoaderCompat(staged.file.path, null, context.classLoader),
        scope,
    )

    /** Creates the sources. This is the first moment extension code runs. */
    fun start(extension: LoadedExtension, manifest: ExtensionManifest) {
        val sources = manifest.sourceClasses.flatMap { name ->
            val type = Class.forName(name, false, extension.classLoader)
            when (val instance = type.getDeclaredConstructor().newInstance()) {
                is Source -> listOf(instance)
                is SourceFactory -> instance.createSources()
                else -> fail(EngineError.ExtensionFailed("The extension contains no source."))
            }
        }
        // Reading the id and name runs extension code too, so do it here, where a failure is caught.
        sources.forEach { source ->
            source.id
            source.name
            source.lang
            source.supportsLatest
        }
        extension.sources = sources
    }
}
