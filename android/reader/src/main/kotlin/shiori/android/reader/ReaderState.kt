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

/** A chapter beside the open one, ready to slide in. */
internal class Neighbour(val id: String, val images: PageImages, val count: Int)

/** How far a drag past the first or last page moves it. */
private const val RUBBER_BAND = 0.25f
private const val LAST_PAGE = Int.MAX_VALUE

/** This many pages before the end the next chapter is prepared. */
private const val AHEAD_FROM = 4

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
            if (value.strip > 0 && count > 0) page = page.coerceIn(0, count - 1)
            // Where a single page starts says nothing about which pages belong together.
            if (pairing) pin()
        }
    var rightToLeft by mutableStateOf(true)
    var reducedMotion = false
    var trimMargins by mutableStateOf(false)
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

    data class Position(val chapterId: String, val pages: IntRange, val count: Int)

    /** Null while no page is on screen. */
    val position: Position? by derivedStateOf { chapter?.takeIf { showsPages }?.let { Position(it.id, visiblePages, count) } }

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

    // The long strip

    /** What moves the strip; null while there is none. */
    interface StripMotion {
        fun canScroll(forward: Boolean): Boolean
        fun scroll(forward: Boolean)
        fun jumpTo(page: Int)
    }

    var strip: StripMotion? by mutableStateOf(null)
    val scrolls: Boolean get() = frame.strip > 0

    private class StripPlace(val key: Any?, val page: Int, val top: Int, val fraction: Float)

    private var stripPlace: StripPlace? = null
    private var stripPages by mutableStateOf<IntRange?>(null)

    /** The page at the upper edge and how much of it is above, 0..1. */
    val stripStart: Pair<Int, Float>
        get() = stripPlace?.takeIf { it.key == loadKey && it.page == page }?.let { it.top to it.fraction } ?: (page to 0f)

    /** [middle] is the page that counts as the current one, [shown] are all on screen. */
    fun scrolled(top: Int, fraction: Float, middle: Int, shown: IntRange) {
        page = middle
        stripPages = shown
        stripPlace = StripPlace(loadKey, middle, top, fraction)
    }

    // Moving

    private fun sheetBeside(forward: Boolean): IntRange? = if (count == 0) null else sheets.getOrNull(index + if (forward) 1 else -1)

    /** How far the sheets are from where they rest, in px. */
    var offset by mutableFloatStateOf(0f)
        private set
    private var settling: Job? = null

    fun canTurn(forward: Boolean): Boolean = strip?.canScroll(forward) == true || !scrolls && sheetBeside(forward) != null || neighbour(forward) != null

    /** Shows the next or previous sheet. Past the ends it opens the neighbouring chapter. */
    fun turn(forward: Boolean, velocity: Float = 0f) {
        if (load !is ChapterLoad.Ready) return settle(velocity)
        if (scrolls) return strip?.scroll(forward) ?: Unit
        val target = sheetBeside(forward)
        if (target != null && peek(target) != null && adopt(forward)) {
            // The next chapter was ready: it slides in like any page.
        } else if (target != null) {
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
        strip?.jumpTo(page)
    }

    fun openChapter(id: String) = open(id, 0)

    private fun openNeighbour(forward: Boolean): Boolean {
        val target = neighbour(forward) ?: return false
        if (adopt(forward)) return true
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
        if (scrolls) return
        offset = direction * (if (forward) frame.size.width else -frame.size.width).toFloat()
        settle(0f)
    }

    private fun open(id: String, startPage: Int) {
        if (id == chapter?.id && load is ChapterLoad.Ready) return jumpTo(startPage)
        stopSettling()
        offset = 0f
        drop()
        dropNeighbours()
        zooms.clear()
        stripPages = null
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
                content.opened(id)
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
        aheadTried = null
        ahead?.images?.networkReturned()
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
    fun showWindow(window: LoadWindow) {
        window.images?.trim = window.trim
        window.images?.show(window.current, window.wanted, window.keep, window.frame::box)
        showNeighbours()
        prepareAhead()
    }

    data class LoadWindow(val images: PageImages?, val current: IntRange, val wanted: List<Int>, val keep: IntRange, val frame: ReaderFrame, val trim: Boolean)

    // The chapters beside this one

    /** The next chapter, once the end is near, and the one that was just left. */
    private var ahead by mutableStateOf<Neighbour?>(null)
    private var behind by mutableStateOf<Neighbour?>(null)
    private var aheadJob: Job? = null
    private var aheadTried: String? = null

    /** The neighbouring chapter's pages where they belong, so a chapter turns like a page. */
    fun peek(sheet: IntRange): Pair<Neighbour, IntRange>? = when {
        count == 0 -> null
        sheet.first < 0 -> behind?.takeIf { it.id == neighbour(forward = false)?.id }?.let { it to lastSheet(it) }
        sheet.first >= count -> ahead?.takeIf { it.id == neighbour(forward = true)?.id }?.let { it to 0..0 }
        else -> null
    }

    private fun lastSheet(chapter: Neighbour) = sheets(chapter.count, frame.isSpread, -1) { chapter.images.sizeOf(it)?.isLandscape == true }.last()

    /** Loads the next chapter's first pages when the end of this one is near. */
    fun prepareAhead() {
        if (load !is ChapterLoad.Ready || count == 0 || visiblePages.last < count - AHEAD_FROM) return
        val next = neighbour(forward = true) ?: return
        if (ahead?.id == next.id || aheadTried == next.id) return
        aheadTried = next.id
        aheadJob?.cancel()
        ahead?.images?.close()
        ahead = null
        aheadJob = scope.launch {
            try {
                val pages = content.loadPages(next.id)
                if (pages.isNotEmpty()) ahead = Neighbour(next.id, PageImages(pages, content, scope), pages.size)
                showNeighbours()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The sheet at the end offers the chapter, and says what is wrong when it is opened.
            }
        }
    }

    private fun showNeighbours() {
        ahead?.let {
            it.images.trim = trimMargins && !scrolls
            it.images.show(0..0, (0..2).filter { page -> page < it.count }, 0..2, frame::box)
        }
        behind?.let {
            val last = lastSheet(it)
            it.images.trim = trimMargins && !scrolls
            it.images.show(last, last.toList(), last, frame::box)
        }
    }

    /** Makes the prepared chapter the open one, and keeps this one beside it. */
    private fun adopt(forward: Boolean): Boolean {
        val next = (if (forward) ahead else behind)?.takeIf { it.id == neighbour(forward)?.id } ?: return false
        val left = (load as? ChapterLoad.Ready)?.let { Neighbour(chapter?.id ?: return false, it.images, it.count) } ?: return false
        loading?.cancel()
        aheadJob?.cancel()
        val start = if (forward) 0 else lastSheet(next).first
        if (forward) {
            behind?.images?.close()
            behind = left
            ahead = null
            aheadTried = null
        } else {
            ahead?.images?.close()
            ahead = left
            behind = null
            aheadTried = left.id
        }
        zooms.clear()
        stripPages = null
        wantedChapter = next.id
        attempt++
        loadedKey = loadKey
        load = ChapterLoad.Ready(next.images, next.count)
        page = start
        pinned = start
        content.opened(next.id)
        return true
    }

    private fun dropNeighbours() {
        aheadJob?.cancel()
        ahead?.images?.close()
        behind?.images?.close()
        ahead = null
        behind = null
        aheadTried = null
    }

    val loadWindow: LoadWindow by derivedStateOf {
        if (scrolls && count > 0) {
            val shown = stripPages ?: visiblePages
            val wanted = shown + (shown.last + 1..shown.last + 4) + (shown.first - 1)
            // Cut margins would leave the parts of a strip with different widths.
            return@derivedStateOf LoadWindow(images, shown, wanted.filter { it in 0 until count }, shown.first - 3..shown.last + 6, frame, trim = false)
        }
        val around = if (count == 0) emptyList() else listOf(0, 1, 2, -1).mapNotNull { sheets.getOrNull(index + it) }
        val near = if (count == 0) sheets else (-2..2).mapNotNull { sheets.getOrNull(index + it) }
        LoadWindow(images, visiblePages, around.flatten().filter { it in 0 until count }, near.minOf { it.first }..near.maxOf { it.last }, frame, trimMargins)
    }

    /** Asked by the system to give back memory. Neighbours load again with the next page turn. */
    fun trimMemory() {
        behind?.images?.close()
        behind = null
        images?.trim(visiblePages)
    }

    /** The reader comes (back) on screen: pages that failed get another try. */
    fun showAgain() = images?.forgetCurrent()

    private fun drop() {
        loading?.cancel()
        images?.close()
        load = ChapterLoad.Loading
    }

    fun close() {
        drop()
        dropNeighbours()
        scope.cancel()
    }
}
