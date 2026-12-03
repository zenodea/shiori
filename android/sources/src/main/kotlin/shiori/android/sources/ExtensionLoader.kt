package shiori.android.sources

import android.content.Context
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import mihon.data.dalvik.DelegateLastClassLoaderCompat
import shiori.engine.EngineError

/** A running extension. [dispatcher] caps its threads, so a stuck one cannot starve the others. */
internal class LoadedExtension(
    val record: InstallRecord,
    val classLoader: ClassLoader,
    val dispatcher: CoroutineDispatcher,
) {
    var sources: List<Source> = emptyList()
}

internal object ExtensionLoader {
    private const val THREADS_PER_EXTENSION = 6

    fun prepare(context: Context, staged: ExtensionFiles.Staged, record: InstallRecord) = LoadedExtension(
        record,
        DelegateLastClassLoaderCompat(staged.file.path, null, context.classLoader),
        Dispatchers.IO.limitedParallelism(THREADS_PER_EXTENSION, record.packageName),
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
