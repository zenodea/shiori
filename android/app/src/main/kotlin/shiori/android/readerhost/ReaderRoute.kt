package shiori.android.readerhost

import shiori.android.backcover.privateKey
import shiori.android.backcover.BackCover
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import shiori.android.ui.browse.rememberBrowserCheck
import shiori.android.ui.manga.thisDevice

/** Connects the reader module to the catalog, the downloads and the settings. */
@Composable
fun ReaderRoute(container: AppContainer, navigator: Navigator, manga: MangaRef, chapterId: String?, page: Int = 0) {
    // The chapter to come back to after process death, when the list is loaded again.
    var opened by rememberSaveable { mutableStateOf(chapterId) }
    val content = viewModel { CatalogReaderContent(manga.toManga(), container.catalog, container.downloads, opened, container.networkReturns) { place -> container.shelf.read(manga, place) } }
    LaunchedEffect(content) { content.opened.collect { if (it != null) opened = it } }
    val openCheck = rememberBrowserCheck(content::checked)
    LaunchedEffect(content, openCheck) { content.browserChecks.collect { openCheck(it) } }
    // The first chapter is the first one known when the reader opened, also when the source adds earlier ones.
    var start by rememberSaveable { mutableStateOf(chapterId) }
    val chapters by content.chapters.collectAsStateWithLifecycle()
    if (start == null) chapters?.firstOrNull()?.let { start = it.id }
    val settings by container.settings.settings.collectAsStateWithLifecycle()
    val kept by container.shelf.state.collectAsStateWithLifecycle()
    val strip = kept?.get(manga)?.longStrip ?: (settings?.longStrip == true)
    val savedLabel = "On ${thisDevice()}"
    Box(Modifier.fillMaxSize()) {
        key(start) {
            Reader(
                content = content,
                initialChapterId = start,
                settings = remember(settings, savedLabel, strip) { (settings ?: ShioriSettings()).forReader(savedLabel, strip) },
                onBack = navigator::back,
                onOpenSettings = { navigator.open(Route.Settings) },
                initialPage = page,
                onStrip = { container.shelf.readAs(manga, it) },
            )
        }
        BackCover(
            manga, container.covers,
            on = settings?.coverOnBack == true,
            private = settings?.privateCovers?.contains(manga.privateKey()) == true,
            Modifier.align(Alignment.TopCenter),
        )
    }
}

private fun ShioriSettings.forReader(savedLabel: String, strip: Boolean) = ReaderSettings(
    rightToLeft = pageOrder == PageOrder.RIGHT_TO_LEFT,
    twoPagesWhenWide = twoPagesWhenWide,
    volumeKeys = volumeKeysTurnPages,
    keepScreenOn = keepScreenOn,
    trimMargins = trimMargins,
    savedLabel = savedLabel,
    strip = strip,
    stripGaps = stripGaps,
    stripFullWidth = stripFullWidth,
)
