package shiori.android.di

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import shiori.android.catalog.MangaCatalog
import shiori.android.covers.AppCoverLoader
import shiori.android.downloads.createDownloads
import shiori.android.settings.DataStoreSettings
import shiori.engine.SourcesFacade

/** The app as shipped. App-private storage only, so no storage permission is needed. */
class RealContainer(
    context: Context,
    // TODO(sources): shiori.android.sources.createSourcesFacade(context), once that branch is merged.
    override val sources: SourcesFacade = NoSources,
) : AppContainer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val settings = DataStoreSettings(
        PreferenceDataStoreFactory.create(scope = scope) { context.preferencesDataStoreFile("settings") },
        scope,
    )
    override val downloads = createDownloads(context, sources, settings, scope)
    override val covers = AppCoverLoader(sources::fetchCover)
    override val catalog = MangaCatalog(sources, downloads)
}
