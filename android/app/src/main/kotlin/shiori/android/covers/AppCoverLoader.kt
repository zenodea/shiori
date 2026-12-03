package shiori.android.covers

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import shiori.android.design.parts.CoverLoader
import shiori.android.design.parts.CoverSource
import shiori.core.Manga
import java.io.File

/** Covers from disk or from the source, scaled down and kept in memory (an eighth of the heap). */
class AppCoverLoader(private val fetch: suspend (Manga) -> ByteArray) : CoverLoader {
    private val cache = object : LruCache<Any, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: Any, value: Bitmap): Int = value.allocationByteCount / 1024
    }
    private val permits = Semaphore(4)

    override fun cached(source: CoverSource): ImageBitmap? = source.key()?.let(cache::get)?.asImageBitmap()

    override suspend fun load(source: CoverSource, widthPx: Int): ImageBitmap? {
        val key = source.key() ?: return null
        return permits.withPermit {
            cached(source) ?: try {
                withContext(Dispatchers.IO) {
                    val bytes = source.file?.let(::File)?.takeIf { it.isFile && it.length() <= MAX_IMAGE_BYTES }?.readBytes()
                        ?: (source.remote as? Manga)?.let { fetch(it) }
                    // Covers are shown at several sizes; never below 320px so one copy serves them all.
                    bytes?.let { decodeSmall(it, maxOf(widthPx, 320)) }
                }?.also { cache.put(key, it) }?.asImageBitmap()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // No cover is fine: the letter tile stays.
                null
            } catch (_: OutOfMemoryError) {
                null
            }
        }
    }

    // A saved cover never replaces a different one at the same path while the app is open.
    private fun CoverSource.key(): Any? = file ?: (remote as? Manga)?.let { it.sourceId to it.coverUrl }
}
