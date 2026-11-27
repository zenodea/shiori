package shiori.app.ui.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.CancellationException
import shiori.app.ui.LocalShioriPalette
import shiori.app.ui.ShioriPalette
import shiori.app.ui.ShioriTheme
import shiori.app.ui.rememberReducedMotion
import java.awt.Dimension
import kotlin.math.roundToInt

private val isMac = System.getProperty("os.name").contains("Mac", ignoreCase = true)

private val TrafficLightInset = 78.dp
private val TopRowHeight = 48.dp
private val HostedTopRowHeight = 52.dp
private val PageShape = RoundedCornerShape(6.dp)
private const val FALLBACK_PAGE_ASPECT = 410f / 584f

/**
 * The manga reader in a window of its own. Call it from inside `application { }` while the reader
 * should be open, and stop calling it in [onClose].
 */
@Composable
fun ReaderWindow(
    source: ReaderSource,
    initialChapterId: String,
    settings: ReaderSettings,
    darkTheme: Boolean,
    onClose: () -> Unit,
) {
    val state = rememberReaderState(source, initialChapterId, settings)
    val windowState = rememberWindowState(size = DpSize(560.dp, 780.dp))
    val fullscreen = windowState.placement == WindowPlacement.Fullscreen
    val toggleFullscreen = {
        windowState.placement = if (windowState.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
    }
    val chapterTitle = state.chapter?.let(::chapterLabel)
    Window(
        onCloseRequest = onClose,
        state = windowState,
        title = if (chapterTitle == null) source.mangaTitle else "${source.mangaTitle} — $chapterTitle",
        resizable = true,
        // Catches shortcuts when nothing inside the window holds keyboard focus.
        onKeyEvent = { state.handleKey(it, fullscreen, toggleFullscreen, onClose) },
    ) {
        DisposableEffect(window) {
            window.minimumSize = Dimension(420, 560)
            if (isMac) {
                // The content draws under a transparent title bar; only the traffic lights stay.
                window.rootPane.putClientProperty("apple.awt.fullWindowContent", true)
                window.rootPane.putClientProperty("apple.awt.transparentTitleBar", true)
                window.rootPane.putClientProperty("apple.awt.windowTitleVisible", false)
            }
            onDispose {}
        }
        ReaderContent(
            state = state,
            darkTheme = darkTheme,
            fullscreen = fullscreen,
            onToggleFullscreen = toggleFullscreen,
            onClose = onClose,
            // macOS hides the traffic lights in fullscreen, so the gap is only needed in a window.
            leadingInset = if (isMac && !fullscreen) TrafficLightInset else 0.dp,
            topRowContainer = { row -> if (isMac) WindowDraggableArea { row() } else row() },
        )
    }
}

/**
 * All of the reader's UI, without a window. [leadingInset] keeps the top row clear of window
 * buttons; [topRowContainer] lets a host wrap the top row, for example to make it drag the window.
 * A non-null [hostedTitle] is for a reader shown inside another screen's window: the top row gets
 * a back button that calls [onClose], followed by that title.
 */
@Composable
fun ReaderContent(
    state: ReaderState,
    darkTheme: Boolean,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    leadingInset: Dp = 0.dp,
    hostedTitle: String? = null,
    topRowContainer: @Composable (row: @Composable () -> Unit) -> Unit = { row -> row() },
) {
    ShioriTheme(darkTheme = darkTheme) {
        val palette = LocalShioriPalette.current
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
        LaunchedEffect(state.chapterId, state.chapterAttempt) { state.loadChapter() }
        LaunchedEffect(state.chapterId, state.pageIndex, state.pageCount, state.settings.twoPages) { state.preloadAhead() }

        val background = if (palette.isDark) Color(0xFF130B0E) else palette.bg
        val glow = palette.accent.copy(alpha = if (palette.isDark) 0.14f else 0.10f)
        Column(
            modifier
                .fillMaxSize()
                .background(background)
                .drawBehind {
                    // Rose glow at the top, 520 x 300 like the mockup's radial gradient.
                    val radius = 520.dp.toPx()
                    val centre = Offset(size.width / 2f, 0f)
                    scale(scaleX = 1f, scaleY = 300f / 520f, pivot = centre) {
                        drawCircle(
                            brush = Brush.radialGradient(0f to glow, 0.7f to Color.Transparent, center = centre, radius = radius),
                            radius = radius,
                            center = centre,
                        )
                    }
                }
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { state.handleKey(it, fullscreen, onToggleFullscreen, onClose) },
        ) {
            topRowContainer {
                if (hostedTitle == null) {
                    ReaderTopRow(state, fullscreen, onToggleFullscreen, leadingInset)
                } else {
                    HostedReaderTopRow(state, hostedTitle, fullscreen, onToggleFullscreen, onClose, leadingInset)
                }
            }
            Column(
                Modifier.fillMaxSize().padding(top = 18.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                    ReaderPages(state)
                }
                ReaderToolbar(state)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Top row: chapter picker and fullscreen button
// ---------------------------------------------------------------------------------------------

@Composable
private fun ReaderTopRow(state: ReaderState, fullscreen: Boolean, onToggleFullscreen: () -> Unit, leadingInset: Dp) {
    Box(Modifier.fillMaxWidth().height(TopRowHeight)) {
        // The same space is kept on both sides so the picker stays centred in the window.
        val sideSpace = maxOf(leadingInset, 52.dp)
        Box(Modifier.align(Alignment.Center).padding(horizontal = sideSpace)) {
            ChapterPicker(state)
        }
        FullscreenButton(fullscreen, onToggleFullscreen, Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).size(34.dp))
    }
}

/**
 * Top row of a reader inside the main window: back button and manga title at the left, the
 * chapter picker centred, the fullscreen button at the right.
 */
@Composable
private fun HostedReaderTopRow(
    state: ReaderState,
    title: String,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onBack: () -> Unit,
    leadingInset: Dp,
) {
    val palette = LocalShioriPalette.current
    Row(
        Modifier.fillMaxWidth().height(HostedTopRowHeight).padding(start = maxOf(leadingInset, 12.dp), end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Both sides take the same width, so the picker stays centred in the window.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(if (palette.isDark) Color(0xFF21161A) else palette.sunken)
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = "Back to chapters" },
                contentAlignment = Alignment.Center,
            ) {
                StrokeIcon(16.dp, palette.text, 2.2f) {
                    moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f)
                }
            }
            Text(
                title,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleSmall,
                color = palette.text2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.widthIn(max = 360.dp)) {
            ChapterPicker(state)
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            FullscreenButton(fullscreen, onToggleFullscreen, Modifier.size(36.dp))
        }
    }
}

@Composable
private fun FullscreenButton(fullscreen: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    Box(
        modifier.clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { contentDescription = if (fullscreen) "Leave fullscreen" else "Fill the screen" },
        contentAlignment = Alignment.Center,
    ) {
        StrokeIcon(16.dp, palette.text2, 2f) {
            if (fullscreen) {
                moveTo(4f, 9f); lineTo(9f, 9f); lineTo(9f, 4f)
                moveTo(20f, 9f); lineTo(15f, 9f); lineTo(15f, 4f)
                moveTo(4f, 15f); lineTo(9f, 15f); lineTo(9f, 20f)
                moveTo(20f, 15f); lineTo(15f, 15f); lineTo(15f, 20f)
            } else {
                moveTo(9f, 4f); lineTo(4f, 4f); lineTo(4f, 9f)
                moveTo(15f, 4f); lineTo(20f, 4f); lineTo(20f, 9f)
                moveTo(9f, 20f); lineTo(4f, 20f); lineTo(4f, 15f)
                moveTo(15f, 20f); lineTo(20f, 20f); lineTo(20f, 15f)
            }
        }
    }
}

@Composable
private fun ChapterPicker(state: ReaderState) {
    val palette = LocalShioriPalette.current
    val reducedMotion = rememberReducedMotion()
    val chapter = state.chapter
    val pillShape = RoundedCornerShape(17.dp)
    val chevronTurn by animateFloatAsState(
        targetValue = if (state.menuOpen) 180f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(200),
    )
    Box {
        Row(
            Modifier.height(34.dp).clip(pillShape).background(palette.surface)
                .border(1.dp, if (palette.isDark) Color(0xFF33232A) else palette.controlBorder, pillShape)
                .clickable(role = Role.Button) {
                    // A click on the pill while the menu is open first dismisses it; don't reopen it.
                    val justClosed = System.currentTimeMillis() - state.menuClosedAtMillis < ReaderState.MENU_CLOSE_GUARD_MILLIS
                    if (!justClosed) state.menuOpen = true
                }
                .semantics { contentDescription = "Choose chapter" }
                .padding(start = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val labelStyle = MaterialTheme.typography.labelLarge
            if (chapter != null) {
                Text(formatChapterNumber(chapter.number), style = labelStyle.copy(fontFeatureSettings = "tnum"), color = palette.textFaint, maxLines = 1)
            }
            Text(
                chapter?.let(::chapterLabel) ?: "Chapters",
                modifier = Modifier.weight(1f, fill = false),
                style = labelStyle,
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            StrokeIcon(14.dp, if (palette.isDark) Color(0xFFFFCAD4) else palette.accent, 2.4f, Modifier.rotate(chevronTurn)) {
                moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f)
            }
        }
        if (state.menuOpen) {
            val closeMenu = {
                state.menuOpen = false
                state.menuClosedAtMillis = System.currentTimeMillis()
            }
            Popup(
                alignment = Alignment.TopCenter,
                offset = IntOffset(0, with(LocalDensity.current) { 40.dp.roundToPx() }),
                onDismissRequest = closeMenu,
                properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
            ) {
                ChapterMenu(state, palette) { id ->
                    closeMenu()
                    state.openChapter(id)
                }
            }
        }
    }
}

@Composable
private fun ChapterMenu(state: ReaderState, palette: ShioriPalette, onPick: (String) -> Unit) {
    val chapters = state.source.chapters
    val currentPosition = chapters.indexOfFirst { it.id == state.chapterId }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentPosition - 3).coerceAtLeast(0))
    val menuShape = RoundedCornerShape(14.dp)
    LazyColumn(
        state = listState,
        modifier = Modifier.width(300.dp).heightIn(max = 340.dp).shadow(16.dp, menuShape).clip(menuShape)
            .background(palette.surface).border(1.dp, palette.controlBorder, menuShape).padding(6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        itemsIndexed(chapters, key = { _, item -> item.id }) { position, item ->
            val current = position == currentPosition
            Row(
                Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (current) palette.rowSelected else Color.Transparent)
                    .clickable(role = Role.Button) { onPick(item.id) }
                    .padding(start = 10.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    formatChapterNumber(item.number),
                    modifier = Modifier.widthIn(min = 30.dp),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = palette.textFaint,
                    maxLines = 1,
                )
                Text(
                    chapterLabel(item),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    when {
                        current -> StrokeIcon(15.dp, palette.accent, 2.8f, Modifier.semantics { contentDescription = "Reading now" }) { checkMark() }
                        item.saved -> StrokeIcon(12.dp, palette.textMuted, 2.6f, Modifier.semantics { contentDescription = "Saved" }) { checkMark() }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Pages
// ---------------------------------------------------------------------------------------------

private sealed interface PageLoad {
    data object Loading : PageLoad
    data object Failed : PageLoad
    data class Loaded(val image: ImageBitmap) : PageLoad
}

private class PageSlot(val index: Int, val load: PageLoad, val retry: () -> Unit)

@Composable
private fun rememberPageSlot(state: ReaderState, chapterId: String, index: Int): PageSlot {
    var attempt by remember { mutableStateOf(0) }
    val initial = remember { state.cache.peek(chapterId, index)?.let { PageLoad.Loaded(it) } ?: PageLoad.Loading }
    val load by produceState<PageLoad>(initial, attempt) {
        if (value !is PageLoad.Loaded) value = PageLoad.Loading
        value = try {
            PageLoad.Loaded(state.cache.get(chapterId, index))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            PageLoad.Failed
        }
    }
    return PageSlot(index, load) { attempt++ }
}

@Composable
private fun ReaderPages(state: ReaderState) {
    val chapterId = state.chapterId
    val shown = state.shownPages
    when (val chapterLoad = state.chapterLoad) {
        ChapterLoad.Loading -> PageFrame(listOf(FALLBACK_PAGE_ASPECT)) { PageSpinner() }
        ChapterLoad.Failed -> PageFrame(listOf(FALLBACK_PAGE_ASPECT)) { PageMessage("Couldn't open this chapter.", state::retryChapter) }
        is ChapterLoad.Ready -> if (chapterLoad.pageCount == 0 || shown.isEmpty()) {
            PageFrame(listOf(FALLBACK_PAGE_ASPECT)) { PageMessage("This chapter has no pages.", null) }
        } else {
            val slots = shown.map { index -> key(chapterId, index) { rememberPageSlot(state, chapterId, index) } }
            // Right-to-left puts the earlier page on the right-hand side of the spread.
            val ordered = if (state.settings.rightToLeft) slots.reversed() else slots
            val description = "Page " + shown.joinToString(" and ") { (it + 1).toString() }
            PageFrame(
                aspects = ordered.map { slot -> (slot.load as? PageLoad.Loaded)?.image?.let { it.width.toFloat() / it.height } ?: FALLBACK_PAGE_ASPECT },
                modifier = Modifier.semantics { contentDescription = description },
            ) { position ->
                val slot = ordered[position]
                when (val load = slot.load) {
                    is PageLoad.Loaded -> Image(
                        bitmap = load.image,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.FillBounds,
                        filterQuality = FilterQuality.High,
                    )
                    PageLoad.Loading -> PageSpinner()
                    PageLoad.Failed -> PageMessage("Couldn't load this page.", slot.retry)
                }
            }
        }
    }
}

/** Fits one page, or a spread of pages of equal height, into the space it is given. */
@Composable
private fun PageFrame(aspects: List<Float>, modifier: Modifier = Modifier, page: @Composable (position: Int) -> Unit) {
    val palette = LocalShioriPalette.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val totalAspect = aspects.sum().coerceAtLeast(0.01f)
        val height = minOf(maxHeight, maxWidth / totalAspect)
        Row(
            modifier.shadow(if (palette.isDark) 22.dp else 14.dp, PageShape).clip(PageShape)
                .background(palette.surface)
                .border(1.dp, if (palette.isDark) Color(0x0FFFF1F5) else palette.surfaceBorder, PageShape),
        ) {
            aspects.forEachIndexed { position, aspect ->
                Box(Modifier.size(width = height * aspect, height = height), contentAlignment = Alignment.Center) {
                    page(position)
                }
            }
        }
    }
}

@Composable
private fun PageSpinner() {
    CircularProgressIndicator(
        modifier = Modifier.size(22.dp),
        color = LocalShioriPalette.current.accent,
        trackColor = Color.Transparent,
        strokeWidth = 2.5.dp,
    )
}

@Composable
private fun PageMessage(message: String, onRetry: (() -> Unit)?) {
    val palette = LocalShioriPalette.current
    Row(
        Modifier.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = palette.text2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (onRetry != null) {
            Text(
                "Retry",
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onRetry).padding(horizontal = 8.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                color = if (palette.isDark) Color(0xFFFFCAD4) else palette.accent,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Floating toolbar
// ---------------------------------------------------------------------------------------------

@Composable
private fun ReaderToolbar(state: ReaderState) {
    val palette = LocalShioriPalette.current
    val rightToLeft = state.settings.rightToLeft
    val shape = RoundedCornerShape(24.dp)
    val count = state.pageCount ?: 0
    val shown = state.shownPages
    Row(
        Modifier.height(48.dp).shadow(if (palette.isDark) 14.dp else 8.dp, shape).clip(shape)
            .background(palette.surface).border(1.dp, palette.controlBorder, shape)
            // Clicks on the bar itself must not fall through to whatever is behind it.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // The left arrow always moves the way the eye does: forward when reading right to left.
        ToolbarArrow(pointsLeft = true, label = if (rightToLeft) "Next page" else "Previous page") {
            if (rightToLeft) state.nextPage() else state.previousPage()
        }
        PageSlider(
            count = count,
            current = shown.lastOrNull() ?: 0,
            rightToLeft = rightToLeft,
            onSeek = state::goToPage,
        )
        val current = when {
            shown.isEmpty() -> "–"
            shown.size == 1 -> (shown.first() + 1).toString()
            else -> "${shown.first() + 1}–${shown.last() + 1}"
        }
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = palette.text, fontWeight = FontWeight.SemiBold)) { append(current) }
                append(" / ")
                append(if (state.pageCount == null) "–" else count.toString())
            },
            modifier = Modifier.widthIn(min = if (state.settings.twoPages) 76.dp else 56.dp),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
            color = palette.textMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        ToolbarArrow(pointsLeft = false, label = if (rightToLeft) "Previous page" else "Next page") {
            if (rightToLeft) state.previousPage() else state.nextPage()
        }
    }
}

@Composable
private fun ToolbarArrow(pointsLeft: Boolean, label: String, onClick: () -> Unit) {
    val palette = LocalShioriPalette.current
    Box(
        Modifier.size(36.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        StrokeIcon(16.dp, palette.text, 2.2f) {
            if (pointsLeft) {
                moveTo(15f, 6f); lineTo(9f, 12f); lineTo(15f, 18f)
            } else {
                moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
            }
        }
    }
}

@Composable
private fun PageSlider(count: Int, current: Int, rightToLeft: Boolean, onSeek: (Int) -> Unit) {
    val palette = LocalShioriPalette.current
    val reducedMotion = rememberReducedMotion()
    val target = if (count <= 1) (if (count == 1) 1f else 0f) else current.toFloat() / (count - 1)
    val fraction by animateFloatAsState(target, animationSpec = if (reducedMotion) snap() else tween(140))
    val latestCount by rememberUpdatedState(count)
    val latestRightToLeft by rememberUpdatedState(rightToLeft)
    val latestSeek by rememberUpdatedState(onSeek)
    val trackColor = palette.controlBorder
    val fillColor = palette.accent
    val thumbColor = if (palette.isDark) Color(0xFFFFF1F5) else Color(0xFFFFFAFB)
    val thumbRing = if (palette.isDark) Color.Transparent else palette.accent
    Canvas(
        Modifier.padding(horizontal = 6.dp).width(200.dp).height(36.dp)
            .pointerInput(Unit) {
                fun seek(x: Float) {
                    val pages = latestCount
                    if (pages <= 1) return
                    val inset = 8.dp.toPx()
                    val along = ((x - inset) / (size.width - inset * 2)).coerceIn(0f, 1f)
                    val progress = if (latestRightToLeft) 1f - along else along
                    latestSeek((progress * (pages - 1)).roundToInt())
                }
                detectTapGestures { seek(it.x) }
            }
            .pointerInput(Unit) {
                fun seek(x: Float) {
                    val pages = latestCount
                    if (pages <= 1) return
                    val inset = 8.dp.toPx()
                    val along = ((x - inset) / (size.width - inset * 2)).coerceIn(0f, 1f)
                    val progress = if (latestRightToLeft) 1f - along else along
                    latestSeek((progress * (pages - 1)).roundToInt())
                }
                detectDragGestures(onDragStart = { seek(it.x) }) { change, _ ->
                    change.consume()
                    seek(change.position.x)
                }
            },
    ) {
        // The thumb's centre travels between the insets so it never hangs over the track's ends.
        val inset = 8.dp.toPx()
        val centreY = size.height / 2f
        val start = inset
        val end = size.width - inset
        val thumbX = if (rightToLeft) end - (end - start) * fraction else start + (end - start) * fraction
        val stroke = 4.dp.toPx()
        drawLine(trackColor, Offset(start - inset + stroke / 2, centreY), Offset(end + inset - stroke / 2, centreY), stroke, StrokeCap.Round)
        if (count > 0) {
            val fillFrom = if (rightToLeft) end + inset - stroke / 2 else start - inset + stroke / 2
            drawLine(fillColor, Offset(fillFrom, centreY), Offset(thumbX, centreY), stroke, StrokeCap.Round)
            drawCircle(Color.Black.copy(alpha = 0.18f), radius = 8.dp.toPx(), center = Offset(thumbX, centreY + 1.dp.toPx()))
            drawCircle(thumbColor, radius = 8.dp.toPx(), center = Offset(thumbX, centreY))
            drawCircle(thumbRing, radius = 7.25.dp.toPx(), center = Offset(thumbX, centreY), style = Stroke(1.5.dp.toPx()))
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Icons, drawn on the mockups' 24 x 24 grid
// ---------------------------------------------------------------------------------------------

private fun Path.checkMark() {
    moveTo(5f, 12.5f); lineTo(9.5f, 17f); lineTo(19f, 7.5f)
}

@Composable
private fun StrokeIcon(size: Dp, color: Color, strokeWidth: Float, modifier: Modifier = Modifier, build: Path.() -> Unit) {
    Canvas(modifier.size(size)) {
        val path = Path().apply(build)
        scale(this.size.width / 24f, pivot = Offset.Zero) {
            drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
