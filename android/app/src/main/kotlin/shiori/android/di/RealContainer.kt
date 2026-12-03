package shiori.android.di

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import shiori.android.catalog.MangaCatalog
import shiori.android.covers.AppCoverLoader
import shiori.android.downloads.LibraryDownloads
import shiori.android.settings.DataStoreSettings
import shiori.app.library.DownloadLibrary
import shiori.engine.SourcesFacade
import java.io.File

/** The app as shipped. App-private storage only, so no storage permission is needed. */
class RealContainer(context: Context) : AppContainer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // TODO(sources): shiori.android.sources.createSourcesFacade(context), once that branch is merged.
    override val sources: SourcesFacade = NoSources
    override val downloads = LibraryDownloads(sources, DownloadLibrary(File(context.filesDir, "downloads").toPath()), scope)
    override val settings = DataStoreSettings(
        PreferenceDataStoreFactory.create(scope = scope) { context.preferencesDataStoreFile("settings") },
        scope,
    )
    override val covers = AppCoverLoader(sources::fetchCover)
    override val catalog = MangaCatalog(sources, downloads)
}
