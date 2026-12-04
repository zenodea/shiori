package shiori.android.ui.home

import shiori.android.nav.WhenSectionLeft
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import shiori.android.catalog.coverSource
import shiori.android.catalog.isSame
import shiori.android.catalog.toRef
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.TwoPane
import shiori.android.design.motion.Motion
import shiori.android.design.motion.pressScale
import shiori.android.design.parts.Cover
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.ProgressBar
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ScreenHeader
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.fadingEdges
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.di.AppContainer
import shiori.android.downloads.DownloadItem
import shiori.android.kept.LibraryEntry
import shiori.android.kept.ReadingPlace
import shiori.android.kept.libraryEntries
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.sharedCover
import shiori.android.shell.HeaderIcon
import shiori.android.shell.HeaderSettingsButton
import shiori.android.ui.browse.besideRail
import shiori.android.ui.manga.ConfirmDialog
import shiori.android.ui.manga.key
import shiori.android.ui.manga.largeText
import shiori.android.ui.shelf.countText
import shiori.android.ui.shelf.stripText
import shiori.app.library.DownloadStatus
import shiori.app.library.LibraryState
import shiori.core.Manga

private class Ongoing(val entry: LibraryEntry, val place: ReadingPlace)

/** Where reading goes on, and what is being downloaded. */
@Composable
fun HomeScreen(container: AppContainer, navigator: Navigator) {
    val kept by container.shelf.state.collectAsStateWithLifecycle()
    val library by container.downloads.library.collectAsStateWithLifecycle()
    val items by container.downloads.items.collectAsStateWithLifecycle()
    val entries = remember(kept, library, items) { libraryEntries(kept, library, items) }
    val ongoing = remember(kept, library) { ongoing(kept?.manga.orEmpty().filter { !it.done }.mapNotNull { each -> each.place?.let { each.manga.toManga() to it } }, library) }
    val fresh = remember(entries, kept) {
        val order = kept?.manga.orEmpty().map { it.manga.toManga().key() }
        entries.orEmpty().filter { it.place == null && !it.done }.sortedByDescending { order.indexOf(it.manga.key()) }.take(MAX_FRESH)
    }
    var forgetting by remember { mutableStateOf<Manga?>(null) }
    val layout = LocalWindowLayout.current
    val haptics = LocalHapticFeedback.current
    val read = { each: Ongoing -> navigator.open(Route.Reader(each.entry.manga.toRef(), each.place.chapterId, each.place.page)) }
    val open = { manga: Manga -> navigator.open(Route.Manga(manga.toRef())) }
    val forget = { manga: Manga ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        forgetting = manga
    }
    val active = items.firstOrNull { it.status == DownloadStatus.RUNNING } ?: items.firstOrNull { it.isActive }
    val more = items.count { it.isActive } - 1
    val hero = ongoing.firstOrNull()
    val rest = ongoing.drop(1)
    val scroll = rememberScrollState()
    val grid = rememberLazyGridState()
    WhenSectionLeft {
        scroll.scrollTo(0)
        grid.scrollToItem(0)
    }
    val header = @Composable { ScreenHeader("Home", Modifier.besideRail(), leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) }) }
    val download = @Composable { modifier: Modifier ->
        if (active != null) Downloading(active, more, library, { container.downloads.cancel(active.id) }, { navigator.select(Route.Activity) }, modifier)
    }
    val covers = @Composable { modifier: Modifier, minWidth: Dp, edges: PaddingValues ->
        Covers(grid, minWidth, edges, rest, fresh, download, read, forget, open, modifier)
    }
    Box(Modifier.fillMaxSize().testTag("home")) {
        when {
            entries == null -> header()
            hero == null && fresh.isEmpty() && active == null -> Column {
                header()
                EmptyState(
                    ShioriIcons.Book, "Nothing to read yet", "Find something in Browse. What you read and add shows up here.",
                    actionLabel = "Browse", onAction = { navigator.select(Route.Browse) },
                )
            }
            layout.twoPane && hero != null && (rest.isNotEmpty() || fresh.isNotEmpty() || active != null) -> TwoPane(
                first = {
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars)) {
                        header()
                        HeroPane(hero, { read(hero) }, { open(hero.entry.manga) }, { forget(hero.entry.manga) }, Modifier.weight(1f).padding(start = 4.dp, end = 8.dp, bottom = 12.dp))
                    }
                },
                second = {
                    Box(
                        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(start = 8.dp, top = 12.dp, end = 12.dp, bottom = 12.dp).surface(Radius.pane),
                    ) { covers(Modifier, 104.dp, PaddingValues(16.dp)) }
                },
            )
            // Nothing may lie across a half-opened hinge; without a card there is only the grid, which rows can leave free.
            layout.twoPane && hero == null && layout.hinge?.isSeparating != true -> Column {
                header()
                covers(Modifier.weight(1f), 132.dp, PaddingValues(start = 4.dp, top = 8.dp, end = 20.dp, bottom = 24.dp))
            }
            else -> Column {
                header()
                val side = if (layout.useRail) 4.dp else 20.dp
                Column(
                    Modifier.weight(1f).fillMaxWidth().fadingEdges(scroll).verticalScroll(scroll)
                        .windowInsetsPadding(WindowInsets.navigationBars).padding(top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    if (hero != null) Continue(hero, 124.dp, { read(hero) }, { open(hero.entry.manga) }, { forget(hero.entry.manga) }, Modifier.padding(start = side, end = 20.dp))
                    download(Modifier.padding(start = side, end = 20.dp))
                    if (rest.isNotEmpty()) Strip("Ongoing", rest, { it.entry.manga.key() }, side) { OngoingCover(it, { read(it) }, { forget(it.entry.manga) }, Modifier.width(128.dp)) }
                    if (fresh.isNotEmpty()) Strip("Not started yet", fresh, { it.manga.key() }, side) { FreshCover(it, { open(it.manga) }, Modifier.width(128.dp)) }
                }
            }
        }
    }
    forgetting?.let { manga ->
        ConfirmDialog(
            title = "Remove from Home?",
            message = "Shiori forgets where you were in ${manga.title}. Your library and downloads stay.",
            confirm = "Remove",
            onConfirm = {
                forgetting = null
                container.shelf.forget(manga.toRef())
            },
            onDismiss = { forgetting = null },
        )
    }
}

private const val MAX_FRESH = 12

/** What is being read, the latest first. */
private fun ongoing(read: List<Pair<Manga, ReadingPlace>>, library: LibraryState): List<Ongoing> =
    read.filter { (_, place) -> !place.finished }.sortedByDescending { (_, place) -> place.at }.map { (manga, place) ->
        val saved = library.manga.firstOrNull { it.manga.isSame(manga) }
        Ongoing(LibraryEntry(saved?.manga ?: manga, saved, null, null, place), place)
    }

/** The whole pane for what is being read: as much cover as fits. */
@Composable
private fun HeroPane(item: Ongoing, onRead: () -> Unit, onOpen: () -> Unit, onForget: () -> Unit, modifier: Modifier) {
    val large = largeText()
    BoxWithConstraints(modifier.fillMaxSize()) {
        if (large || maxHeight < 440.dp) {
            val scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) { Continue(item, 124.dp, onRead, onOpen, onForget, Modifier) }
            return@BoxWithConstraints
        }
        val manga = item.entry.manga
        Column(
            Modifier
                .pressScale(0.99f)
                .fillMaxSize()
                .surface(Radius.pane)
                .combinedClickable(role = Role.Button, onClickLabel = "open", onLongClickLabel = "remove from Home", onLongClick = onForget, onClick = onOpen)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Cover(manga.coverSource(item.entry.saved), Modifier.sharedCover(manga.toRef()).width(minOf(maxWidth, maxHeight * 5 / 7)), RoundedCornerShape(18.dp))
            }
            Words(item, onRead, Modifier.fillMaxWidth(), ShioriType.screenTitle, titleLines = 2, oneLine = true)
        }
    }
}

@Composable
private fun Words(item: Ongoing, onRead: () -> Unit, modifier: Modifier, title: TextStyle, titleLines: Int, oneLine: Boolean) {
    val colors = Shiori.colors
    val progress by animateFloatAsState(item.place.fraction, Motion.spec(Motion.PANEL_MS), label = "progress")
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(item.entry.manga.title, color = colors.text, style = title, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
        if (oneLine) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                Text(item.place.chapterText, Modifier.weight(1f), color = colors.textMuted, style = ShioriType.body.tabular(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.place.pageText, color = colors.textMuted, style = ShioriType.body.tabular())
            }
        } else {
            Text(item.place.chapterText, color = colors.textMuted, style = ShioriType.meta.tabular(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.place.pageText, color = colors.textMuted, style = ShioriType.meta.tabular())
        }
        ProgressBar(progress, Modifier.padding(top = 2.dp, bottom = 6.dp))
        PrimaryButton("Continue", onRead, Modifier.fillMaxWidth(), ShioriIcons.Book)
    }
}

/** Everything but the card, as a grid. */
@Composable
private fun Covers(
    grid: LazyGridState,
    minWidth: Dp,
    edges: PaddingValues,
    ongoing: List<Ongoing>,
    fresh: List<LibraryEntry>,
    download: @Composable (Modifier) -> Unit,
    onRead: (Ongoing) -> Unit,
    onForget: (Manga) -> Unit,
    onOpen: (Manga) -> Unit,
    modifier: Modifier,
) {
    val whole: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    val moves = @Composable { scope: LazyGridItemScope ->
        with(scope) { Modifier.animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS)) }
    }
    LazyVerticalGrid(
        GridCells.Adaptive(if (largeText()) maxOf(minWidth, 150.dp) else minWidth), modifier.fillMaxSize().fadingEdges(grid), grid, edges,
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "download", span = whole) { download(Modifier) }
        if (ongoing.isNotEmpty()) {
            item(key = "ongoing", span = whole) { Title("Ongoing") }
            items(ongoing, key = { "o" + it.entry.manga.key() }) { OngoingCover(it, { onRead(it) }, { onForget(it.entry.manga) }, moves(this)) }
        }
        if (fresh.isNotEmpty()) {
            item(key = "fresh", span = whole) { Title("Not started yet", Modifier.padding(top = if (ongoing.isEmpty()) 0.dp else 8.dp)) }
            items(fresh, key = { "f" + it.manga.key() }) { FreshCover(it, { onOpen(it.manga) }, moves(this)) }
        }
    }
}

/** The card that leads back to the page. */
@Composable
private fun Continue(item: Ongoing, coverWidth: Dp, onRead: () -> Unit, onOpen: () -> Unit, onForget: () -> Unit, modifier: Modifier) {
    val manga = item.entry.manga
    val card = modifier
        .pressScale(0.985f)
        .fillMaxWidth()
        .surface(Radius.card)
        .combinedClickable(role = Role.Button, onClickLabel = "open", onLongClickLabel = "remove from Home", onLongClick = onForget, onClick = onOpen)
        .padding(16.dp)
    val cover = @Composable { Cover(manga.coverSource(item.entry.saved), Modifier.sharedCover(manga.toRef()).width(coverWidth), RoundedCornerShape(14.dp)) }
    if (largeText()) {
        Column(card, Arrangement.spacedBy(14.dp)) {
            cover()
            Words(item, onRead, Modifier.fillMaxWidth(), ShioriType.screenTitle, titleLines = 3, oneLine = false)
        }
    } else {
        Row(card, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            cover()
            Words(item, onRead, Modifier.weight(1f), ShioriType.screenTitle, titleLines = 3, oneLine = false)
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, color = Shiori.colors.text, style = ShioriType.paneTitle)

/** The running download; leads to all of them. */
@Composable
private fun Downloading(item: DownloadItem, more: Int, library: LibraryState, onCancel: () -> Unit, onAll: () -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    val progress by animateFloatAsState(item.progress, Motion.spec(Motion.FADE_MS), label = "progress")
    val saved = remember(library, item.manga) { library.manga.firstOrNull { it.manga.isSame(item.manga) } }
    Row(
        modifier.pressScale(0.985f).fillMaxWidth().surface(Radius.card, Shiori.colors.raised)
            .clickable(role = Role.Button, onClickLabel = "see all downloads", onClick = onAll)
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Cover(item.manga.coverSource(saved), Modifier.width(44.dp), Radius.tile)
        Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
            Text(item.manga.title, color = colors.text, style = ShioriType.row, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (more > 0) "${item.stripText()}, $more more after it" else item.stripText(), color = colors.textMuted, style = ShioriType.meta.tabular())
            ProgressBar(progress)
        }
        ShioriIconButton(ShioriIcons.Close, "Cancel ${item.manga.title}", onCancel, tint = colors.textMuted, iconSize = 20.dp)
    }
}

@Composable
private fun <T> Strip(title: String, items: List<T>, key: (T) -> Any, side: Dp, cover: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(title, Modifier.padding(horizontal = side))
        val state = rememberLazyListState()
        // What was read last comes first, and is not left outside.
        val first = items.first().let(key)
        LaunchedEffect(first) { state.scrollToItem(0) }
        WhenSectionLeft { state.scrollToItem(0) }
        LazyRow(state = state, contentPadding = PaddingValues(start = side, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items, key = key) { item ->
                Box(Modifier.animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS))) { cover(item) }
            }
        }
    }
}

@Composable
private fun OngoingCover(item: Ongoing, onRead: () -> Unit, onForget: () -> Unit, modifier: Modifier) {
    val progress by animateFloatAsState(item.place.fraction, Motion.spec(Motion.PANEL_MS), label = "progress")
    Column(
        modifier.pressScale().clip(RoundedCornerShape(14.dp))
            .combinedClickable(role = Role.Button, onClickLabel = "continue", onLongClickLabel = "remove from Home", onLongClick = onForget, onClick = onRead)
            .padding(bottom = 4.dp),
        Arrangement.spacedBy(9.dp),
    ) {
        Cover(item.entry.manga.coverSource(item.entry.saved), Modifier.fillMaxWidth())
        ProgressBar(progress)
        Names(item.entry.manga.title, item.place.chapterText)
    }
}

@Composable
private fun FreshCover(entry: LibraryEntry, onOpen: () -> Unit, modifier: Modifier) {
    Column(
        modifier.pressScale().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = "open", onClick = onOpen).padding(bottom = 4.dp),
        Arrangement.spacedBy(9.dp),
    ) {
        Cover(entry.manga.coverSource(entry.saved), Modifier.sharedCover(entry.manga.toRef()).fillMaxWidth())
        Names(entry.manga.title, entry.countText())
    }
}

@Composable
private fun Names(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = Shiori.colors.text, style = ShioriType.coverTitle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail.isNotEmpty()) Text(detail, color = Shiori.colors.textMuted, style = ShioriType.small.tabular(), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
