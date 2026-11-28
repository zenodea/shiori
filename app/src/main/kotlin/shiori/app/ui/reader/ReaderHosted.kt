package shiori.app.ui.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import shiori.app.library.DownloadJob
import shiori.app.library.DownloadStatus
import shiori.app.library.SavedManga
import shiori.app.ui.LocalShioriPalette
import shiori.app.ui.ShioriIcon
import shiori.app.ui.ShioriIcons
import shiori.app.ui.ShioriPalette
import shiori.app.ui.ShioriTheme
import shiori.app.ui.WorkbenchEvent
import shiori.app.ui.formatExportSize
import shiori.app.ui.rememberReducedMotion
import shiori.app.ui.thisDeviceName

private val HostedTopRowHeight = 52.dp
private val DrawerWidth = 320.dp
/** In a window narrower than this the drawer starts closed. */
private val DrawerMinWindowWidth = 900.dp
private const val DRAWER_SLIDE_MILLIS = 200
/** How long a chapter stays marked as waiting when no download ever starts for it. */
private const val DOWNLOAD_START_TIMEOUT_MILLIS = 10_000L

private val TwoPagesIcon: ImageVector by lazy {
    ShioriIcons.stroked(
        "TwoPages",
        "M4.5 5h5a1.5 1.5 0 0 1 1.5 1.5v11a1.5 1.5 0 0 1 -1.5 1.5h-5a1.5 1.5 0 0 1 -1.5 -1.5v-11a1.5 1.5 0 0 1 1.5 -1.5z" +
            "M14.5 5h5a1.5 1.5 0 0 1 1.5 1.5v11a1.5 1.5 0 0 1 -1.5 1.5h-5a1.5 1.5 0 0 1 -1.5 -1.5v-11a1.5 1.5 0 0 1 1.5 -1.5z",
    )
}
private val RightToLeftIcon: ImageVector by lazy { ShioriIcons.stroked("RightToLeft", "M20 8H5M9 4L5 8l4 4M4 16h15M15 12l4 4-4 4") }
private val ChapterListIcon: ImageVector by lazy {
    ShioriIcons.stroked("ChapterList", "M8 7h12M8 12h12M8 17h12M4 7h.01M4 12h.01M4 17h.01", 2f)
}

/** Pink on dark surfaces, rose on light ones: text buttons, saved checks, pressed icons. */
private val ShioriPalette.link: Color get() = if (isDark) Color(0xFFFFCAD4) else accent

/**
 * The reader filling the main window: a top row with a back button, the page or spread, a floating
 * toolbar and a chapters drawer at the right. [savedManga] and [downloadJobs] come from the live
 * UI state, so the drawer follows downloads as they happen. [leadingInset] keeps the top row clear
 * of window buttons; [topRowContainer] lets the host make the top row drag the window.
 */
@Composable
fun HostedReader(
    state: ReaderState,
    mangaId: String,
    savedManga: SavedManga?,
    downloadJobs: List<DownloadJob>,
    darkTheme: Boolean,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onClose: () -> Unit,
    onEvent: (WorkbenchEvent) -> Unit,
    modifier: Modifier = Modifier,
    leadingInset: Dp = 0.dp,
    topRowContainer: @Composable (row: @Composable () -> Unit) -> Unit = { row -> row() },
) {
    ShioriTheme(darkTheme = darkTheme) {
        val palette = LocalShioriPalette.current
        val reducedMotion = rememberReducedMotion()
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
        LaunchedEffect(state.chapterId, state.chapterAttempt) { state.loadChapter() }
        LaunchedEffect(state.chapterId, state.pageIndex, state.pageCount, state.settings.twoPages) { state.preloadAhead() }

        BoxWithConstraints(
            modifier
                .fillMaxSize()
                .background(if (palette.isDark) Color(0xFF0C0709) else palette.bg)
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { state.handleKey(it, fullscreen, onToggleFullscreen, onClose) },
        ) {
            val windowWidth = maxWidth
            // Remembered across fullscreen changes, which only resize this layout.
            var drawerOpen by remember { mutableStateOf(windowWidth >= DrawerMinWindowWidth) }
            val drawerFraction by animateFloatAsState(
                targetValue = if (drawerOpen) 1f else 0f,
                animationSpec = if (reducedMotion) snap() else tween(DRAWER_SLIDE_MILLIS),
            )
            val drawerShownWidth = DrawerWidth * drawerFraction
            // Everything in the toolbar except the slider track: 371dp in a spread, 351dp for one page.
            val toolbarFixedWidth = if (state.settings.twoPages) 371.dp else 351.dp
            val sliderRoom = windowWidth - drawerShownWidth - 48.dp - toolbarFixedWidth
            val sliderWidth = if (sliderRoom < 96.dp) 96.dp else if (sliderRoom > 220.dp) 220.dp else sliderRoom

            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize()) {
                        topRowContainer {
                            HostedTopRow(state.source.mangaTitle, leadingInset, onClose)
                        }
                        Box(
                            Modifier.weight(1f).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 96.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            ReaderPages(state, hosted = true)
                        }
                    }
                    Box(Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
                        HostedToolbar(
                            state = state,
                            sliderWidth = sliderWidth,
                            fullscreen = fullscreen,
                            drawerOpen = drawerOpen,
                            onToggleTwoPages = { onEvent(WorkbenchEvent.SetReaderTwoPages(!state.settings.twoPages)) },
                            onToggleRightToLeft = { onEvent(WorkbenchEvent.SetReaderRightToLeft(!state.settings.rightToLeft)) },
                            onToggleDrawer = { drawerOpen = !drawerOpen },
                            onToggleFullscreen = onToggleFullscreen,
                        )
                    }
                }
                if (drawerFraction > 0f) {
                    // The drawer keeps its full width and slides in from the right as this box grows.
                    Box(Modifier.width(drawerShownWidth).fillMaxHeight().clipToBounds()) {
                        ChapterDrawer(
                            state = state,
                            mangaId = mangaId,
                            savedManga = savedManga,
                            downloadJobs = downloadJobs,
                            onEvent = onEvent,
                            modifier = Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(DrawerWidth).fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Top row: back to the manga
// ---------------------------------------------------------------------------------------------

@Composable
private fun HostedTopRow(title: String, leadingInset: Dp, onBack: () -> Unit) {
    val palette = LocalShioriPalette.current
    Row(
        Modifier.fillMaxWidth().height(HostedTopRowHeight).padding(start = maxOf(leadingInset, 16.dp), end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.height(32.dp).clip(RoundedCornerShape(9.dp))
                .clickable(role = Role.Button, onClickLabel = "Close the reader", onClick = onBack)
                .padding(start = 8.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ShioriIcon(ShioriIcons.ChevronLeft, size = 14.dp, tint = palette.textMuted)
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Floating toolbar
// ---------------------------------------------------------------------------------------------

@Composable
private fun HostedToolbar(
    state: ReaderState,
    sliderWidth: Dp,
    fullscreen: Boolean,
    drawerOpen: Boolean,
    onToggleTwoPages: () -> Unit,
    onToggleRightToLeft: () -> Unit,
    onToggleDrawer: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val rightToLeft = state.settings.rightToLeft
    val twoPages = state.settings.twoPages
    val shape = RoundedCornerShape(26.dp)
    val unit = if (twoPages) "pages" else "page"
    Row(
        Modifier.height(52.dp).shadow(if (palette.isDark) 16.dp else 8.dp, shape).clip(shape)
            .background(palette.surface.copy(alpha = 0.94f)).border(1.dp, palette.controlBorder, shape)
            // Clicks on the bar itself must not fall through to whatever is behind it.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // The left arrow always moves the way the eye does: forward when reading right to left.
        ToolbarArrow(pointsLeft = true, label = if (rightToLeft) "Next $unit" else "Previous $unit") {
            if (rightToLeft) state.nextPage() else state.previousPage()
        }
        PageSlider(
            count = state.pageCount ?: 0,
            current = state.shownPages.lastOrNull() ?: 0,
            rightToLeft = rightToLeft,
            trackWidth = sliderWidth,
            onSeek = state::goToPage,
        )
        PageCountText(state)
        ToolbarArrow(pointsLeft = false, label = if (rightToLeft) "Previous $unit" else "Next $unit") {
            if (rightToLeft) state.previousPage() else state.nextPage()
        }
        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(24.dp).background(palette.controlBorder))
        ToolbarToggle(TwoPagesIcon, "Two pages", pressed = twoPages, onClick = onToggleTwoPages)
        ToolbarToggle(RightToLeftIcon, "Right to left", pressed = rightToLeft, onClick = onToggleRightToLeft)
        ToolbarToggle(ChapterListIcon, "Chapters", pressed = drawerOpen, filled = true, onClick = onToggleDrawer)
        ToolbarToggle(ShioriIcons.Fullscreen, "Fill the screen", pressed = fullscreen, onClick = onToggleFullscreen)
    }
}

/** A 36dp round icon toggle. Pressed is a tinted background with a pink icon, or solid rose when [filled]. */
@Composable
private fun ToolbarToggle(icon: ImageVector, label: String, pressed: Boolean, filled: Boolean = false, onClick: () -> Unit) {
    val palette = LocalShioriPalette.current
    val background = when {
        !pressed -> Color.Transparent
        filled -> palette.accent
        else -> palette.rowSelected
    }
    val tint = when {
        !pressed -> palette.text2
        filled -> palette.onAccent
        else -> palette.link
    }
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                stateDescription = if (pressed) "On" else "Off"
            },
        contentAlignment = Alignment.Center,
    ) {
        ShioriIcon(icon, size = 17.dp, tint = tint)
    }
}

// ---------------------------------------------------------------------------------------------
// Chapters drawer
// ---------------------------------------------------------------------------------------------

@Composable
private fun ChapterDrawer(
    state: ReaderState,
    mangaId: String,
    savedManga: SavedManga?,
    downloadJobs: List<DownloadJob>,
    onEvent: (WorkbenchEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalShioriPalette.current
    val reducedMotion = rememberReducedMotion()
    val chapters = state.source.chapters
    val savedIds = remember(savedManga) { savedManga?.chapters?.mapTo(HashSet()) { it.chapter.id } ?: emptySet<String>() }
    val missingIds = remember(chapters, savedIds) { chapters.filterNot { it.id in savedIds }.map(ReaderChapter::id) }
    val savedCount = chapters.size - missingIds.size

    val activeJob = downloadJobs.firstOrNull { it.isActive && it.manga.id == mangaId }
    val runningJob = activeJob?.takeIf { it.status == DownloadStatus.RUNNING }
    // A job names its current chapter but not its id; the queue runs in reading order, so the
    // first unsaved chapter with that name is the one being downloaded.
    val downloadingId = runningJob?.currentChapterName?.let { name -> chapters.firstOrNull { it.name == name && it.id !in savedIds }?.id }
    val downloadingPercent = runningJob?.takeIf { it.currentPageCount > 0 }
        ?.let { (it.currentPage * 100 / it.currentPageCount).coerceIn(0, 100) } ?: 0

    // Chapters asked for from this drawer that are still waiting for their turn in the queue.
    var waitingIds by remember(mangaId) { mutableStateOf(emptySet<String>()) }
    val jobActive = activeJob != null
    val latestJobActive by rememberUpdatedState(jobActive)
    val scope = rememberCoroutineScope()
    // The job ended: whatever is still unsaved failed or was cancelled, so offer the download again.
    LaunchedEffect(jobActive) { if (!jobActive) waitingIds = emptySet() }
    val markWaiting = { ids: Collection<String> ->
        waitingIds = waitingIds + ids
        scope.launch {
            delay(DOWNLOAD_START_TIMEOUT_MILLIS)
            if (!latestJobActive) waitingIds = emptySet()
        }
        Unit
    }

    val currentPosition = chapters.indexOfFirst { it.id == state.chapterId }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentPosition - 3).coerceAtLeast(0))
    LaunchedEffect(currentPosition) {
        if (currentPosition < 0) return@LaunchedEffect
        val layout = listState.layoutInfo
        // Empty before the first layout, when the initial scroll position already shows the row.
        if (layout.visibleItemsInfo.isEmpty()) return@LaunchedEffect
        val row = layout.visibleItemsInfo.firstOrNull { it.index == currentPosition }
        val inView = row != null && row.offset >= layout.viewportStartOffset && row.offset + row.size <= layout.viewportEndOffset
        if (inView) return@LaunchedEffect
        val target = (currentPosition - 3).coerceAtLeast(0)
        if (reducedMotion) listState.scrollToItem(target) else listState.animateScrollToItem(target)
    }

    val hairline = palette.surfaceBorder
    Column(
        modifier
            .background(palette.surface)
            .drawBehind { drawLine(hairline, Offset(0.5.dp.toPx(), 0f), Offset(0.5.dp.toPx(), size.height), 1.dp.toPx()) }
            // Clicks between the rows must not reach anything behind the drawer.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(start = 12.dp, top = 16.dp, end = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Chapters",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                color = palette.text,
                maxLines = 1,
            )
            DrawerTextButton("Download all", 13.sp, Modifier.height(44.dp), enabled = missingIds.isNotEmpty()) {
                markWaiting(missingIds)
                onEvent(WorkbenchEvent.DownloadMissingChapters(mangaId))
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(chapters, key = { it.id }) { chapter ->
                    val status = when {
                        chapter.id in savedIds -> ChapterRowStatus.Saved
                        chapter.id == downloadingId -> ChapterRowStatus.Downloading(downloadingPercent)
                        chapter.id in waitingIds -> ChapterRowStatus.Downloading(0)
                        else -> ChapterRowStatus.Remote
                    }
                    ChapterDrawerRow(
                        chapter = chapter,
                        current = chapter.id == state.chapterId,
                        status = status,
                        onOpen = { state.openChapter(chapter.id) },
                        onDownload = {
                            markWaiting(listOf(chapter.id))
                            onEvent(WorkbenchEvent.DownloadChapters(mangaId, listOf(chapter.id)))
                        },
                    )
                }
            }
            if (listState.canScrollBackward) {
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(20.dp)
                        .background(Brush.verticalGradient(listOf(palette.surface, palette.surface.copy(alpha = 0f)))),
                )
            }
            if (listState.canScrollForward) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(20.dp)
                        .background(Brush.verticalGradient(listOf(palette.surface.copy(alpha = 0f), palette.surface))),
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(palette.sunken)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(palette.accent))
            val size = savedManga?.sizeBytes?.takeIf { savedCount > 0 }?.let { " · ${formatExportSize(it)}" }.orEmpty()
            Text(
                "$savedCount of ${chapters.size} on $thisDeviceName$size",
                modifier = Modifier.weight(1f).padding(vertical = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
            )
            DrawerTextButton("Show folder", 12.sp, Modifier.height(32.dp)) {
                onEvent(WorkbenchEvent.ShowMangaFolder(mangaId))
            }
        }
    }
}

private sealed interface ChapterRowStatus {
    data object Saved : ChapterRowStatus
    data class Downloading(val percent: Int) : ChapterRowStatus
    data object Remote : ChapterRowStatus
}

@Composable
private fun ChapterDrawerRow(
    chapter: ReaderChapter,
    current: Boolean,
    status: ChapterRowStatus,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    Row(
        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(12.dp))
            .background(if (current) palette.accent else Color.Transparent)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            formatChapterNumber(chapter.number),
            modifier = Modifier.widthIn(min = 30.dp),
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = if (current) palette.onAccent else palette.textFaint,
            maxLines = 1,
        )
        Text(
            chapterLabel(chapter),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = if (current) palette.onAccent else palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        when (status) {
            ChapterRowStatus.Saved -> Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                ShioriIcon(
                    ShioriIcons.Check,
                    size = 14.dp,
                    tint = if (current) palette.onAccent else palette.link,
                    contentDescription = "On $thisDeviceName",
                )
            }
            is ChapterRowStatus.Downloading -> Text(
                "${status.percent}%",
                modifier = Modifier.width(32.dp).semantics { contentDescription = "Downloading, ${status.percent} percent" },
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = if (current) palette.onAccent else palette.link,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            ChapterRowStatus.Remote -> Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))
                    .clickable(role = Role.Button, onClick = onDownload)
                    .semantics { contentDescription = "Download chapter" },
                contentAlignment = Alignment.Center,
            ) {
                ShioriIcon(ShioriIcons.Download, size = 15.dp, tint = if (current) palette.onAccent else palette.textMuted)
            }
        }
    }
}

@Composable
private fun DrawerTextButton(text: String, fontSize: TextUnit, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val palette = LocalShioriPalette.current
    Box(
        modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = fontSize),
            color = if (enabled) palette.link else palette.textFaint,
            maxLines = 1,
        )
    }
}
