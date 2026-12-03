package shiori.android.ui.shelf

import shiori.android.design.motion.pressScale
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import shiori.android.catalog.coverSource
import shiori.android.catalog.isSame
import shiori.android.catalog.toRef
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.motion.RevealViewport
import shiori.android.design.motion.StaggeredReveal
import shiori.android.design.motion.rememberStaggeredReveal
import shiori.android.design.motion.revealItem
import shiori.android.design.parts.Cover
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ProgressBar
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.SearchField
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.fadingEdges
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.di.AppContainer
import shiori.android.downloads.DownloadItem
import shiori.android.nav.LocalSharedTransitionScope
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.sharedCover
import shiori.android.shell.HeaderIcon
import shiori.android.shell.HeaderSettingsButton
import shiori.android.ui.manga.chapterCount
import shiori.android.ui.manga.key
import shiori.android.ui.manga.largeText
import shiori.android.ui.manga.metaLine
import shiori.android.ui.manga.stateChange
import shiori.android.ui.manga.text
import shiori.android.ui.manga.thisDevice
import shiori.app.library.DownloadStatus
import shiori.app.library.SavedManga

/** Everything on the device. On wide windows the selected manga is shown beside the covers. */
@Composable
fun ShelfScreen(container: AppContainer, navigator: Navigator) {
    val library by container.downloads.library.collectAsStateWithLifecycle()
    val items by container.downloads.items.collectAsStateWithLifecycle()
    val sources by container.sources.installedSources.collectAsStateWithLifecycle()
    val model = viewModel { ShelfViewModel(container.catalog) }
    val listed by model.listed.collectAsStateWithLifecycle()
    val returns by container.networkReturns.collectAsStateWithLifecycle()
    val search = rememberTextFieldState()
    val grid = rememberLazyGridState()
    val twoPane = LocalWindowLayout.current.twoPane && library.manga.isNotEmpty()
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = library.manga.firstOrNull { it.manga.key() == selectedKey } ?: library.manga.firstOrNull()
    val shown by rememberUpdatedState(library.manga)
    val found by remember { derivedStateOf { shown.matching(search.text.toString()) } }
    // Everything below is remembered outside the panes, so folding does not lose it.
    val reveal = rememberStaggeredReveal("shelf", ready = library.manga.isNotEmpty())
    val details = rememberSaveableStateHolder()
    val active = items.filter { it.isActive }

    if (twoPane && selected != null) LaunchedEffect(selected.manga.key(), returns) { model.need(selected.manga, returns) }

    val shelf = @Composable {
        Column(Modifier.fillMaxSize()) {
            // Beside the rail, the title lines up with the search field.
            ScreenHeader("Downloaded", if (twoPane) Modifier.offset(x = (-16).dp) else Modifier, leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })
            when {
                !library.loaded -> Unit
                library.manga.isEmpty() && active.isNotEmpty() -> EmptyState(
                    ShioriIcons.Shelf, "Nothing downloaded yet", "Your first chapter appears here when it is done.",
                    actionLabel = "Show downloads", onAction = { navigator.select(Route.Activity) },
                )
                library.manga.isEmpty() -> EmptyState(
                    ShioriIcons.Shelf, "Nothing downloaded yet", "Find something in Browse and download a chapter.",
                    actionLabel = "Browse", onAction = { navigator.select(Route.Browse) },
                )
                else -> Covers(
                    found, search, grid, reveal, active,
                    selected = selected.takeIf { twoPane },
                    onOpen = { if (twoPane) selectedKey = it.manga.key() else navigator.open(Route.Manga(it.manga.toRef())) },
                )
            }
        }
    }
    if (!twoPane || selected == null) {
        shelf()
        return
    }
    val reduced = LocalReducedMotion.current
    TwoPane(
        first = shelf,
        second = {
            AnimatedContent(
                targetState = selected,
                contentKey = { it.manga.key() },
                transitionSpec = { stateChange(reduced) },
                label = "detail",
            ) { saved ->
                details.SaveableStateProvider(saved.manga.key()) {
                    ShelfDetail(
                        saved,
                        meta = metaLine(saved.manga, sources),
                        listed = listed[saved.manga.key()],
                        onRead = { chapterId -> navigator.open(Route.Reader(saved.manga.toRef(), chapterId)) },
                        onOpen = { navigator.open(Route.Manga(saved.manga.toRef())) },
                    )
                }
            }
        },
    )
}

internal fun List<SavedManga>.matching(query: String): List<SavedManga> {
    val text = query.trim()
    if (text.isEmpty()) return this
    return filter { it.manga.title.contains(text, ignoreCase = true) || it.manga.author?.contains(text, ignoreCase = true) == true }
}

@Composable
private fun Covers(
    manga: List<SavedManga>,
    search: TextFieldState,
    grid: LazyGridState,
    reveal: StaggeredReveal,
    active: List<DownloadItem>,
    selected: SavedManga?,
    onOpen: (SavedManga) -> Unit,
) {
    RevealViewport(reveal, grid)
    val side = if (selected == null) 16.dp else 4.dp
    // The bar takes the inset itself; beside the rail the grid reaches the bottom of the window.
    val bottom = if (LocalWindowLayout.current.useRail) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    Column(Modifier.fillMaxSize()) {
        SearchField(search, "Search downloads", Modifier.padding(start = side, end = 16.dp, bottom = 8.dp))
        if (manga.isEmpty()) {
            EmptyState(
                ShioriIcons.Search, "No match", "No manga on ${thisDevice()} matches “${search.text}”.",
                actionLabel = "Clear search", onAction = { search.clearText() },
            )
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.weight(1f).fadingEdges(grid).testTag("shelf"),
            state = grid,
            contentPadding = PaddingValues(start = side, top = 8.dp, end = 16.dp, bottom = 24.dp + bottom),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(manga, key = { it.manga.key() }) { saved ->
                ShelfCover(
                    saved,
                    download = active.firstOrNull { it.manga.isSame(saved.manga) },
                    selected = selected?.let { it.manga.isSame(saved.manga) },
                    onClick = { onOpen(saved) },
                    modifier = Modifier
                        .animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS))
                        .revealItem(reveal, saved.manga.key()),
                )
            }
        }
    }
}

/** [selected] null: a tap opens the manga. Otherwise it selects, and the detail owns the shared cover. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ShelfCover(saved: SavedManga, download: DownloadItem?, selected: Boolean?, onClick: () -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    Column(
        modifier
            .pressScale()
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier.selectable(selected, role = Role.Tab, onClick = onClick),
            )
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box {
            Cover(
                saved.manga.coverSource(saved),
                (if (selected == null) Modifier.sharedCover(saved.manga.toRef()) else Modifier).fillMaxWidth(),
                ring = selected == true,
            )
            // A flying cover is drawn above everything, so the strip waits until it has landed.
            val flying = LocalSharedTransitionScope.current?.isTransitionActive == true
            DownloadStrip(download.takeUnless { flying }, Modifier.align(Alignment.BottomCenter))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(saved.manga.title, color = colors.text, style = ShioriType.coverTitle)
            Text(chapterCount(saved.chapters.size), color = colors.textMuted, style = ShioriType.small)
        }
    }
}

@Composable
private fun DownloadStrip(item: DownloadItem?, modifier: Modifier) {
    val fade = Motion.spec<Float>(Motion.FADE_MS)
    // Keeps its last text while it slides away.
    val last = remember { mutableStateOf(item) }.apply { if (item != null) value = item }
    AnimatedVisibility(
        item != null,
        modifier,
        enter = fadeIn(fade) + slideInVertically(Motion.spec(Motion.FADE_MS)) { it / 2 },
        exit = fadeOut(fade) + slideOutVertically(Motion.spec(Motion.FADE_MS)) { it / 2 },
    ) { last.value?.let { StripBody(it) } }
}

@Composable
private fun StripBody(item: DownloadItem) {
    val colors = Shiori.colors
    val progress by animateFloatAsState(item.progress, Motion.spec(Motion.FADE_MS), label = "progress")
    Column(
        Modifier
            .padding(8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.overlay)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // "Downloading" does not fit on a narrow cover with large text.
        Text(
            item.stripText(short = largeText()),
            Modifier.semantics { contentDescription = item.stripText() },
            color = colors.text,
            style = ShioriType.nav.tabular(),
        )
        ProgressBar(progress)
    }
}

internal fun DownloadItem.stripText(short: Boolean = false): String {
    if (status != DownloadStatus.RUNNING) return waitingFor?.text() ?: "Queued"
    val count = "${minOf(chaptersDone + 1, chapterTotal)} of $chapterTotal"
    return if (short) count else "Downloading $count"
}
