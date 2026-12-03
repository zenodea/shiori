package shiori.android.covers

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import shiori.android.design.parts.CoverLoader
import shiori.android.design.parts.CoverSource
import shiori.core.Manga
import shiori.engine.EngineError
import shiori.engine.EngineException
import java.io.File

/** Covers from disk or from the source, scaled down and kept in memory (an eighth of the heap). */
class AppCoverLoader(private val disk: CoverDisk? = null, private val fetch: suspend (Manga) -> ByteArray) : CoverLoader {
    /** [whole]: there is no larger one to be had. */
    private class Copy(val bitmap: Bitmap, val whole: Boolean)

    private val cache = object : LruCache<Any, Copy>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: Any, value: Copy): Int = value.bitmap.allocationByteCount / 1024
    }
    private val permits = Semaphore(8)

    /** Covers that are being fetched or wait for their turn. */
    private val fetching = MutableStateFlow(0)

    override suspend fun awaitIdle() {
        fetching.first { it == 0 }
    }

    override fun cached(source: CoverSource): ImageBitmap? = source.key()?.let(cache::get)?.bitmap?.asImageBitmap()

    override suspend fun load(source: CoverSource, widthPx: Int): ImageBitmap? {
        val key = source.key() ?: return null
        // Covers are shown at several sizes; never below 320px so one copy serves the lists.
        val width = maxOf(widthPx, 320)
        var wait = FIRST_RETRY_MS
        val remote = source.remote as? Manga
        val diskKey = remote?.coverUrl?.let { "${remote.sourceId} $it" }
        withContext(Dispatchers.IO) { diskKey?.let { disk?.read(it) }?.let { keep(key, it, width) } }?.let { return it.asImageBitmap() }
        while (true) {
            fetching.update { it + 1 }
            val failure = try { permits.withPermit {
                enough(key, width)?.let { return it.asImageBitmap() }
                try {
                    return withContext(Dispatchers.IO) {
                        val bytes = source.file?.let(::File)?.takeIf { it.isFile && it.length() <= MAX_IMAGE_BYTES }?.readBytes()
                            ?: remote?.let { manga -> fetch(manga).also { if (diskKey != null && isSane(it)) disk?.write(diskKey, it) } }
                        bytes?.let { keep(key, it, width) }?.asImageBitmap()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    failure
                } catch (_: OutOfMemoryError) {
                    return null
                }
            } } finally {
                fetching.update { it - 1 }
            }
            // No cover is fine: the letter tile stays. Only an outage is worth waiting for.
            if ((failure as? EngineException)?.error != EngineError.NetworkUnavailable || wait > LAST_RETRY_MS) return null
            delay(wait)
            wait *= 2
        }
    }

    private fun keep(key: Any, bytes: ByteArray, width: Int): Bitmap? = decodeSmall(bytes, width)?.also {
        cache.put(key, Copy(it, whole = it.width < width || it.width == saneSize(bytes)?.width))
    }

    private fun enough(key: Any, width: Int): Bitmap? = cache.get(key)?.takeIf { it.whole || it.bitmap.width >= width }?.bitmap

    // A saved cover never replaces a different one at the same path while the app is open.
    private fun CoverSource.key(): Any? = file ?: (remote as? Manga)?.let { it.sourceId to it.coverUrl }

    private companion object {
        // About a minute and a half in all; after that, scrolling or coming back asks again.
        const val FIRST_RETRY_MS = 3_000L
        const val LAST_RETRY_MS = 48_000L
    }
}
