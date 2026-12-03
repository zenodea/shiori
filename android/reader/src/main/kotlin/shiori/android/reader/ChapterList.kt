package shiori.android.reader

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.parts.ErrorState
import shiori.android.design.parts.ListRow
import shiori.android.design.parts.Radius
import shiori.android.design.parts.RowNumber
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.SkeletonRows
import shiori.android.design.parts.TextAction
import shiori.android.design.parts.fadingEdges
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular

/** The chapters: a sheet from the bottom, or a drawer in the right half of a wide or short window. */
@Composable
internal fun BoxScope.ChapterPanel(
    open: Boolean,
    chapters: List<ReaderChapter>?,
    error: String?,
    currentId: String?,
    savedLabel: String,
    onClose: () -> Unit,
    onOpenChapter: (String) -> Unit,
    onDownload: (List<String>) -> Unit,
    onRetry: () -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val shown = remember { Animatable(if (open) 1f else 0f) }
    LaunchedEffect(open) { shown.animateTo(if (open) 1f else 0f, Motion.spec(Motion.PANEL_MS, reduced)) }
    val present by remember { derivedStateOf { shown.value > 0f } }
    if (!open && !present) return

    PredictiveBackHandler(enabled = open) { progress ->
        try {
            progress.collect { if (!reduced) shown.snapTo(1f - it.progress * 0.15f) }
            onClose()
        } catch (cancelled: CancellationException) {
            scope.launch { shown.animateTo(1f, Motion.spec(Motion.FADE_MS, reduced)) }
            throw cancelled
        }
    }

    val layout = LocalWindowLayout.current
    val drawer = splitControls || layout.isShort
    val scrim = Shiori.colors.scrim
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(scrim, alpha = shown.value.coerceIn(0f, 1f)) }
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close chapter list", onClick = onClose)
            .semantics { contentDescription = "Close chapter list" },
    )

    val extent = with(LocalDensity.current) { (if (drawer) layout.size.width / 2 else sheetHeight()).toPx() }
    val drag = rememberDraggableState { delta -> scope.launch { shown.snapTo((shown.value - delta / extent).coerceIn(0f, 1f)) } }
    val dragToClose = Modifier.draggable(
        drag,
        if (drawer) Orientation.Horizontal else Orientation.Vertical,
        onDragStopped = { velocity ->
            if (velocity > extent || (shown.value < 0.6f && velocity > -extent)) onClose()
            else shown.animateTo(1f, Motion.spec(Motion.PANEL_MS, reduced))
        },
    )
    // Newest first, as on the manga screen. Here, so folding keeps the place in the list.
    val rows = remember(chapters) { chapters?.asReversed() }
    val list = rememberLazyListState(remember { ((rows?.indexOfFirst { it.id == currentId } ?: 0) - 2).coerceAtLeast(0) })
    val body: @Composable (PaddingValues) -> Unit = { padding ->
        Header(drawer, chapters, onClose, onDownload, dragToClose)
        Chapters(rows, list, error, currentId, savedLabel, padding, onOpenChapter, onDownload, onRetry)
    }
    val insets = readerInsets
    if (drawer) {
        val start = layout.hinge?.takeIf { it.isVertical }?.bounds?.right ?: (layout.size.width / 2)
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .windowInsetsPadding(insets.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                .padding(top = 12.dp, end = 12.dp, bottom = 12.dp)
                .width(layout.size.width - start - 24.dp)
                .fillMaxHeight()
                .graphicsLayer { translationX = (1 - shown.value) * size.width * 1.1f }
                .panel(Radius.pane),
        ) { body(PaddingValues(start = 8.dp, end = 8.dp, bottom = 16.dp)) }
    } else {
        val bottom = insets.asPaddingValues().calculateBottomPadding()
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .height(sheetHeight())
                .graphicsLayer { translationY = (1 - shown.value) * size.height }
                .panel(Radius.sheet),
        ) { body(PaddingValues(start = 8.dp, end = 8.dp, bottom = bottom + 16.dp)) }
    }
}

@Composable
private fun Modifier.panel(shape: Shape): Modifier {
    val colors = Shiori.colors
    return clip(shape).background(colors.surface).border(1.dp, colors.controlBorder, shape)
        .pointerInput(Unit) {}
        .semantics { paneTitle = "Chapters" }
}

/** Below a bent horizontal fold when there is one. */
@Composable
private fun sheetHeight(): Dp {
    val layout = LocalWindowLayout.current
    val fold = layout.hinge?.takeIf { !it.isVertical && it.isSeparating }
    return if (fold != null) layout.size.height - fold.bounds.bottom else min(520.dp, layout.size.height * 0.85f)
}

@Composable
private fun Header(drawer: Boolean, chapters: List<ReaderChapter>?, onClose: () -> Unit, onDownload: (List<String>) -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    val missing = chapters.orEmpty().filter { it.state == ChapterState.Missing }.map { it.id }
    Column(modifier.fillMaxWidth()) {
        if (!drawer) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).background(colors.sheetHandle, Radius.pill))
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = if (drawer) 14.dp else 4.dp, bottom = if (drawer) 6.dp else 0.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Chapters", Modifier.weight(1f).semantics { heading() }, color = colors.text, style = ShioriType.paneTitle)
            if (missing.isNotEmpty()) TextAction("Download all", { onDownload(missing) })
            if (drawer) ShioriIconButton(ShioriIcons.Close, "Close", onClose, tint = colors.textMuted, iconSize = 18.dp)
        }
    }
}

@Composable
private fun Chapters(
    rows: List<ReaderChapter>?,
    list: LazyListState,
    error: String?,
    currentId: String?,
    savedLabel: String,
    padding: PaddingValues,
    onOpenChapter: (String) -> Unit,
    onDownload: (List<String>) -> Unit,
    onRetry: () -> Unit,
) {
    if (rows == null) {
        if (error != null) ErrorState("Couldn’t load the chapters", error, onAction = onRetry) else SkeletonRows(5, Modifier.padding(8.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize().fadingEdges(list), list, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        items(rows, key = { it.id }) { chapter -> ChapterRow(chapter, chapter.id == currentId, savedLabel, onOpenChapter, onDownload) }
    }
}

@Composable
private fun ChapterRow(chapter: ReaderChapter, current: Boolean, savedLabel: String, onOpen: (String) -> Unit, onDownload: (List<String>) -> Unit) {
    val colors = Shiori.colors
    ListRow(
        title = chapter.title.ifBlank { "Chapter ${chapter.number}" },
        modifier = Modifier.semantics { if (current) stateDescription = "Open now" },
        current = current,
        onClick = { onOpen(chapter.id) },
        titleLines = if (LocalDensity.current.fontScale >= 1.5f) 2 else 1,
        leading = { RowNumber(chapter.number, color = if (current) colors.onAccent else colors.textFaint) },
        trailing = { ChapterMark(chapter, current, savedLabel) { onDownload(listOf(chapter.id)) } },
    )
}

@Composable
private fun RowScope.ChapterMark(chapter: ReaderChapter, current: Boolean, savedLabel: String, onDownload: () -> Unit) {
    val colors = Shiori.colors
    val tint = if (current) colors.onAccent else colors.accentText
    when (val state = chapter.state) {
        ChapterState.Saved -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(ShioriIcons.Check, savedLabel, Modifier.size(17.dp), tint = tint)
        }
        ChapterState.Queued -> Text("Queued", Modifier.padding(horizontal = 14.dp), color = if (current) colors.onAccent else colors.textMuted, style = ShioriType.small)
        is ChapterState.Downloading -> Text(
            "${state.percent}%",
            Modifier.padding(horizontal = 14.dp).semantics { contentDescription = "Downloading, ${state.percent} percent" },
            color = tint,
            style = ShioriType.label.tabular(),
        )
        ChapterState.Missing -> ShioriIconButton(
            ShioriIcons.Download, "Download chapter ${chapter.heading()}", onDownload,
            tint = if (current) colors.onAccent else colors.textMuted,
            iconSize = 18.dp,
        )
    }
}
