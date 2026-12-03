package shiori.android.ui.manga

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import shiori.android.catalog.MangaRef
import shiori.android.catalog.coverSource
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.parts.Cover
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.di.AppContainer
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.sharedCover

/** Placeholder that shows the two-pane helper and the shared cover. Keep the signature. */
@Composable
fun MangaScreen(container: AppContainer, navigator: Navigator, manga: MangaRef) {
    val details = @Composable {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Cover(manga.toManga().coverSource(), Modifier.sharedCover(manga).width(104.dp))
            Text(manga.title, Modifier.padding(vertical = 12.dp), color = Shiori.colors.text, style = ShioriType.screenTitle)
            PrimaryButton("Read", { navigator.open(Route.Reader(manga)) }, icon = ShioriIcons.Book)
        }
    }
    val chapters = @Composable { EmptyState(ShioriIcons.Shelf, "Chapters", "This screen is not built yet.") }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
        ScreenHeader("Manga", onBack = navigator::back)
        if (LocalWindowLayout.current.twoPane) {
            TwoPane(details, chapters, Modifier.weight(1f))
        } else {
            details()
            Row(Modifier.weight(1f)) { chapters() }
        }
    }
}
