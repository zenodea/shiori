package shiori.android.ui.shelf

import shiori.android.design.parts.TextAction
import shiori.android.design.parts.DoneFlower
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.animation.slideInVertically
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.GridItemSpan
import kotlinx.coroutines.launch
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import shiori.android.ui.manga.largeText
import shiori.android.nav.WhenSectionLeft
import kotlinx.coroutines.flow.drop
import androidx.compose.runtime.snapshotFlow
import shiori.android.ui.manga.onDevice
import shiori.android.catalog.readingOrder
import shiori.android.kept.libraryEntries
import shiori.android.kept.LibraryEntry
import shiori.android.design.parts.surface
import shiori.android.design.parts.Radius
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.scaleIn
import shiori.android.design.motion.pressScale
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import shiori.android.ui.manga.metaLine
import shiori.android.ui.manga.stateChange
import shiori.android.ui.manga.text
import shiori.android.ui.manga.thisDevice
import shiori.app.library.DownloadStatus

internal enum class LibraryFilter(val label: String) {
    ALL("All"), DOWNLOADED("Downloaded"), NOT_DOWNLOADED("Not downloaded");

    fun takes(entry: LibraryEntry): Boolean = when (this) {
        ALL -> true
        DOWNLOADED -> entry.savedCount > 0
        NOT_DOWNLOADED -> entry.savedCount == 0
    }
}

/** The user's manga, downloaded or not. On wide windows the selected one is shown beside the covers. */
@Composable
fun ShelfScreen(container: AppContainer, navigator: Navigator) {
    val library by container.downloads.library.collectAsStateWithLifecycle()
    val items by container.downloads.items.collectAsStateWithLifecycle()
    val kept by container.shelf.state.collectAsStateWithLifecycle()
    val sources by container.sources.installedSources.collectAsStateWithLifecycle()
    val model = viewModel { ShelfViewModel(container.catalog) }
    val listed by model.listed.collectAsStateWithLifecycle()
    val returns by container.networkReturns.collectAsStateWithLifecycle()
    val search = rememberTextFieldState()
    val grid = rememberLazyGridState()
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    val known = remember(kept, library, items) { libraryEntries(kept, library, items) }
    val entries = known.orEmpty()
    val twoPane = LocalWindowLayout.current.twoPane && entries.isNotEmpty()
    var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = entries.firstOrNull { it.manga.key() == selectedKey } ?: entries.firstOrNull { !it.done } ?: entries.firstOrNull()
    val shown by rememberUpdatedState(entries)
    // Stays in its place until its flower has bloomed.
    var blooming by remember { mutableStateOf(emptySet<String>()) }
    var undo by remember { mutableStateOf<LibraryEntry?>(null) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val matches by remember { derivedStateOf { shown.filter { filter.takes(it) }.matching(search.text.toString()) } }
    val found by remember { derivedStateOf { matches.filter { !it.done || it.manga.key() in blooming } } }
    val finished by remember { derivedStateOf { matches.filter { it.done && it.manga.key() !in blooming } } }
    val finish = { entry: LibraryEntry, done: Boolean ->
        val key = entry.manga.key()
        haptics.performHapticFeedback(if (done) HapticFeedbackType.Confirm else HapticFeedbackType.ToggleOff)
        undo = entry.takeIf { done }
        if (done) blooming += key
        container.shelf.done(entry.manga.toRef(), done)
        if (done) scope.launch {
            delay(BLOOM_MS)
            blooming -= key
            delay(UNDO_MS)
            if (undo?.manga?.key() == key) undo = null
        }
    }
    // Everything below is remembered outside the panes, so folding does not lose it.
    val reveal = rememberStaggeredReveal("shelf", ready = entries.isNotEmpty())
    val details = rememberSaveableStateHolder()

    if (twoPane && selected != null) LaunchedEffect(selected.manga.key(), returns) { model.need(selected.manga, returns) }
    WhenSectionLeft { grid.scrollToItem(0) }
    // Another choice starts at its top.
    LaunchedEffect(grid) { snapshotFlow { search.text.toString() to filter }.drop(1).collect { grid.requestScrollToItem(0) } }
    // A check mark needs to know how many chapters there are. The selected one has been asked for.
    val uncounted = entries.filter { it.total == null && !(twoPane && it.manga == selected?.manga) }.map { it.manga }
    LaunchedEffect(uncounted.map { it.key() }, returns) {
        container.covers.awaitIdle()
        model.needAll(uncounted, returns)
    }
    LaunchedEffect(listed, entries) {
        entries.forEach { entry ->
            val source = listed[entry.manga.key()] ?: return@forEach
            val total = readingOrder(source, entry.saved?.chapters.orEmpty().map { it.chapter }).size
            if (total != entry.total) container.shelf.counted(entry.manga.toRef(), total)
        }
    }

    val shelf = @Composable {
        Box { Column(Modifier.fillMaxSize()) {
            // Beside the rail, the title lines up with the search field.
            ScreenHeader("Library", if (twoPane) Modifier.offset(x = (-16).dp) else Modifier, leading = { HeaderIcon() }, actions = { HeaderSettingsButton(navigator) })
            when {
                known == null -> Unit
                entries.isEmpty() -> EmptyState(
                    ShioriIcons.Shelf, "Your library is empty", "Find something in Browse and add it, or download a chapter.",
                    actionLabel = "Browse", onAction = { navigator.select(Route.Browse) },
                )
                else -> Covers(
                    found, finished, showDone || search.text.isNotBlank(), { showDone = !showDone }, finish, search, filter, { filter = it }, grid, reveal,
                    selected = selected.takeIf { twoPane },
                    onOpen = { if (twoPane) selectedKey = it.manga.key() else navigator.open(Route.Manga(it.manga.toRef())) },
                )
            }
        }
            UndoNote(undo != null, Modifier.align(Alignment.BottomCenter)) { undo?.let { finish(it, false) } }
        }
    }
    if (!twoPane || selected == null) {
        shelf()
        return
    }
    // A manga that is picked again starts at its top too.
    var before by remember { mutableStateOf(selected.manga.key()) }
    LaunchedEffect(selected.manga.key()) {
        if (before != selected.manga.key()) {
            delay(Motion.FADE_MS.toLong())
            details.removeState(before)
        }
        before = selected.manga.key()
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
            ) { entry ->
                val ref = entry.manga.toRef()
                val source = listed[entry.manga.key()]
                details.SaveableStateProvider(entry.manga.key()) {
                    ShelfDetail(
                        entry,
                        meta = metaLine(entry.manga, sources),
                        listed = source,
                        onRead = { chapterId ->
                            val from = entry.place?.resume(source?.let { readingOrder(it, entry.saved?.chapters.orEmpty().map { saved -> saved.chapter }) }, complete = source != null)
                            navigator.open(
                                when {
                                    from != null && chapterId == null -> Route.Reader(ref, from.chapterId, from.page)
                                    from != null && chapterId == from.chapterId -> Route.Reader(ref, chapterId, from.page)
                                    else -> Route.Reader(ref, chapterId)
                                },
                            )
                        },
                        onOpen = { navigator.open(Route.Manga(ref)) },
                        onDone = { finish(entry, it) },
                    )
                }
            }
        },
    )
}

internal fun List<LibraryEntry>.matching(query: String): List<LibraryEntry> {
    val text = query.trim()
    if (text.isEmpty()) return this
    return filter { it.manga.title.contains(text, ignoreCase = true) || it.manga.author?.contains(text, ignoreCase = true) == true }
}

@Composable
private fun Covers(
    manga: List<LibraryEntry>,
    finished: List<LibraryEntry>,
    showDone: Boolean,
    onShowDone: () -> Unit,
    onDone: (LibraryEntry, Boolean) -> Unit,
    search: TextFieldState,
    filter: LibraryFilter,
    onFilter: (LibraryFilter) -> Unit,
    grid: LazyGridState,
    reveal: StaggeredReveal,
    selected: LibraryEntry?,
    onOpen: (LibraryEntry) -> Unit,
) {
    RevealViewport(reveal, grid)
    val side = if (selected == null) 16.dp else 4.dp
    // The bar takes the inset itself; beside the rail the grid reaches the bottom of the window.
    val bottom = if (LocalWindowLayout.current.useRail) WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() else 0.dp
    Column(Modifier.fillMaxSize()) {
        SearchField(search, "Search your library", Modifier.padding(start = side, end = 16.dp, bottom = 10.dp))
        Filters(filter, onFilter, side)
        if (manga.isEmpty() && finished.isEmpty()) {
            if (search.text.isBlank()) {
                EmptyState(
                    ShioriIcons.Shelf, if (filter == LibraryFilter.DOWNLOADED) "Nothing downloaded yet" else "Everything is downloaded",
                    if (filter == LibraryFilter.DOWNLOADED) "Open a manga and download a chapter." else "Every manga here has chapters on ${thisDevice()}.",
                    actionLabel = "Show all", onAction = { onFilter(LibraryFilter.ALL) },
                )
            } else {
                EmptyState(
                    ShioriIcons.Search, "No match", "No manga here matches “${search.text}”.",
                    actionLabel = "Clear search", onAction = { search.clearText() },
                )
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (selected == null || largeText()) 150.dp else 112.dp),
            modifier = Modifier.weight(1f).fadingEdges(grid).testTag("shelf"),
            state = grid,
            contentPadding = PaddingValues(start = side, top = 8.dp, end = 16.dp, bottom = 24.dp + bottom),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            val cover: @Composable LazyGridItemScope.(LibraryEntry) -> Unit = { entry ->
                ShelfCover(
                    entry,
                    selected = selected?.let { it.manga.isSame(entry.manga) },
                    onClick = { onOpen(entry) },
                    onDone = { onDone(entry, !entry.done) },
                    modifier = Modifier
                        .animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS))
                        .revealItem(reveal, entry.manga.key()),
                )
            }
            items(manga, key = { it.manga.key() }) { cover(it) }
            if (finished.isNotEmpty()) {
                item(key = "finished", span = { GridItemSpan(maxLineSpan) }) {
                    FinishedHeader(finished.size, showDone, onShowDone, Modifier.animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS)))
                }
                if (showDone) items(finished, key = { it.manga.key() }) { cover(it) }
            }
        }
    }
}

@Composable
private fun Filters(selected: LibraryFilter, onSelect: (LibraryFilter) -> Unit, side: Dp) {
    val colors = Shiori.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = side, end = 16.dp, bottom = 8.dp).selectableGroup(),
        Arrangement.spacedBy(8.dp),
    ) {
        LibraryFilter.entries.forEach { filter ->
            val on = filter == selected
            val fill by animateColorAsState(if (on) colors.accent else colors.surface, Motion.spec(Motion.THUMB_MS), label = "chip")
            val words by animateColorAsState(if (on) colors.onAccent else colors.text, Motion.spec(Motion.THUMB_MS), label = "chip text")
            Box(
                Modifier
                    .pressScale(0.96f)
                    .surface(Radius.row, fill, if (on) colors.accent else colors.surfaceBorder, elevation = 2.dp)
                    .selectable(on, role = Role.RadioButton) { onSelect(filter) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text(filter.label, color = words, style = ShioriType.control, maxLines = 1) }
        }
    }
}

/** [selected] null: a tap opens the manga. Otherwise it selects, and the detail owns the shared cover. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ShelfCover(entry: LibraryEntry, selected: Boolean?, onClick: () -> Unit, onDone: () -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    Column(
        modifier
            .pressScale()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                role = if (selected == null) Role.Button else Role.Tab,
                onLongClickLabel = if (entry.done) "mark as not finished" else "mark as finished",
                onLongClick = onDone,
                onClick = onClick,
            )
            .semantics { if (selected != null) this.selected = selected }
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box {
            Cover(
                entry.manga.coverSource(entry.saved),
                (if (selected == null) Modifier.sharedCover(entry.manga.toRef()) else Modifier).fillMaxWidth(),
                ring = selected == true,
            )
            // A flying cover is drawn above everything, so the mark waits until it has landed.
            val flying = LocalSharedTransitionScope.current?.isTransitionActive == true
            DoneFlower(entry.done && !flying, Modifier.align(Alignment.BottomStart).padding(6.dp))
            SavedMark(entry, hidden = flying, Modifier.align(Alignment.TopEnd).padding(8.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(entry.manga.title, color = colors.text, style = ShioriType.coverTitle)
            val count = entry.countText()
            if (count.isNotEmpty()) Text(count, color = colors.textMuted, style = ShioriType.small)
        }
    }
}

private const val BLOOM_MS = 1_200L
private const val UNDO_MS = 4_000L

@Composable
private fun FinishedHeader(count: Int, open: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.spec(Motion.FADE_MS), label = "arrow")
    Row(
        modifier
            .pressScale(0.985f)
            .fillMaxWidth()
            .surface(Radius.card)
            .clickable(role = Role.Button, onClickLabel = if (open) "hide" else "show", onClick = onClick)
            .semantics(mergeDescendants = true) { stateDescription = if (open) "Shown" else "Hidden" }
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        DoneFlower(true, Modifier.clearAndSetSemantics {}, 32.dp)
        Text("Finished", Modifier.weight(1f), color = Shiori.colors.text, style = ShioriType.row)
        Text("$count", color = Shiori.colors.textMuted, style = ShioriType.meta)
        Icon(ShioriIcons.Down, null, Modifier.size(18.dp).graphicsLayer { rotationZ = turn }, tint = Shiori.colors.accentText)
    }
}

@Composable
private fun UndoNote(shown: Boolean, modifier: Modifier, onUndo: () -> Unit) {
    AnimatedVisibility(
        shown, modifier,
        enter = fadeIn(Motion.spec(Motion.FADE_MS)) + slideInVertically(Motion.spec(Motion.PANEL_MS)) { it / 2 },
        exit = fadeOut(Motion.spec(Motion.FADE_MS)),
    ) {
        Row(
            Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp).surface(RoundedCornerShape(28.dp), Shiori.colors.raised).padding(start = 18.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Moved to Finished", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = Shiori.colors.text, style = ShioriType.label)
            TextAction("Undo", onUndo)
        }
    }
}

/** "42 chapters"; what the device has while the source has not said; empty when nothing is known. */
internal fun LibraryEntry.countText(): String = when {
    total != null -> chapterCount(total)
    savedCount > 0 -> chapterCount(savedCount)
    else -> ""
}

private enum class Mark { NONE, PART, ALL, ACTIVE }

/** On a cover's corner: all saved, how many, or that chapters are being saved. Nothing when none are. */
@Composable
private fun SavedMark(entry: LibraryEntry, hidden: Boolean, modifier: Modifier) {
    val device = thisDevice()
    val mark = when {
        hidden -> Mark.NONE
        entry.download != null -> Mark.ACTIVE
        entry.allSaved -> Mark.ALL
        entry.savedCount > 0 -> Mark.PART
        else -> Mark.NONE
    }
    // Keeps what it said while it goes away.
    val last = remember { mutableStateOf(mark to entry) }.apply { if (mark != Mark.NONE) value = mark to entry }
    AnimatedVisibility(
        mark != Mark.NONE, modifier,
        enter = fadeIn(Motion.spec(Motion.FADE_MS)) + scaleIn(Motion.spec(Motion.FADE_MS), initialScale = 0.6f),
        exit = fadeOut(Motion.spec(Motion.TAB_MS)),
    ) {
        val (shown, of) = last.value
        val colors = Shiori.colors
        val part = when (shown) {
            Mark.ACTIVE -> of.download?.progress ?: 0f
            // Without a total there is no part to show.
            Mark.PART -> of.total?.let { of.savedCount / it.toFloat() } ?: 0f
            else -> 0f
        }
        val ring by animateFloatAsState(part, Motion.spec(Motion.FADE_MS), label = "ring")
        val spoken = when (shown) {
            Mark.ACTIVE -> of.download?.stripText().orEmpty()
            Mark.ALL -> "All on $device"
            else -> onDevice(of.savedCount, of.total)
        }
        val (fill, line) = if (shown == Mark.ACTIVE) colors.accent to colors.accent else colors.accentText to colors.accentText
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(if (shown == Mark.ALL) colors.accent else colors.overlay)
                .drawBehind {
                    if (shown == Mark.ALL) return@drawBehind
                    val width = 3.dp.toPx()
                    val inset = width / 2 + 1.5.dp.toPx()
                    val stroke = Stroke(width, cap = StrokeCap.Round)
                    val size = Size(size.width - 2 * inset, size.height - 2 * inset)
                    drawArc(fill.copy(alpha = 0.25f), 0f, 360f, false, Offset(inset, inset), size, style = stroke)
                    drawArc(line, -90f, 360f * ring, false, Offset(inset, inset), size, style = stroke)
                }
                .clearAndSetSemantics { contentDescription = spoken },
            contentAlignment = Alignment.Center,
        ) {
            when (shown) {
                Mark.ALL -> Icon(ShioriIcons.Check, null, Modifier.size(18.dp), tint = colors.onAccent)
                Mark.ACTIVE -> Icon(ShioriIcons.Download, null, Modifier.size(15.dp), tint = colors.text)
                // It stays inside its ring with any text size; the screen of the manga says the same.
                else -> Text(
                    if (of.savedCount > 999) "1k" else "${of.savedCount}",
                    color = colors.text,
                    style = ShioriType.badge.copy(fontSize = with(LocalDensity.current) { 11.dp.toSp() }),
                )
            }
        }
    }
}

internal fun DownloadItem.stripText(): String {
    if (status != DownloadStatus.RUNNING) return waitingFor?.text() ?: "Queued"
    return "Downloading ${minOf(chaptersDone + 1, chapterTotal)} of $chapterTotal"
}
