package shiori.android.ui.manga

import shiori.android.kept.ReadingPlace
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.motion.RevealViewport
import shiori.android.design.motion.StaggeredReveal
import shiori.android.design.motion.revealItem
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.RowNumber
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.Skeleton
import shiori.android.design.parts.TextAction
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.reader.ChapterState
import shiori.android.ui.browse.OPEN_BROWSER_CHECK
import shiori.core.Chapter
import shiori.engine.EngineError

/** What the rows can do. */
internal class ChapterActions(
    val read: (chapterId: String) -> Unit,
    val download: (Chapter) -> Unit,
    val cancel: (chapterId: String) -> Unit,
    val refresh: () -> Unit,
    val openCheck: (EngineError.CloudflareChallenge) -> Unit,
)

/**
 * The chapters. [hero] scrolls away above them in the one-pane layout, where they lie on a sheet;
 * without it the caller draws the pane. Both layouts have the same items, so one [state] keeps the
 * position when the device folds.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChapterList(
    ui: MangaUi,
    state: LazyListState,
    place: ChapterPlace,
    reveal: StaggeredReveal,
    selection: ChapterSelection,
    actions: ChapterActions,
    rowHeight: Dp,
    modifier: Modifier = Modifier,
    reading: ReadingPlace? = null,
    hero: (@Composable () -> Unit)? = null,
) {
    val colors = Shiori.colors
    val rows = ui.rows
    if (rows != null) RevealViewport(reveal, state)
    if (rows != null) SideEffect { place.keep(rows, before = if (ui.loaded.failure != null) 3 else 2, complete = !ui.waiting) }
    // The restored position must not be lost on a list that is still empty.
    val placeholderState = rememberLazyListState()
    val shown = if (rows == null) placeholderState else state
    val numbers = numberWidth(remember(rows) { rows.orEmpty().map { it.number } })
    val sheet = hero != null
    val refreshState = rememberPullToRefreshState()

    PullToRefreshBox(
        isRefreshing = ui.loaded.refreshing,
        onRefresh = actions.refresh,
        modifier = modifier,
        state = refreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refreshState,
                isRefreshing = ui.loaded.refreshing,
                modifier = Modifier.align(Alignment.TopCenter),
                containerColor = colors.raised,
                color = colors.accentText,
            )
        },
    ) {
        LazyColumn(
            state = shown,
            modifier = Modifier
                .fillMaxSize()
                .then(if (sheet) Modifier.sheetBehindChapters(shown, colors.surface, colors.surfaceBorder) else Modifier)
                .softEdges(shown, colors.surface)
                .testTag("chapters"),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            // Never without height: the list would count a flat first item as scrolled past.
            item("hero", contentType = "hero") { if (hero != null) hero() else Spacer(Modifier.fillMaxWidth().height(6.dp)) }
            stickyHeader("heading", contentType = "heading") { ChaptersHeading(ui, shown, selection, actions, sheet) }
            val failure = ui.loaded.failure
            val check = ui.loaded.browserCheck
            val help = if (check == null) "Try again" else OPEN_BROWSER_CHECK
            val onHelp = { if (check == null) actions.refresh() else actions.openCheck(check) }
            if (rows != null && failure != null) {
                item("notice", contentType = "notice") { Notice(failure, ui.onlySaved, help, onHelp, Modifier.moving(this)) }
            }
            when {
                rows == null && failure != null -> item("error") {
                    ListMessage("Chapters could not be loaded", failure, help, onHelp, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                rows == null -> item("loading") { ChapterSkeletons(rowHeight) }
                rows.isEmpty() -> item("empty") { ListMessage("No chapters yet", "The source lists no chapters for this manga.", "Try again", actions.refresh) }
                else -> items(rows, key = { it.id }, contentType = { "row" }) { row ->
                    ChapterItem(
                        row, ui.states[row.chapter], reading?.takeIf { it.chapterId == row.id && !it.finished }?.pageText, selection, actions, ui.order, numbers, rowHeight,
                        Modifier.moving(this).padding(horizontal = 8.dp, vertical = 1.dp).revealItem(reveal, row.id),
                    )
                }
            }
        }
    }
}

@Composable
private fun Modifier.moving(scope: LazyItemScope): Modifier = with(scope) {
    this@moving.animateItem(Motion.spec(Motion.FADE_MS), Motion.spec(Motion.PANEL_MS), Motion.spec(Motion.FADE_MS))
}

@Composable
private fun ChapterItem(
    row: ChapterRow,
    state: ChapterState,
    /** Set on the chapter where reading stopped. */
    stopped: String?,
    selection: ChapterSelection,
    actions: ChapterActions,
    order: List<String>,
    numberWidth: Dp,
    rowHeight: Dp,
    modifier: Modifier,
) {
    val colors = Shiori.colors
    val haptics = LocalHapticFeedback.current
    val selecting = selection.active
    val picked = selecting && row.id in selection.ids
    fun hold() = if (selecting) selection.extendTo(row.id, order) else selection.start(row.id)
    ListRow(
        title = row.chapter.name,
        detail = listOfNotNull(stopped, row.scanlator).joinToString(" · ").ifEmpty { null },
        selected = picked,
        minHeight = rowHeight,
        titleLines = if (largeText()) 3 else 1,
        onClick = {
            if (selecting) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                selection.toggle(row.id)
            } else {
                actions.read(row.id)
            }
        },
        onLongClick = ::hold,
        modifier = modifier.semantics {
            if (selecting) {
                role = Role.Checkbox
                toggleableState = ToggleableState(picked)
            }
            onLongClick(if (selecting) "Select up to here" else "Select") { hold(); true }
        },
        leading = {
            // The checkbox takes the number's place, so the title never moves.
            val tick by animateFloatAsState(if (selecting) 1f else 0f, Motion.spec(Motion.TAB_MS), label = "tick")
            if (numberWidth > 0.dp || selecting) {
                Box(Modifier.width(maxOf(numberWidth + 14.dp, 44.dp)), Alignment.CenterStart) {
                    if (numberWidth > 0.dp) RowNumber(row.number, Modifier.graphicsLayer { alpha = 1f - tick })
                    if (tick > 0f) {
                        Checkbox(
                            checked = picked,
                            onCheckedChange = null,
                            modifier = Modifier.graphicsLayer { alpha = tick },
                            colors = CheckboxDefaults.colors(
                                checkedColor = colors.accent, checkmarkColor = colors.onAccent, uncheckedColor = colors.textMuted,
                            ),
                        )
                    }
                }
            }
        },
        trailing = { ChapterStateButton(state, row.spoken, { actions.download(row.chapter) }, { actions.cancel(row.id) }) },
    )
}

@Composable
private fun ChaptersHeading(ui: MangaUi, state: LazyListState, selection: ChapterSelection, actions: ChapterActions, sheet: Boolean) {
    val colors = Shiori.colors
    val surface = colors.surface
    val reduced = LocalReducedMotion.current
    val shape = if (sheet) RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp) else RoundedCornerShape(0.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .drawBehind {
                // The list fades below the heading once rows are under it.
                val first = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "heading" }
                if (state.firstVisibleItemIndex > 1 || (first != null && first.offset <= 0 && state.firstVisibleItemIndex == 1 && state.firstVisibleItemScrollOffset > 0)) {
                    val fade = 16.dp.toPx()
                    drawRect(
                        Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0f)), size.height, size.height + fade),
                        Offset(0f, size.height), Size(size.width, fade),
                    )
                }
            }
            .background(surface, shape)
            .heightIn(min = 60.dp)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = when {
            selection.active -> "${selection.ids.size} selected"
            else -> "Chapters"
        }
        AnimatedContent(
            targetState = selection.active to title,
            contentKey = { it.first },
            transitionSpec = { stateChange(reduced) },
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {
                    heading()
                    customActions = listOf(CustomAccessibilityAction("Refresh") { actions.refresh(); true })
                },
            label = "heading",
        ) { (selecting, text) ->
            // Beside the title, not below it: the title stays on its line.
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Text(
                    text,
                    if (selecting) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                    color = colors.text,
                    style = ShioriType.paneTitle.tabular(),
                )
                val more = when {
                    selecting -> "Hold for a range"
                    ui.waiting -> "Looking for more…"
                    else -> null
                }
                if (more != null) Text(more, color = colors.textMuted, style = ShioriType.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!ui.rows.isNullOrEmpty()) {
            AnimatedVisibility(selection.active, enter = fadeIn(Motion.spec(Motion.TAB_MS)), exit = fadeOut(Motion.spec(Motion.TAB_MS))) {
                val everything = selection.ids.size == ui.order.size
                TextAction(if (everything) "None" else "All", { if (everything) selection.none() else selection.all(ui.order) }, Modifier.widthIn(min = 68.dp))
            }
            // One width for both words, so nothing beside them moves.
            TextAction(if (selection.active) "Cancel" else "Select", { if (selection.active) selection.stop() else selection.start() }, Modifier.widthIn(min = 84.dp))
        }
    }
}

@Composable
private fun Notice(failure: String, onlySaved: Boolean, help: String, onHelp: () -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    val text = @Composable { width: Modifier ->
        Text(
            (if (onlySaved) "Showing only the chapters on ${thisDevice()}. " else "Not refreshed. ") + failure,
            width.semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.textMuted,
            style = ShioriType.meta,
        )
    }
    val around = modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, bottom = 4.dp)
    if (largeText()) {
        Column(around) {
            text(Modifier.padding(end = 12.dp))
            // Its text lines up with the one above.
            TextAction(help, onHelp, Modifier.offset(x = (-12).dp))
        }
    } else {
        Row(around, verticalAlignment = Alignment.CenterVertically) {
            text(Modifier.weight(1f))
            TextAction(help, onHelp)
        }
    }
}

/** A message inside the list; the shared states fill a whole screen. */
@Composable
internal fun ListMessage(title: String, message: String, action: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Shiori.colors
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = colors.text, style = ShioriType.paneTitle, textAlign = TextAlign.Center)
        Text(message, color = colors.textMuted, style = ShioriType.body, textAlign = TextAlign.Center)
        if (action != null) SecondaryButton(action, onAction, Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun ChapterSkeletons(rowHeight: Dp) {
    Column(Modifier.clearAndSetSemantics { contentDescription = "Loading chapters" }) {
        repeat(8) { index ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = rowHeight + 2.dp).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Skeleton(Modifier.width(26.dp).height(14.dp))
                Box(Modifier.weight(1f)) { Skeleton(Modifier.fillMaxWidth(if (index % 3 == 0) 0.45f else 0.6f).height(16.dp)) }
            }
        }
    }
}

/** The sheet under the chapters, from their heading to the bottom, however short the list is. */
private fun Modifier.sheetBehindChapters(state: LazyListState, color: Color, border: Color): Modifier = drawBehind {
    val heading = state.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "heading" } ?: return@drawBehind
    val radius = CornerRadius(24.dp.toPx())
    val top = heading.offset.toFloat()
    val line = 1.dp.toPx()
    drawRoundRect(border, Offset(0f, top - line), Size(size.width, size.height - top + radius.y), radius)
    drawRoundRect(color, Offset(0f, top), Size(size.width, size.height - top + radius.y), radius)
}

/** Fades the rows at the bottom, and the hero at the top while it scrolls out. */
private fun Modifier.softEdges(state: LazyListState, surface: Color): Modifier =
    graphicsLayer {
        compositingStrategy = if (heroLeaving(state)) CompositingStrategy.Offscreen else CompositingStrategy.Auto
    }.drawWithContent {
        drawContent()
        val edge = 20.dp.toPx()
        if (heroLeaving(state)) {
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = edge), size = Size(size.width, edge), blendMode = BlendMode.DstIn)
        }
        if (state.canScrollForward && state.layoutInfo.visibleItemsInfo.any { it.key == "heading" }) {
            drawRect(
                Brush.verticalGradient(listOf(surface.copy(alpha = 0f), surface), size.height - edge, size.height),
                Offset(0f, size.height - edge), Size(size.width, edge),
            )
        }
    }

private fun heroLeaving(state: LazyListState): Boolean = state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset > 0
