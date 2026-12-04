package shiori.android.reader

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.parts.EmptyState
import shiori.android.design.parts.ErrorState
import shiori.android.design.parts.PrimaryButton
import shiori.android.design.parts.SecondaryButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

private const val SPREAD_MS = 420
private val Seam = Color(0x59130B0E)

/** A change of the window: where the pages were, moved to the middle of the new window. */
internal class FrameChange(val from: List<PlacedPage>, val progress: Animatable<Float, AnimationVector1D>)

/** The pages. It fills the part of the window pages are shown in. */
@Composable
internal fun Pager(
    reader: ReaderState,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    onTurn: (forward: Boolean) -> Unit,
    onDragTurn: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    val turn by rememberUpdatedState(onTurn)
    val middleTap by rememberUpdatedState(onToggleControls)
    val dragTurn by rememberUpdatedState(onDragTurn)
    val frame = reader.frame
    val pages = reader.visiblePages
    val description = when {
        reader.count == 0 -> reader.spokenChapter
        reader.sheet.first < 0 -> "Before the first page"
        reader.sheet.first >= reader.count -> "End of the chapter"
        else -> pagesText(pages, reader.count)
    }
    val change = rememberFrameChange(reader)
    Box(
        modifier
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints.fixed(frame.size.width, frame.size.height))
                layout(placeable.width, placeable.height) { placeable.place(frame.bounds.topLeft) }
            }
            .clipToBounds()
            .semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
                onClick(if (controlsVisible) "Hide controls" else "Show controls") {
                    onToggleControls()
                    true
                }
                customActions = listOf(
                    CustomAccessibilityAction(if (frame.isSpread) "Next pages" else "Next page") { onTurn(true); true },
                    CustomAccessibilityAction(if (frame.isSpread) "Previous pages" else "Previous page") { onTurn(false); true },
                )
            }
            .focusable()
            .pointerInput(reader) {
                readerGestures(reader, scope, decay, { turn(it) }, { middleTap() }, { dragTurn() })
            },
    ) {
        val index = reader.index
        for (i in index - 2..index + 2) {
            val sheet = reader.sheets.getOrNull(i) ?: continue
            key(reader.loadKey, sheet.first) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationX = reader.offset + (i - index) * reader.direction * size.width }
                        .then(if (i == index) Modifier else Modifier.clearAndSetSemantics {}),
                ) { SheetContent(reader, sheet, i == index, change.takeIf { i == index }, onBack) }
            }
        }
    }
}

internal fun pagesText(pages: IntRange, count: Int): String =
    if (pages.first == pages.last) "Page ${pages.first + 1} of $count" else "Pages ${pages.first + 1} and ${pages.last + 1} of $count"

/** On folding, unfolding and turning the device the current pages move from where they were. */
@Composable
private fun rememberFrameChange(reader: ReaderState): FrameChange? {
    val reduced = LocalReducedMotion.current
    val frame = reader.frame
    val last = remember { mutableListOf<Pair<ReaderFrame, List<PlacedPage>>>() }
    val change = remember(frame) {
        last.firstOrNull()?.takeIf { !reduced }?.let { (old, placed) ->
            val shift = frame.size.center() - old.size.center()
            FrameChange(placed.map { it.copy(rect = it.rect.translate(shift)) }, Animatable(0f))
        }
    }
    LaunchedEffect(change) { change?.progress?.animateTo(1f, Motion.spec(SPREAD_MS, reduced)) }
    val placed = if (reader.load is ChapterLoad.Ready && reader.count > 0) reader.place(reader.visiblePages) else emptyList()
    SideEffect {
        last.clear()
        if (placed.isNotEmpty()) last += frame to placed
    }
    return change
}

private fun IntSize.center() = IntOffset(width / 2, height / 2)

@Composable
internal fun SheetContent(reader: ReaderState, sheet: IntRange, current: Boolean, change: FrameChange?, onBack: () -> Unit) {
    when (val load = reader.load) {
        ChapterLoad.Loading -> Loading("Loading chapter")
        is ChapterLoad.Failed -> Message(reader) {
            val key = reader.loadKey
            Failure(reader, "Couldn’t open this chapter", load.message, load.action) { if (reader.loadKey == key) reader.retry() }
        }
        is ChapterLoad.Ready -> when {
            load.count == 0 -> Message(reader) {
                val next = reader.neighbour(forward = true)
                EmptyState(
                    ShioriIcons.Book, "No pages", "The source lists no pages for this chapter.",
                    actionLabel = if (next != null) "Next chapter" else "Try again",
                    onAction = if (next != null) reader::openNext else reader::retry,
                )
            }
            !current && reader.peek(sheet) != null -> reader.peek(sheet)?.let { (chapter, pages) -> PeekPages(reader, chapter.images, pages) }
            sheet.first < 0 -> Message(reader) { ChapterEnd("Previous chapter", reader.neighbour(forward = false), reader::openPrevious, onBack) }
            sheet.first >= load.count -> Message(reader) { ChapterEnd("Next chapter", reader.neighbour(forward = true), reader::openNext, onBack) }
            else -> Pages(reader, load.images, sheet, current, change)
        }
    }
}

/** Something with a button, in one half of a bent screen: nothing to press is on the hinge. */
@Composable
internal fun Message(reader: ReaderState, content: @Composable () -> Unit) {
    val bent = LocalWindowLayout.current.hinge?.let { it.isVertical && it.isSeparating } == true
    val frame = reader.frame
    val half = if (reader.rightToLeft) frame.right else frame.left
    val area = if (bent && half != null) half else IntRect(IntOffset.Zero, frame.size)
    Box(
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(Constraints.fixed(area.width, area.height))
            layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(area.topLeft) }
        },
    ) { content() }
}

/** What went wrong, and the one thing that helps. */
@Composable
internal fun Failure(reader: ReaderState, title: String, message: String, action: ReaderAction?, onRetry: () -> Unit) {
    if (action == null) ErrorState(title, message, onAction = onRetry)
    else ErrorState(title, message, actionLabel = action.label, onAction = { reader.help(action, onRetry) })
}

@Composable
internal fun Loading(label: String) {
    Box(Modifier.fillMaxSize().semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(36.dp), color = Shiori.colors.accent, trackColor = Shiori.colors.track, strokeWidth = 3.dp)
    }
}

/** The sheet before the first or after the last page. */
@Composable
internal fun ChapterEnd(label: String, chapter: ReaderChapter?, onOpen: () -> Unit, onBack: () -> Unit) {
    val colors = Shiori.colors
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).widthIn(max = 360.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (chapter == null) {
                Text("That was the last chapter", color = colors.text, style = ShioriType.paneTitle, textAlign = TextAlign.Center)
                SecondaryButton("Back to manga", onBack, Modifier.padding(top = 12.dp))
            } else {
                Text(label, color = colors.textMuted, style = ShioriType.label)
                Text(chapter.heading(), color = colors.text, style = ShioriType.paneTitle, textAlign = TextAlign.Center)
                PrimaryButton(label, onOpen, Modifier.padding(top = 12.dp))
            }
        }
    }
}

internal fun ReaderChapter.heading() = listOf(number, title).filter { it.isNotBlank() }.joinToString(" ")

internal fun ReaderChapter.spoken(scanlator: String?) = listOfNotNull("Chapter ${heading()}", scanlator).joinToString(", ")

/** Who translated which chapter (by id), where that tells chapters of the same number apart. */
internal fun List<ReaderChapter>.scanlatorsOfRepeated(): Map<String, String> =
    groupBy { it.number.ifBlank { it.title } }.values.filter { it.size > 1 }.flatten()
        .mapNotNull { chapter -> chapter.scanlator?.takeIf { it.isNotBlank() }?.let { chapter.id to it } }.toMap()

@Composable
private fun Pages(reader: ReaderState, images: PageImages, sheet: IntRange, current: Boolean, change: FrameChange?) {
    val placed = reader.place(sheet)
    val zoom = reader.zoom(sheet)
    val view = reader.frame.size
    zoom.measure(view.toSize(), placed.map { it.rect.toRect() }.reduce { a, b -> a.union(b) })
    val left = reader.frame.left
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.pan.x
                translationY = zoom.pan.y
            },
    ) {
        placed.forEach { page -> key(page.index) { Page(reader, images, page, zoom, view, current, change) } }
        if (placed.size == 2 && left != null && left.right == reader.frame.right?.left) {
            Box(
                Modifier.fillMaxSize().zIndex(1f).drawBehind {
                    val x = left.right - 0.5.dp.toPx()
                    val shown = placed.map { it.rect }
                    drawLine(Seam, Offset(x, shown.minOf { it.top }.toFloat()), Offset(x, shown.maxOf { it.bottom }.toFloat()), 1.dp.toPx())
                },
            )
        }
    }
}

/** Pages of the neighbouring chapter, while they slide past. */
@Composable
private fun PeekPages(reader: ReaderState, images: PageImages, sheet: IntRange) {
    val zoom = remember { Zoom() }
    val view = reader.frame.size
    val placed = reader.frame.place(sheet, reader.rightToLeft) { images.sizeOf(it) }
    zoom.measure(view.toSize(), placed.map { it.rect.toRect() }.reduce { a, b -> a.union(b) })
    Box(Modifier.fillMaxSize()) {
        placed.forEach { page -> key(page.index) { Page(reader, images, page, zoom, view, current = false, change = null) } }
    }
}

private fun IntRect.toRect() = Rect(topLeft.toOffset(), size.toSize())

private fun Rect.union(other: Rect) =
    Rect(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

/** A part of the image, in its own px, and how many times smaller it is decoded. */
private data class ImagePart(val part: IntRect, val sample: Int)

private class Detail(val bitmap: ImageBitmap, val image: ImagePart) {
    fun covers(other: ImagePart) =
        image.sample == other.sample && image.part.contains(other.part.topLeft) &&
            other.part.right <= image.part.right && other.part.bottom <= image.part.bottom
}

@Composable
private fun Page(reader: ReaderState, images: PageImages, page: PlacedPage, zoom: Zoom, view: IntSize, current: Boolean, change: FrameChange?) {
    val rect = page.rect
    val image = images[page.index]
    val old = change?.from?.firstOrNull { it.index == page.index }
    // A page that was not on screen slides out from under the one that was.
    val from = (old ?: change?.from?.firstOrNull())?.rect
    var detail by remember { mutableStateOf<Detail?>(null) }
    if (current && image is PageImage.Ready) {
        LaunchedEffect(image, rect, zoom) {
            snapshotFlow { detailOf(image, rect, zoom, view, room = 0f) }.collectLatest { visible ->
                if (visible == null) {
                    detail = null
                } else if (detail?.covers(visible) != true) {
                    delay(80)
                    val wanted = detailOf(image, rect, zoom, view, room = 0.2f) ?: return@collectLatest
                    images.detail(page.index, image.size, wanted.part, wanted.sample)?.let { detail = Detail(it, wanted) }
                }
            }
        }
    }
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(rect.width, rect.height))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(rect.topLeft) }
            }
            .zIndex(if (change != null && old == null) -1f else 0f)
            .graphicsLayer {
                val progress = change?.progress?.value ?: 1f
                if (progress < 1f && from != null) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    val shown = lerp(from.toRect(), rect.toRect(), progress)
                    scaleX = shown.width / rect.width
                    scaleY = shown.height / rect.height
                    translationX = shown.left - rect.left
                    translationY = shown.top - rect.top
                    alpha = if (old == null) lerp(0f, 1f, progress) else 1f
                }
            },
    ) {
        when (image) {
            is PageImage.Ready -> Box(
                Modifier.fillMaxSize().drawBehind {
                    drawImage(image.bitmap, dstSize = rect.size)
                    detail?.let {
                        val part = it.image.part
                        val x = size.width / image.size.width
                        val y = size.height / image.size.height
                        val target = Rect(part.left * x, part.top * y, part.right * x, part.bottom * y).roundToIntRect()
                        drawImage(it.bitmap, dstOffset = target.topLeft, dstSize = target.size)
                    }
                },
            )
            is PageImage.Failed -> Box(Modifier.fillMaxSize().background(Shiori.colors.surface)) {
                Failure(reader, "Page ${page.index + 1} didn’t load", image.message, image.action) { images.retry(page.index) }
            }
            PageImage.Loading -> Box(Modifier.fillMaxSize().background(Shiori.colors.surface)) { Loading("Loading page ${page.index + 1}") }
        }
    }
}

/** The part of the image on screen, with [room] around it; null when the page is sharp as it is. */
private fun detailOf(image: PageImage.Ready, rect: IntRect, zoom: Zoom, view: IntSize, room: Float): ImagePart? {
    if (!zoom.isZoomed || image.bitmap.width >= image.size.width) return null
    val visible = Rect(
        left = (-view.width * room - zoom.pan.x) / zoom.scale,
        top = (-view.height * room - zoom.pan.y) / zoom.scale,
        right = (view.width * (1 + room) - zoom.pan.x) / zoom.scale,
        bottom = (view.height * (1 + room) - zoom.pan.y) / zoom.scale,
    ).intersect(rect.toRect())
    if (visible.width <= 0f || visible.height <= 0f) return null
    val x = image.size.width / rect.width.toFloat()
    val y = image.size.height / rect.height.toFloat()
    val part = Rect((visible.left - rect.left) * x, (visible.top - rect.top) * y, (visible.right - rect.left) * x, (visible.bottom - rect.top) * y)
        .roundToIntRect()
        .intersect(IntRect(IntOffset.Zero, image.size))
    if (part.width <= 0 || part.height <= 0) return null
    val limit = 2f * view.width * view.height
    var sample = 1
    while (part.width.toFloat() / sample * (part.height.toFloat() / sample) > limit) sample *= 2
    // Nothing gained over the page as it is.
    if (image.size.width / sample <= image.bitmap.width) return null
    return ImagePart(part, sample)
}
