package shiori.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Everything below the top bar while the Downloads section is selected.
 * Placeholder body: the Downloads screens replace it. While a saved manga is open
 * (`state.openedSavedMangaId != null`) the normal export pane sits at the right.
 */
@Composable
internal fun DownloadsSection(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PaneCard(Modifier.weight(1f).fillMaxHeight()) {
            Box(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 14.dp)) {
                WText("Downloads", style = MaterialTheme.typography.titleMedium, color = palette.text)
            }
        }
        if (state.openedSavedMangaId != null) {
            WorkbenchRightPane(state, onEvent, Modifier.width(320.dp).fillMaxHeight())
        }
    }
}
