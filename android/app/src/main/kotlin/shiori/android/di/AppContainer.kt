package shiori.android.di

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
}
