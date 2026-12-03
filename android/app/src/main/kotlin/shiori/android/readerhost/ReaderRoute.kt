package shiori.android.readerhost

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import shiori.android.catalog.MangaRef
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.reader.Reader
import shiori.android.reader.ReaderSettings
import shiori.android.settings.PageOrder
import shiori.android.settings.ShioriSettings
import shiori.android.ui.manga.thisDevice

/** Connects the reader module to the catalog, the downloads and the settings. */
@Composable
fun ReaderRoute(container: AppContainer, navigator: Navigator, manga: MangaRef, chapterId: String?) {
    val content = viewModel { CatalogReaderContent(manga.toManga(), container.catalog, container.downloads) }
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val savedLabel = "On ${thisDevice()}"
    Reader(
        content = content,
        initialChapterId = chapterId,
        settings = remember(settings, savedLabel) { (settings ?: ShioriSettings()).forReader(savedLabel) },
        onBack = navigator::back,
        onOpenSettings = { navigator.open(Route.Settings) },
    )
}

private fun ShioriSettings.forReader(savedLabel: String) = ReaderSettings(
    rightToLeft = pageOrder == PageOrder.RIGHT_TO_LEFT,
    twoPagesWhenWide = twoPagesWhenWide,
    volumeKeys = volumeKeysTurnPages,
    keepScreenOn = keepScreenOn,
    savedLabel = savedLabel,
)
