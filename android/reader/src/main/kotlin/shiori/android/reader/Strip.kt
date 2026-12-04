@file:OptIn(ExperimentalFoundationApi::class)

package shiori.android.reader

import androidx.compose.animation.core.animate
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import shiori.android.design.motion.Motion
import shiori.android.design.theme.Shiori
import kotlin.math.roundToInt

private const val MAX_ZOOM = 3f
private const val DOUBLE_TAP_ZOOM = 2f

/** How much of the window the volume keys scroll by. */
private const val STEP = 0.85f

/** So much further than the end has to be pulled for the next chapter. */
private val PULL = 88.dp

private const val BEFORE = "before"
private const val AFTER = "after"

/** A page, or one part of a tall one. */
private data class Piece(val page: Int, val index: Int, val of: Int) {
    val key: Int get() = page * 100 + index
}

/** The pages below each other. */
@Composable
internal fun Strip(
    reader: ReaderState,
    gap: Dp,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    onTurn: (forward: Boolean) -> Unit,
    onDrag: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val frame = reader.frame
    Box(
        modifier
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints.fixed(frame.size.width, frame.size.height))
                layout(placeable.width, placeable.height) { placeable.place(frame.bounds.topLeft) }
            }
            .clipToBounds()
            .semantics {
                contentDescription = if (reader.count == 0) reader.spokenChapter else pagesText(reader.visiblePages, reader.count)
                liveRegion = LiveRegionMode.Polite
                onClick(if (controlsVisible) "Hide controls" else "Show controls") {
                    onToggleControls()
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction("Scroll down") { onTurn(true); true },
                    CustomAccessibilityAction("Scroll up") { onTurn(false); true },
                )
            }
            .focusable(),
    ) {
        val load = reader.load
        if (load is ChapterLoad.Ready && load.count > 0 && frame.strip > 0) {
            StripPages(reader, load, gap, onToggleControls, onDrag, onBack)
        } else {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onToggleControls() } })
            SheetContent(reader, reader.sheet, current = true, change = null, onBack)
        }
    }
}

/** How far the strip is zoomed, around the middle of the window, and where it is moved to. */
private class StripZoom {
    var scale by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var view = IntSize.Zero
    var job: Job? = null

    fun move(by: Offset): Offset {
        val before = pan
        val x = view.width * (scale - 1) / 2
        val y = view.height * (scale - 1) / 2
        pan = Offset((pan.x + by.x).coerceIn(-x, x), (pan.y + by.y).coerceIn(-y, y))
        return pan - before
    }

    /** What is at [at] stays there. */
    fun zoomTo(next: Float, at: Offset) {
        val wanted = next.coerceIn(1f, MAX_ZOOM)
        val middle = Offset(view.width / 2f, view.height / 2f)
        val point = (at - middle - pan) / scale
        scale = wanted
        pan = at - middle - point * wanted
        move(Offset.Zero)
    }
}

@Composable
private fun StripPages(reader: ReaderState, load: ChapterLoad.Ready, gap: Dp, onTap: () -> Unit, onDrag: () -> Unit, onBack: () -> Unit) {
    val images = load.images
    val count = load.count
    val width = reader.frame.strip
    val view = reader.frame.size
    val pieces by remember(images, count) {
        derivedStateOf { (0 until count).flatMap { page -> (images.sizeOf(page)?.let(::pieces) ?: 1).let { of -> List(of) { Piece(page, it, of) } } } }
    }
    val before = if (reader.neighbour(forward = false) != null) 1 else 0

    fun pageHeight(page: Int) = images.sizeOf(page)?.let { pieceEdge(it, width, pieces(it)) } ?: (width * 3 / 2)
    fun pieceTop(piece: Piece, index: Int = piece.index) = images.sizeOf(piece.page)?.takeIf { pieces(it) == piece.of }?.let { pieceEdge(it, width, index) } ?: if (index == 0) 0 else width * 3 / 2

    /** The item to start with, and how much of it is above the window. */
    fun start(page: Int, fraction: Float): Pair<Int, Int> {
        val y = (pageHeight(page) * fraction).roundToInt()
        val all = pieces
        val index = all.indexOfLast { it.page == page && pieceTop(it) <= y }.coerceAtLeast(0)
        return before + index to (y - (all.getOrNull(index)?.let { pieceTop(it) } ?: 0)).coerceAtLeast(0)
    }

    val list = remember(reader.loadKey, images, width, before) {
        val (page, fraction) = reader.stripStart
        val (index, offset) = start(page, fraction)
        LazyListState(LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 0.5f), index, offset)
    }
    val zoom = remember(images, view) { StripZoom().apply { this.view = view } }
    val scope = rememberCoroutineScope()
    DisposableEffect(reader, list) {
        val motion = object : ReaderState.StripMotion {
            override fun canScroll(forward: Boolean) = if (forward) list.canScrollForward else list.canScrollBackward

            override fun scroll(forward: Boolean) {
                if (!canScroll(forward)) {
                    if (forward) reader.openNext() else reader.openPrevious()
                    return
                }
                val by = view.height * STEP * if (forward) 1 else -1
                scope.launch { if (reader.reducedMotion) list.scrollBy(by) else list.animateScrollBy(by, Motion.spec(Motion.PAGE_MS, false)) }
            }

            override fun jumpTo(page: Int) = list.requestScrollToItem(start(page, 0f).first)
        }
        reader.strip = motion
        onDispose { if (reader.strip === motion) reader.strip = null }
    }
    LaunchedEffect(list) {
        snapshotFlow {
            val info = list.layoutInfo
            val shown = info.visibleItemsInfo.filter { it.offset + it.size > 0 && it.offset < info.viewportEndOffset }
            val pages = shown.filter { it.key is Int }
            val first = pages.firstOrNull() ?: return@snapshotFlow null
            val key = first.key as Int
            val piece = pieces.firstOrNull { it.key == key } ?: return@snapshotFlow null
            val above = pieceTop(piece) - first.offset
            val half = info.viewportEndOffset / 2
            val atEnd = shown.lastOrNull()?.let { it.key == AFTER && (it.offset <= half || it.offset + it.size <= info.viewportEndOffset) } == true
            val last = pages.last().key as Int / 100
            val middle = if (atEnd) last else (pages.lastOrNull { it.offset <= half } ?: first).key as Int / 100
            listOf(piece.page, middle, last) to (above / pageHeight(piece.page).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        }.collect { place -> place?.let { (at, fraction) -> reader.scrolled(at[0], fraction, at[1], at[0]..at[2]) } }
    }
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val drag by rememberUpdatedState(onDrag)
    val tap by rememberUpdatedState(onTap)
    LaunchedEffect(dragged) { if (dragged) drag() }

    val pull = remember(reader, list, zoom) { Pull(reader, zoom) }
    val insets = readerInsets.asPaddingValues()
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(list, zoom) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.size > 1) {
                            zoom.job?.cancel()
                            val centroid = event.calculateCentroid(useCurrent = false)
                            if (centroid != Offset.Unspecified) {
                                zoom.zoomTo(zoom.scale * event.calculateZoom(), centroid)
                                val by = event.calculatePan()
                                val used = zoom.move(by)
                                list.dispatchRawDelta(-(by.y - used.y) / zoom.scale)
                            }
                            event.changes.forEach { it.consume() }
                        } else if (zoom.scale > 1f) {
                            pressed.firstOrNull()?.let { zoom.move(Offset(it.positionChange().x, 0f)) }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(zoom) {
                detectTapGestures(
                    onDoubleTap = { at ->
                        val from = zoom.scale
                        val to = if (from > 1.01f) 1f else DOUBLE_TAP_ZOOM
                        zoom.job?.cancel()
                        zoom.job = scope.launch {
                            animate(0f, 1f, animationSpec = Motion.spec(Motion.PANEL_MS, reader.reducedMotion)) { part, _ -> zoom.zoomTo(lerp(from, to, part), at) }
                        }
                    },
                    onTap = { tap() },
                )
            }
            .nestedScroll(pull.apply { distance = with(androidx.compose.ui.platform.LocalDensity.current) { PULL.toPx() } }),
    ) {
        LazyColumn(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.pan.x
                translationY = zoom.pan.y
            },
            list,
            PaddingValues(bottom = insets.calculateBottomPadding()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (before > 0) item(BEFORE) { End { ChapterEnd("Previous chapter", reader.neighbour(forward = false), reader::openPrevious, onBack) } }
            items(pieces, key = { it.key }, contentType = { "page" }) { piece ->
                val top = pieceTop(piece)
                val height = (pieceTop(piece, piece.index + 1) - top).coerceAtLeast(1)
                Box(
                    Modifier.layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints.fixed(width, height))
                        layout(width, height + if (piece.index == piece.of - 1) gap.roundToPx() else 0) { placeable.place(0, 0) }
                    },
                ) { StripPiece(reader, images, piece, width) }
            }
            item(AFTER) { End { ChapterEnd("Next chapter", reader.neighbour(forward = true), reader::openNext, onBack) } }
        }
    }
}

@Composable
private fun End(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = 280.dp, max = 420.dp), Alignment.Center) { content() }
}

/** Pulling on past the ends opens the chapter beside. While zoomed, it first moves what is zoomed. */
private class Pull(private val reader: ReaderState, private val zoom: StripZoom) : NestedScrollConnection {
    var distance = 0f
    private var pulled = 0f

    /** A drag that still scrolled does not count: the end has not been read yet. */
    private var scrolled = false

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y * pulled < 0) pulled = 0f
        return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        val used = if (zoom.scale > 1f) zoom.move(Offset(0f, available.y * zoom.scale)).y / zoom.scale else 0f
        if (source == NestedScrollSource.UserInput) {
            if (consumed.y != 0f) scrolled = true
            pulled += available.y - used
        }
        return Offset(0f, used)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val far = if (scrolled) 0f else pulled
        pulled = 0f
        scrolled = false
        if (far <= -distance && reader.neighbour(forward = true) != null) reader.openNext()
        if (far >= distance && reader.neighbour(forward = false) != null) reader.openPrevious()
        return Velocity.Zero
    }
}

@Composable
private fun StripPiece(reader: ReaderState, images: PageImages, piece: Piece, width: Int) {
    when (val image = images[piece.page]) {
        is PageImage.Ready -> {
            val from = piece.index * PIECE
            val until = if (piece.index == piece.of - 1) image.size.height else minOf(from + PIECE, image.size.height)
            var sharp by remember(image) { mutableStateOf<ImageBitmap?>(null) }
            if (piece.of > 1) LaunchedEffect(image, width) {
                var sample = 1
                while (image.size.width / (sample * 2) >= width) sample *= 2
                images.detail(piece.page, image.size, IntRect(0, from, image.size.width, until), sample)?.let { sharp = it }
            }
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val all = IntSize(size.width.roundToInt(), size.height.roundToInt())
                    val part = sharp
                    when {
                        piece.of == 1 -> drawImage(image.bitmap, dstSize = all)
                        part != null -> drawImage(part, dstSize = all)
                        else -> {
                            val scale = image.bitmap.height / image.size.height.toFloat()
                            val top = (from * scale).roundToInt().coerceIn(0, image.bitmap.height - 1)
                            val bottom = (until * scale).roundToInt().coerceIn(top + 1, image.bitmap.height)
                            drawImage(image.bitmap, IntOffset(0, top), IntSize(image.bitmap.width, bottom - top), dstSize = all)
                        }
                    }
                },
            )
        }
        is PageImage.Failed -> Box(Modifier.fillMaxSize().background(Shiori.colors.surface)) {
            if (piece.index == 0) Failure(reader, "Page ${piece.page + 1} didn’t load", image.message, image.action) { images.retry(piece.page) }
        }
        PageImage.Loading -> Box(Modifier.fillMaxSize().background(Shiori.colors.surface)) { if (piece.index == 0) Loading("Loading page ${piece.page + 1}") }
    }
}
