package shiori.android.ui.home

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
import shiori.android.design.parts.TextAction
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
    val ongoing = remember(kept, library) { ongoing(kept?.manga.orEmpty().mapNotNull { each -> each.place?.let { each.manga.toManga() to it } }, library) }
    val fresh = remember(entries, kept) {
        val order = kept?.manga.orEmpty().map { it.manga.toManga().key() }
        entries.orEmpty().filter { it.place == null }.sortedByDescending { order.indexOf(it.manga.key()) }.take(MAX_FRESH)
    }
    var forgetting by remember { mutableStateOf<Manga?>(null) }
    val layout = LocalWindowLayout.current
    val rail = layout.useRail
    val haptics = LocalHapticFeedback.current
    val read = { each: Ongoing -> navigator.open(Route.Reader(each.entry.manga.toRef(), each.place.chapterId, each.place.page)) }
    val open = { manga: Manga -> navigator.open(Route.Manga(manga.toRef())) }
    val forget = { manga: Manga ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        forgetting = manga
    }
    val side = if (rail) 4.dp else 20.dp
    val hero = ongoing.firstOrNull()
    val heroCard = @Composable { modifier: Modifier ->
        if (hero != null) Continue(hero, if (layout.twoPane) 150.dp else 124.dp, { read(hero) }, { open(hero.entry.manga) }, { forget(hero.entry.manga) }, modifier)
    }
    val downloads = @Composable { modifier: Modifier ->
        if (items.isNotEmpty()) Downloads(items, library, { container.downloads.cancel(it) }, { navigator.open(Route.Activity) }, modifier)
    }
    val rows = @Composable { start: Dp ->
        if (ongoing.size > 1) Shelf("Ongoing", ongoing.drop(1), { it.entry.manga.key() }, start) { OngoingCover(it, { read(it) }, { forget(it.entry.manga) }) }
        if (fresh.isNotEmpty()) Shelf("Not started yet", fresh, { it.manga.key() }, start) { FreshCover(it) { open(it.manga) } }
    }
    Column(Modifier.fillMaxSize().testTag("home")) {
        ScreenHeader("Home", Modifier.besideRail(), leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })
        when {
            entries == null -> Unit
            hero == null && fresh.isEmpty() && items.isEmpty() -> EmptyState(
                ShioriIcons.Book, "Nothing to read yet", "Find something in Browse. What you read and download shows up here.",
                actionLabel = "Browse", onAction = { navigator.select(Route.Browse) },
            )
            // Nothing may lie across a half-opened hinge.
            layout.twoPane && layout.hinge?.isSeparating == true -> TwoPane(
                first = {
                    Scrolling {
                        heroCard(Modifier.padding(start = side, end = 16.dp))
                        downloads(Modifier.padding(start = side, end = 16.dp))
                    }
                },
                second = { Scrolling { rows(16.dp) } },
                modifier = Modifier.weight(1f),
            )
            else -> Scrolling(Modifier.weight(1f)) {
                if (layout.twoPane && hero != null && items.isNotEmpty()) {
                    Row(Modifier.padding(start = side, end = 20.dp), Arrangement.spacedBy(16.dp)) {
                        heroCard(Modifier.weight(1.4f))
                        downloads(Modifier.weight(1f))
                    }
                } else {
                    heroCard(Modifier.padding(start = side, end = 20.dp))
                    downloads(Modifier.padding(start = side, end = 20.dp))
                }
                rows(side)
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

@Composable
private fun Scrolling(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    Column(
        modifier.fillMaxSize().fadingEdges(scroll).verticalScroll(scroll)
            .windowInsetsPadding(WindowInsets.navigationBars).padding(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) { content() }
}

/** The card that leads back to the page. */
@Composable
private fun Continue(item: Ongoing, coverWidth: Dp, onRead: () -> Unit, onOpen: () -> Unit, onForget: () -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    val manga = item.entry.manga
    val progress by animateFloatAsState(item.place.fraction, Motion.spec(Motion.PANEL_MS), label = "progress")
    val words = @Composable { around: Modifier ->
        Column(around, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(manga.title, color = colors.text, style = ShioriType.screenTitle, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(item.place.chapterText, color = colors.textMuted, style = ShioriType.meta.tabular(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.place.pageText, color = colors.textMuted, style = ShioriType.meta.tabular())
            ProgressBar(progress, Modifier.padding(top = 2.dp, bottom = 6.dp))
            PrimaryButton("Continue", onRead, Modifier.fillMaxWidth(), ShioriIcons.Book)
        }
    }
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
            words(Modifier.fillMaxWidth())
        }
    } else {
        Row(card, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            cover()
            words(Modifier.weight(1f))
        }
    }
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, color = Shiori.colors.text, style = ShioriType.paneTitle)

/** The running download, and how many others there are. */
@Composable
private fun Downloads(items: List<DownloadItem>, library: LibraryState, onCancel: (String) -> Unit, onAll: () -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    val current = items.firstOrNull { it.status == DownloadStatus.RUNNING } ?: items.firstOrNull { it.status == DownloadStatus.QUEUED }
    val others = summary(items, current)
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title("Downloads", Modifier.weight(1f))
            TextAction("See all", onAll)
        }
        Column(Modifier.pressScale(0.985f).fillMaxWidth().surface(Radius.card).clickable(role = Role.Button, onClickLabel = "see all", onClick = onAll)) {
            if (current != null) {
                val progress by animateFloatAsState(current.progress, Motion.spec(Motion.FADE_MS), label = "progress")
                val saved = remember(library, current.manga) { library.manga.firstOrNull { it.manga.isSame(current.manga) } }
                Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Cover(current.manga.coverSource(saved), Modifier.width(44.dp), Radius.tile)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                        Text(current.manga.title, color = colors.text, style = ShioriType.row, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(current.stripText(), color = colors.textMuted, style = ShioriType.meta.tabular())
                        ProgressBar(progress)
                    }
                    ShioriIconButton(ShioriIcons.Close, "Cancel ${current.manga.title}", { onCancel(current.id) }, tint = colors.textMuted, iconSize = 20.dp)
                }
            }
            if (others.isNotEmpty()) {
                Text(others, Modifier.padding(start = 14.dp, end = 14.dp, top = if (current == null) 16.dp else 0.dp, bottom = 14.dp), color = colors.textMuted, style = ShioriType.meta)
            }
        }
    }
}

/** "2 more waiting, 1 not finished" */
internal fun summary(items: List<DownloadItem>, current: DownloadItem?): String {
    val waiting = items.count { it.isActive && it !== current }
    val failed = items.count { it.status == DownloadStatus.FAILED }
    val done = items.count { it.status == DownloadStatus.COMPLETE }
    return listOfNotNull(
        "$waiting more to come".takeIf { waiting > 0 }, "$failed not finished".takeIf { failed > 0 }, "$done finished".takeIf { done > 0 },
        "Cancelled".takeIf { current == null && failed == 0 && done == 0 },
    ).joinToString(", ")
}

@Composable
private fun <T> Shelf(title: String, items: List<T>, key: (T) -> Any, side: Dp, cover: @Composable (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Title(title, Modifier.padding(horizontal = side))
        LazyRow(contentPadding = PaddingValues(start = side, end = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(items, key = key) { item ->
                Box(Modifier.animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS))) { cover(item) }
            }
        }
    }
}

@Composable
private fun OngoingCover(item: Ongoing, onRead: () -> Unit, onForget: () -> Unit) {
    val progress by animateFloatAsState(item.place.fraction, Motion.spec(Motion.PANEL_MS), label = "progress")
    Column(
        Modifier.pressScale().width(128.dp).clip(RoundedCornerShape(14.dp))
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
private fun FreshCover(entry: LibraryEntry, onOpen: () -> Unit) {
    Column(
        Modifier.pressScale().width(128.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = "open", onClick = onOpen).padding(bottom = 4.dp),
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
