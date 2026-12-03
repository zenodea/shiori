package shiori.android.di

import shiori.android.kept.Updates
import shiori.android.kept.Shelf
import kotlinx.coroutines.flow.StateFlow
import shiori.android.catalog.MangaCatalog
import shiori.android.design.parts.CoverLoader
import shiori.android.downloads.DownloadsFacade
import shiori.android.settings.SettingsStore
import shiori.engine.SourcesFacade

/** Everything screens depend on. Made once per process, in `createContainer` of the build type. */
interface AppContainer {
    val sources: SourcesFacade
    val downloads: DownloadsFacade
    val settings: SettingsStore
    val covers: CoverLoader
    val catalog: MangaCatalog
    val shelf: Shelf
    val updates: Updates

    /** Grows whenever the network comes back. What failed without one is worth another try then. */
    val networkReturns: StateFlow<Int>
}
