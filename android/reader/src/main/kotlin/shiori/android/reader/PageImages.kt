package shiori.android.reader

import androidx.compose.ui.unit.IntOffset
import android.os.Process
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

internal sealed interface PageImage {
    data object Loading : PageImage
    data class Failed(val message: String, val action: ReaderAction? = null, val damaged: Boolean = false) : PageImage
    class Ready(val size: IntSize, val bitmap: ImageBitmap, val box: IntSize, val trimmed: Boolean = false) : PageImage
}

private const val MAX_ENCODED_BYTES = 32_000_000

/** How often a failed page is asked for again because other pages load. */
private const val MAX_FOLLOW_UPS = 3

/**
 * The images of one chapter. Only the pages asked for with [show] are held, each at the size it is
 * shown, so memory does not grow with the chapter. Use it on the main thread.
 */
@Stable
internal class PageImages(private val pages: List<ReaderPage>, private val content: ReaderContent, parent: CoroutineScope) {
    private val scope = CoroutineScope(parent.coroutineContext + Job(parent.coroutineContext.job))
    private val images = mutableStateMapOf<Int, PageImage>()
    private val knownSizes = mutableStateMapOf<Int, IntSize>()
    private val jobs = HashMap<Int, Job>()
    private val encoded = LinkedHashMap<Int, ByteArray>(16, 0.75f, true)
    private var box: (IntSize) -> IntSize = { it }
    /** Where the shown part of an image is in the whole one, and how large that is. */
    private val origins = HashMap<Int, Pair<IntOffset, IntSize>>()

    /** Set before [show]. */
    var trim = false
    private var current = IntRange.EMPTY
    private var wanted = emptyList<Int>()
    private val followUps = HashMap<Int, Int>()

    operator fun get(index: Int): PageImage = images[index] ?: PageImage.Loading

    /** Kept after the page itself is dropped: the pairing of pages depends on it. */
    fun sizeOf(index: Int): IntSize? = knownSizes[index]

    /**
     * Loads [wanted] (most urgent first), keeps what is loaded of [keep] and drops everything else.
     * A page that failed gets another try when it becomes one of [current].
     */
    fun show(current: IntRange, wanted: List<Int>, keep: IntRange, box: (IntSize) -> IntSize) {
        val before = this.current
        this.current = current
        this.wanted = wanted
        this.box = box
        (images.keys + jobs.keys).filter { it !in keep && it !in wanted }.forEach(::drop)
        wanted.filter { it in pages.indices }.forEach { index ->
            val image = images[index]
            val done = when (image) {
                is PageImage.Ready -> image.box == box(image.size) && image.trimmed == trim
                is PageImage.Failed -> image.damaged || index !in current || index in before
                else -> false
            }
            if (!done && jobs[index]?.isActive != true) load(index)
        }
    }

    fun forgetCurrent() {
        current = IntRange.EMPTY
    }

    /** A page came through, so others may too. */
    private fun followUp() = wanted.forEach { index ->
        val image = images[index]
        val times = followUps[index] ?: 0
        if (image is PageImage.Failed && !image.damaged && times < MAX_FOLLOW_UPS && jobs[index]?.isActive != true) {
            followUps[index] = times + 1
            load(index)
        }
    }

    /** Whatever waits for a network that is gone, or failed without one. */
    fun networkReturned() = wanted.forEach { index ->
        val image = images[index]
        if (image is PageImage.Ready || (image as? PageImage.Failed)?.damaged == true) return@forEach
        jobs[index]?.cancel()
        load(index)
    }

    fun retry(index: Int) {
        encoded.remove(index)
        followUps.remove(index)
        load(index)
    }

    /** Gives back all memory except the pages in [visible]. */
    fun trim(visible: IntRange) {
        encoded.clear()
        (images.keys + jobs.keys).filter { it !in visible }.forEach(::drop)
    }

    fun close() = scope.cancel()

    /** A sharper version of one part of a page, for zooming. */
    suspend fun detail(index: Int, size: IntSize, part: IntRect, sample: Int): ImageBitmap? = try {
        val bytes = bytes(index)
        val origin = origins[index]
        decoding { PageDecoder.region(bytes, origin?.second ?: size, part.translate(origin?.first ?: IntOffset.Zero), sample) }?.asImageBitmap()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun drop(index: Int) {
        jobs.remove(index)?.cancel()
        images.remove(index)
        followUps.remove(index)
    }

    private fun load(index: Int) {
        if (images[index] !is PageImage.Ready) images[index] = PageImage.Loading
        jobs[index] = scope.launch {
            try {
                val loaded = index !in encoded
                val bytes = bytes(index)
                val wanted = box
                val trimmed = trim
                val page = decoding { PageDecoder.decode(bytes, wanted, trimmed) }
                origins[index] = page.offset to page.whole
                knownSizes[index] = page.size
                images[index] = PageImage.Ready(page.size, page.bitmap.asImageBitmap(), wanted(page.size), trimmed)
                // The window may have changed meanwhile.
                if (box(page.size) != wanted(page.size) || trim != trimmed) load(index)
                followUps.remove(index)
                if (loaded) followUp()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: DamagedImageException) {
                images[index] = PageImage.Failed("The image of this page is damaged.", damaged = true)
            } catch (error: Exception) {
                images[index] = PageImage.Failed(content.describe(error), content.actionFor(error))
            }
        }
    }

    private suspend fun bytes(index: Int): ByteArray {
        encoded[index]?.let { return it }
        val bytes = withContext(Dispatchers.IO) { content.loadImage(pages[index]) }
        if (bytes.size > MAX_ENCODED_BYTES) return bytes
        encoded[index] = bytes
        while (encoded.values.sumOf { it.size } > MAX_ENCODED_BYTES) encoded.remove(encoded.keys.first())
        return bytes
    }

    private suspend fun <T> decoding(block: () -> T): T = withContext(decoder) { block() }

    private companion object {
        /** A large page needs a lot of memory while it is decoded, so only two at a time; drawing goes before decoding. */
        val decoder = Executors.newFixedThreadPool(2) { work ->
            Thread({
                Process.setThreadPriority(5 * Process.THREAD_PRIORITY_LESS_FAVORABLE)
                work.run()
            }, "page-decoder").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
