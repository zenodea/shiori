package shiori.android.fake

import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import shiori.android.kept.Updates
import shiori.android.kept.Shelf
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import shiori.android.catalog.MangaCatalog
import shiori.android.covers.AppCoverLoader
import shiori.android.design.parts.CoverLoader
import shiori.android.di.AppContainer
import shiori.android.downloads.DownloadsFacade
import shiori.android.settings.SettingsStore
import shiori.android.settings.ShioriSettings
import shiori.engine.SourcesFacade
import java.io.File

class FakeSettings(initial: ShioriSettings? = ShioriSettings()) : SettingsStore {
    override val settings = MutableStateFlow(initial)
    override suspend fun update(change: (ShioriSettings) -> ShioriSettings) = settings.update { change(it ?: ShioriSettings()) }
}

/** Everything fake. Tests replace single parts by passing their own. */
class FakeContainer(
    override val sources: SourcesFacade = FakeSources(),
    override val downloads: DownloadsFacade = FakeDownloads.demo(),
    override val settings: SettingsStore = FakeSettings(),
    override val covers: CoverLoader = AppCoverLoader(fetch = sources::fetchCover),
    override val shelf: Shelf = Shelf(),
) : AppContainer {
    override val catalog = MangaCatalog(sources, downloads)
    override val updates = Updates(null, CoroutineScope(SupervisorJob() + Dispatchers.Default), shelf, catalog)
    override val networkReturns = MutableStateFlow(0)

    companion object {
        /** With the demo artwork, a little network delay, and the settings given. */
        fun forApp(context: Context, settings: SettingsStore = FakeSettings(), delayMillis: Long = 250): FakeContainer {
            val sources = FakeSources(
                asset = { path -> withContext(Dispatchers.IO) { context.assets.open(path).use { it.readBytes() } } },
                delayMillis = delayMillis,
                // adb shell run-as app.shiori.android.debug sh -c "echo 1700 > files/fake-extensions"
                moreExtensions = File(context.filesDir, "fake-extensions").takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull() ?: 0,
            )
            return FakeContainer(sources = sources, settings = settings)
        }
    }
}
