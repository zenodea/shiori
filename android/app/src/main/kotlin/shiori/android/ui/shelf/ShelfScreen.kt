package shiori.android.ui.shelf

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import shiori.android.catalog.coverSource
import shiori.android.catalog.toRef
import shiori.android.design.motion.RevealViewport
import shiori.android.design.motion.rememberStaggeredReveal
import shiori.android.design.motion.revealItem
import shiori.android.design.parts.Cover
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.fadingEdges
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.sharedCover
import shiori.android.shell.HeaderIcon
import shiori.android.shell.HeaderSettingsButton

/** Placeholder that shows covers, the staggered reveal and the shared cover. Keep the signature. */
@Composable
fun ShelfScreen(container: AppContainer, navigator: Navigator) {
    val library by container.downloads.library.collectAsStateWithLifecycle()
    val grid = rememberLazyGridState()
    val reveal = rememberStaggeredReveal("shelf", ready = library.manga.isNotEmpty())
    RevealViewport(reveal, grid)
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Downloaded", leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })
        if (library.loaded && library.manga.isEmpty()) {
            EmptyState(ShioriIcons.Shelf, "Nothing downloaded yet", "Find something in Browse and download a chapter.")
            return
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.weight(1f).fadingEdges(grid).testTag("shelf"),
            state = grid,
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(library.manga, key = { it.manga.id }) { saved ->
                val ref = saved.manga.toRef()
                Column(Modifier.revealItem(reveal, saved.manga.id).clickable { navigator.open(Route.Manga(ref)) }) {
                    Cover(saved.manga.coverSource(saved), Modifier.sharedCover(ref))
                    Text(saved.manga.title, Modifier.padding(top = 10.dp), color = Shiori.colors.text, style = ShioriType.coverTitle)
                    Text("${saved.chapters.size} chapters", color = Shiori.colors.textMuted, style = ShioriType.small)
                }
            }
        }
    }
}
