package shiori.android.di

import shiori.android.kept.Updates
import kotlinx.coroutines.launch
import shiori.android.kept.Shelf
import shiori.android.covers.CoverDisk
import java.io.File
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import shiori.android.catalog.MangaCatalog
import shiori.android.covers.AppCoverLoader
import shiori.android.downloads.NetworkMonitor
import shiori.android.downloads.createDownloads
import shiori.android.downloads.returns
import shiori.android.settings.DataStoreSettings
import shiori.android.sources.createSourcesFacade
import shiori.engine.SourcesFacade

/** The app as shipped. App-private storage only, so no storage permission is needed. */
class RealContainer(
    context: Context,
    override val sources: SourcesFacade = createSourcesFacade(context),
) : AppContainer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val network = NetworkMonitor(context).state

    override val settings = DataStoreSettings(
        PreferenceDataStoreFactory.create(scope = scope) { context.preferencesDataStoreFile("settings") },
        scope,
    )
    override val downloads = createDownloads(context, sources, settings, scope, network)
    override val covers = AppCoverLoader(CoverDisk(File(context.cacheDir, "covers")), sources::fetchCover)
    override val catalog = MangaCatalog(sources, downloads)
    override val shelf = Shelf(File(context.filesDir, "library.json"), scope).also { shelf -> scope.launch { shelf.follow(downloads) } }
    override val updates = Updates(File(context.filesDir, "updates.json"), scope, shelf, catalog, covers::awaitIdle)
    override val networkReturns = network.returns().stateIn(scope, SharingStarted.Eagerly, 0)
}
