package shiori.android.reader

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.IntRect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import shiori.android.design.motion.Motion
import kotlin.math.abs

internal sealed interface ChapterLoad {
    data object Loading : ChapterLoad
    data class Failed(val message: String, val action: ReaderAction?) : ChapterLoad
    data class Ready(val images: PageImages, val count: Int) : ChapterLoad
}

/** How far a drag past the first or last page moves it. */
private const val RUBBER_BAND = 0.25f
private const val LAST_PAGE = Int.MAX_VALUE

/**
 * What the reader shows and how it moves. Pages count from 0. Before the first page there is a
 * sheet that leads to the previous chapter (-1), after the last one a sheet that leads to the next.
 */
@Stable
internal class ReaderState(
    private val content: ReaderContent,
    startChapter: String?,
    startPage: Int,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Of the composition that shows the reader; null while there is none. */
    var animations: CoroutineScope? = null
    val mangaTitle: String get() = content.mangaTitle
    private var currentFrame by mutableStateOf(ReaderFrame(IntRect.Zero, null, null))
    var frame: ReaderFrame
        get() = currentFrame
        set(value) {
            if (value == currentFrame) return
            val pairing = value.isSpread != currentFrame.isSpread
            currentFrame = value
            // Where a single page starts says nothing about which pages belong together.
            if (pairing) pin()
        }
    var rightToLeft by mutableStateOf(true)
    var reducedMotion = false
    var chapters by mutableStateOf<List<ReaderChapter>?>(null)

    /** Null for the first chapter. */
    var wantedChapter by mutableStateOf(startChapter)
        private set
    var page by mutableIntStateOf(startPage)
        private set
    private var attempt by mutableIntStateOf(0)
    var load by mutableStateOf<ChapterLoad>(ChapterLoad.Loading)
        private set

    /** Null also when the wanted chapter is not among [chapters]. */
    val chapter: ReaderChapter? by derivedStateOf { chapters?.let { list -> if (wantedChapter == null) list.firstOrNull() else list.firstOrNull { it.id == wantedChapter } } }

    private val scanlators by derivedStateOf { chapters.orEmpty().scanlatorsOfRepeated() }
    val spokenChapter: String get() = chapter?.let { it.spoken(scanlators[it.id]) }.orEmpty()

    /** Changes when the pages have to be loaded (again). */
    val loadKey: Any? get() = chapter?.let { it.id to attempt }

    private val images: PageImages? get() = (load as? ChapterLoad.Ready)?.images
    val count: Int get() = (load as? ChapterLoad.Ready)?.count ?: 0

    fun neighbour(forward: Boolean): ReaderChapter? {
        val list = chapters ?: return null
        val id = chapter?.let { content.neighbour(it.id, forward) } ?: return null
        return list.firstOrNull { it.id == id }
    }

    // Sheets

    /** Where the current sheet starts, so it keeps its pages while others become known. -1 for no preference. */
    private var pinned by mutableIntStateOf(-1)

    val sheets: List<IntRange> by derivedStateOf {
        if (count == 0) return@derivedStateOf listOf(0..0)
        buildList {
            if (neighbour(forward = false) != null) add(-1..-1)
            addAll(sheets(count, frame.isSpread, pinned) { images?.sizeOf(it)?.isLandscape == true })
            add(count..count)
        }
    }
    val index: Int by derivedStateOf { sheets.indexOfFirst { page in it }.coerceAtLeast(0) }
    val sheet: IntRange get() = sheets[index]

    /** False while loading, after an error, and before the first or after the last page. */
    val showsPages: Boolean get() = sheet.first in 0 until count

    /** The pages on screen, or the nearest ones on the sheets before and after the pages. */
    val visiblePages: IntRange get() = if (count == 0) 0..0 else sheet.first.coerceIn(0, count - 1)..sheet.last.coerceIn(0, count - 1)

    fun place(sheet: IntRange): List<PlacedPage> = frame.place(sheet, rightToLeft) { images?.sizeOf(it) }

    /** The sheet after the current one is this far to the side, in widths. */
    val direction: Int get() = if (rightToLeft) -1 else 1

    private val zooms = HashMap<Int, Zoom>()
    fun zoom(sheet: IntRange): Zoom = zooms.getOrPut(sheet.first) { Zoom() }
    val zoom: Zoom get() = zoom(sheet)

    /** Pairs the pages from the beginning, then keeps the sheet with the current page. */
    private fun pin() {
        pinned = -1
        if (count > 0) pinned = sheet.first
    }

    // Moving

    private fun sheetBeside(forward: Boolean): IntRange? = if (count == 0) null else sheets.getOrNull(index + if (forward) 1 else -1)

    /** How far the sheets are from where they rest, in px. */
    var offset by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    fun canTurn(forward: Boolean): Boolean = sheetBeside(forward) != null || neighbour(forward) != null

    /** Shows the next or previous sheet. Past the ends it opens the neighbouring chapter. */
    fun turn(forward: Boolean, velocity: Float = 0f) {
        if (load !is ChapterLoad.Ready) return settle(velocity)
        val target = sheetBeside(forward)
        if (target != null) {
            page = target.first
            pinned = target.first
        } else if (!openNeighbour(forward)) {
            return settle(velocity)
        }
        val width = frame.size.width
        offset = (offset + direction * (if (forward) width else -width)).coerceIn(-1.5f * width, 1.5f * width)
        settle(velocity)
    }

    /** Shows the sheet with this page, without passing the ones between. */
    fun jumpTo(target: Int) {
        stopSettling()
        offset = 0f
        page = target.coerceIn(0, (count - 1).coerceAtLeast(0))
        pin()
        resetZooms()
    }

    fun openChapter(id: String) = open(id, 0)

    private fun openNeighbour(forward: Boolean): Boolean {
        val target = neighbour(forward) ?: return false
        open(target.id, if (forward) 0 else LAST_PAGE)
        return true
    }

    fun openNext() {
        if (openNeighbour(forward = true)) slideIn(forward = true)
    }

    fun openPrevious() {
        if (openNeighbour(forward = false)) slideIn(forward = false)
    }

    private fun slideIn(forward: Boolean) {
        offset = direction * (if (forward) frame.size.width else -frame.size.width).toFloat()
        settle(0f)
    }

    private fun open(id: String, startPage: Int) {
        if (id == chapter?.id && load is ChapterLoad.Ready) return jumpTo(startPage)
        stopSettling()
        offset = 0f
        drop()
        zooms.clear()
        wantedChapter = id
        page = startPage
        pinned = -1
        attempt++
    }

    private var dragStart = 0f
    private var dragged = 0f

    fun startDrag() {
        stopSettling()
        dragStart = if (offset == 0f || leadsToSheet(offset)) offset else offset / RUBBER_BAND
        dragged = 0f
    }

    fun dragBy(delta: Float) {
        dragged += delta
        val raw = dragStart + dragged
        offset = if (leadsToSheet(raw)) raw else raw * RUBBER_BAND
    }

    private fun leadsToSheet(offset: Float) = sheetBeside(forward = offset * direction < 0) != null

    /** [turnDistance] and [turnVelocity] decide whether the page turns. */
    fun endDrag(velocity: Float, turnDistance: Float, turnVelocity: Float) {
        val fast = abs(velocity) >= turnVelocity
        val way = if (fast) velocity else dragged
        val turns = if (fast) velocity * dragged >= 0 else abs(dragged) >= turnDistance
        if (turns) turn(forward = way * direction < 0, velocity) else settle(velocity)
    }

    private fun settle(velocity: Float) {
        stopSettling()
        val animations = animations
        if (reducedMotion || animations == null) {
            offset = 0f
            resetZooms()
            return
        }
        settling = animations.launch {
            val start = offset
            val spec = if (velocity == 0f) Motion.spec(Motion.PAGE_MS, false) else spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow, 0.5f)
            // Never beyond its place, however fast it was let go.
            animate(start, 0f, velocity, spec) { value, _ -> offset = if (start < 0) value.coerceAtMost(0f) else value.coerceAtLeast(0f) }
            resetZooms()
        }
    }

    /** The composition goes away: what moves comes to rest. */
    fun leave() {
        animations = null
        stopSettling()
        offset = 0f
        resetZooms()
    }

    private fun stopSettling() {
        settling?.cancel()
        settling = null
    }

    private fun resetZooms() {
        val current = zoom
        zooms.values.forEach { if (it !== current) it.reset() }
    }

    // Loading

    private var loadedKey: Any? = null
    private var loading: Job? = null

    /** Loads the pages of [chapter], unless that has been done. Call again when [loadKey] changes. */
    fun loadPages() {
        val id = chapter?.id ?: return
        if (loadKey == loadedKey) return
        loadedKey = loadKey
        drop()
        loading = scope.launch {
            try {
                val pages = content.loadPages(id)
                load = ChapterLoad.Ready(PageImages(pages, content, scope), pages.size)
                page = page.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                pin()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                load = ChapterLoad.Failed(content.describe(error), content.actionFor(error))
            }
        }
    }

    fun retry() {
        attempt++
    }

    private var returns = content.networkReturns.value

    /** Once for each time the network came back, also when that was while another screen was on top. */
    fun networkReturned(times: Int) {
        if (times == returns) return
        returns = times
        if (content.chaptersError.value != null) content.retryChapters()
        when (val load = load) {
            is ChapterLoad.Ready -> load.images.networkReturned()
            else -> retry()
        }
    }

    private var helping: Job? = null

    /** Does what helps after a failure, then [retry]. */
    fun help(action: ReaderAction, retry: () -> Unit) {
        if (helping?.isActive == true) return
        helping = scope.launch { if (action.run()) retry() }
    }

    /** Asks for the current sheet, the next two and the one before. Call again when [loadWindow] changes. */
    fun showWindow(window: LoadWindow) = window.images?.show(window.current, window.wanted, window.keep, window.frame::box)

    data class LoadWindow(val images: PageImages?, val current: IntRange, val wanted: List<Int>, val keep: IntRange, val frame: ReaderFrame)

    val loadWindow: LoadWindow by derivedStateOf {
        val around = if (count == 0) emptyList() else listOf(0, 1, 2, -1).mapNotNull { sheets.getOrNull(index + it) }
        val near = if (count == 0) sheets else (-2..2).mapNotNull { sheets.getOrNull(index + it) }
        LoadWindow(images, visiblePages, around.flatten().filter { it in 0 until count }, near.minOf { it.first }..near.maxOf { it.last }, frame)
    }

    /** Asked by the system to give back memory. Neighbours load again with the next page turn. */
    fun trimMemory() = images?.trim(visiblePages)

    /** The reader comes (back) on screen: pages that failed get another try. */
    fun showAgain() = images?.forgetCurrent()

    private fun drop() {
        loading?.cancel()
        images?.close()
        load = ChapterLoad.Loading
    }

    fun close() {
        drop()
        scope.cancel()
    }
}
