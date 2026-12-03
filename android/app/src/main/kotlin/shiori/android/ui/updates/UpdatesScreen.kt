package shiori.android.ui.updates

import android.text.format.DateUtils
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import shiori.android.catalog.coverSource
import shiori.android.catalog.isSame
import shiori.android.catalog.numberText
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.motion.pressScale
import shiori.android.design.parts.Cover
import shiori.android.design.parts.EmptyState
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
import shiori.android.kept.Check
import shiori.android.kept.NewChapter
import shiori.android.nav.LocalSectionShown
import shiori.android.nav.Navigator
import shiori.android.nav.Route
import shiori.android.nav.WhenSectionLeft
import shiori.android.reader.ChapterState
import shiori.android.readerhost.ChapterStates
import shiori.android.shell.HeaderIcon
import shiori.android.shell.HeaderSettingsButton
import shiori.android.ui.browse.ColumnGap
import shiori.android.ui.browse.FoldedCells
import shiori.android.ui.browse.besideRail
import shiori.android.ui.browse.foldX
import shiori.android.ui.manga.ChapterStateButton
import shiori.android.ui.manga.largeText
import shiori.android.ui.manga.stateChange
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** New chapters of the manga in the library, the newest first. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatesScreen(container: AppContainer, navigator: Navigator) {
    val updates = container.updates
    val state by updates.state.collectAsStateWithLifecycle()
    val check by updates.check.collectAsStateWithLifecycle()
    val kept by container.shelf.state.collectAsStateWithLifecycle()
    val library by container.downloads.library.collectAsStateWithLifecycle()
    val items by container.downloads.items.collectAsStateWithLifecycle()
    val found = remember(state, kept) { state?.inLibrary(kept).orEmpty() }
    val days = remember(found) { found.groupBy { day(it.foundAt) }.entries.sortedByDescending { it.key } }
    val grid = rememberLazyGridState()
    val shown = LocalSectionShown.current
    // What was new stays marked until another section is opened.
    var looked by remember { mutableStateOf(false) }
    LaunchedEffect(shown()) {
        if (shown()) {
            looked = true
            updates.checkIfDue()
        } else if (looked) updates.seenAll()
    }
    WhenSectionLeft { grid.scrollToItem(0) }
    val columns = LocalWindowLayout.current.twoPane && LocalWindowLayout.current.hinge?.let { it.isSeparating && !it.isVertical } != true
    val direction = LocalLayoutDirection.current
    val edges = PaddingValues(
        start = if (LocalWindowLayout.current.useRail) 4.dp else 16.dp, end = if (columns) 20.dp else 16.dp, top = 4.dp,
        bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    )
    val padding = with(LocalDensity.current) { edges.calculateStartPadding(direction).roundToPx() }
    var left by remember { mutableIntStateOf(0) }
    val cells = if (columns) FoldedCells(left + padding, foldX(), direction == LayoutDirection.Rtl) else GridCells.Fixed(1)
    val refresh = rememberPullToRefreshState()
    val empty = kept?.manga?.none { it.inLibrary } == true
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Updates", Modifier.besideRail(), leading = { HeaderIcon() }, actions = {
            if (!empty) ShioriIconButton(ShioriIcons.Retry, "Check now", updates::checkNow, enabled = !check.running)
            HeaderSettingsButton(navigator)
        })
        if (state == null || kept == null) return@Column
        if (empty) {
            EmptyState(
                ShioriIcons.Bell, "Nothing to watch yet", "Add manga to your library and their new chapters show up here.",
                actionLabel = "Browse", onAction = { navigator.select(Route.Browse) },
            )
            return@Column
        }
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = updates::checkNow,
            modifier = Modifier.weight(1f),
            state = refresh,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = refresh, isRefreshing = false, modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = Shiori.colors.raised, color = Shiori.colors.accentText,
                )
            },
        ) {
            LazyVerticalGrid(
                cells, Modifier.fillMaxSize().onPlaced { left = it.positionInWindow().x.roundToInt() }.fadingEdges(grid), grid, edges,
                horizontalArrangement = Arrangement.spacedBy(ColumnGap), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "status", span = { GridItemSpan(maxLineSpan) }) { Status(check, state?.checkedAt ?: 0) }
                if (found.isEmpty()) {
                    item(key = "none", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 240.dp, max = 420.dp)) {
                            EmptyState(
                                ShioriIcons.Bell, "No new chapters",
                                "Shiori looks for new chapters of your library while it is open.",
                                actionLabel = "Check now".takeIf { !check.running }, onAction = updates::checkNow,
                            )
                        }
                    }
                }
                days.forEachIndexed { index, (day, chapters) ->
                    item(key = "day $day", span = { GridItemSpan(maxLineSpan) }) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(dayText(day), Modifier.weight(1f).semantics { heading() }, color = Shiori.colors.text, style = ShioriType.paneTitle)
                            if (index == 0) TextAction("Clear all", updates::clear)
                        }
                    }
                    items(chapters, key = { "${it.manga.sourceId} ${it.manga.url} ${it.chapterId}" }) { chapter ->
                        val manga = remember(chapter.manga) { chapter.manga.toManga() }
                        val saved = remember(library, manga) { library.manga.firstOrNull { it.manga.isSame(manga) } }
                        val whole = chapter.toChapter()
                        NewChapterRow(
                            chapter,
                            cover = { Cover((saved?.manga ?: manga).coverSource(saved), it, Radius.tile) },
                            state = remember(library, items, manga) { ChapterStates(manga, library, items) }[whole],
                            onRead = {
                                updates.seen(chapter.manga)
                                navigator.open(Route.Reader(chapter.manga, chapter.chapterId))
                            },
                            onOpen = { navigator.open(Route.Manga(chapter.manga)) },
                            onDownload = { container.downloads.enqueue(saved?.manga ?: manga, listOf(whole)) },
                            onCancel = { container.downloads.cancelChapters(manga, listOf(chapter.chapterId)) },
                            Modifier.animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS)),
                        )
                    }
                }
            }
        }
    }
}

/** How the look for new chapters goes, or when it was done. */
@Composable
private fun Status(check: Check, checkedAt: Long) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(checkedAt, check.running) {
        while (true) {
            now = System.currentTimeMillis()
            delay(DateUtils.MINUTE_IN_MILLIS)
        }
    }
    val reduced = LocalReducedMotion.current
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        val text = when {
            check.running -> "Checking ${minOf(check.done + 1, check.total)} of ${check.total}"
            checkedAt == 0L -> "Not checked yet"
            now - checkedAt < DateUtils.MINUTE_IN_MILLIS -> "Checked just now"
            else -> "Checked ${DateUtils.getRelativeTimeSpanString(checkedAt, now, DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }}"
        } + if (!check.running && check.failed > 0) ", ${check.failed} of ${check.total} could not be reached" else ""
        AnimatedContent(text to check.running, contentKey = { it.second }, transitionSpec = { stateChange(reduced) }, label = "status") { (shown, running) ->
            Text(shown, Modifier.semantics { if (!running) liveRegion = LiveRegionMode.Polite }, color = Shiori.colors.textMuted, style = ShioriType.meta.tabular())
        }
        if (check.running) {
            val progress by animateFloatAsState(check.done / check.total.coerceAtLeast(1).toFloat(), Motion.spec(Motion.FADE_MS), label = "progress")
            ProgressBar(progress)
        }
    }
}

@Composable
private fun NewChapterRow(
    chapter: NewChapter,
    cover: @Composable (Modifier) -> Unit,
    state: ChapterState,
    onRead: () -> Unit,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier,
) {
    val colors = Shiori.colors
    val dot by animateColorAsState(if (chapter.seen) colors.accent.copy(alpha = 0f) else colors.accent, Motion.spec(Motion.FADE_MS), label = "new")
    val number = chapter.number?.let { "Chapter ${chapter.toChapter().numberText().trimStart('0').ifEmpty { "0" }.let { text -> if (text.startsWith('.')) "0$text" else text }}" }
    val label = listOfNotNull(number, chapter.name.takeIf { it.isNotBlank() }).joinToString(" · ")
    Row(
        modifier
            .pressScale(0.985f)
            .fillMaxWidth()
            .surface(Radius.card)
            .clickable(role = Role.Button, onClickLabel = "read", onClick = onRead)
            .semantics { if (!chapter.seen) stateDescription = "New" }
            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.clickable(role = Role.Button, onClickLabel = "open", onClick = onOpen).semantics { contentDescription = "Open ${chapter.manga.title}" }) {
            cover(Modifier.width(48.dp))
        }
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Text(chapter.manga.title, color = colors.text, style = ShioriType.row, maxLines = if (largeText()) 3 else 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(dot, CircleShape))
                Text(label, color = colors.textMuted, style = ShioriType.meta.tabular(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        ChapterStateButton(state, "${chapter.manga.title}, $label", onDownload, onCancel)
    }
}

private fun day(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun dayText(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DateUtils.formatDateTime(
            LocalContext.current, day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY,
        )
    }
}
