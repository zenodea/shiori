package shiori.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import shiori.app.ui.downloads.DownloadsActions
import shiori.app.ui.downloads.DownloadsShelf
import shiori.app.ui.downloads.SavedMangaPane

/**
 * Everything below the top bar while the Downloads section is selected: the shelf,
 * or an opened saved manga with the normal export pane at the right.
 */
@Composable
internal fun DownloadsSection(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit, modifier: Modifier = Modifier) {
    val sourceNames = remember(state.sources) { state.sources.associate { it.id to it.name } }
    val actions = remember(onEvent) {
        DownloadsActions(
            selectManga = { onEvent(WorkbenchEvent.SelectShelfManga(it)) },
            openManga = { onEvent(WorkbenchEvent.OpenSavedManga(it)) },
            closeManga = { onEvent(WorkbenchEvent.CloseSavedManga) },
            read = { mangaId, chapterId -> onEvent(WorkbenchEvent.OpenReader(mangaId, chapterId)) },
            exportToKindle = { onEvent(WorkbenchEvent.OpenSavedManga(it)) },
            showFolder = { onEvent(WorkbenchEvent.ShowMangaFolder(it)) },
            removeManga = { onEvent(WorkbenchEvent.RemoveSavedManga(it)) },
            getMissing = { onEvent(WorkbenchEvent.DownloadMissingChapters(it)) },
            toggleChapter = { onEvent(WorkbenchEvent.ToggleChapter(it)) },
            selectAll = { onEvent(WorkbenchEvent.SelectAll) },
            selectNone = { onEvent(WorkbenchEvent.SelectNone) },
            openRangeDialog = { onEvent(WorkbenchEvent.OpenRangeDialog) },
        )
    }
    val opened = state.openedSavedMangaId?.let { id -> state.library.manga.firstOrNull { it.manga.id == id } }
    if (opened == null) {
        DownloadsShelf(
            library = state.library,
            jobs = state.downloadJobs,
            selectedMangaId = state.shelfSelectedMangaId,
            deviceName = thisDeviceName,
            actions = actions,
            modifier = modifier,
            sourceNames = sourceNames,
        )
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SavedMangaPane(
                manga = opened,
                selectedChapterIds = state.selectedChapterIds,
                missingChapterCount = null,
                deviceName = thisDeviceName,
                actions = actions,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                sourceNames = sourceNames,
            )
            WorkbenchRightPane(state, onEvent, Modifier.width(320.dp).fillMaxHeight())
        }
    }
}
