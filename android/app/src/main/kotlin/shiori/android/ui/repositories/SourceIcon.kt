package shiori.android.ui.repositories

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import shiori.android.design.parts.LetterTile
import shiori.android.design.parts.Radius
import shiori.android.design.theme.Shiori
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** Extension icons: https only, small, kept in memory and in the cache folder. */
class IconLoader(private val directory: File, private val fetch: (String) -> ByteArray = ::download) {
    private val memory = LruCache<String, Bitmap>(300)
    private val permits = Semaphore(4)

    fun cached(url: String?): ImageBitmap? = url?.let(memory::get)?.asImageBitmap()

    suspend fun load(url: String?): ImageBitmap? {
        if (url == null || !url.startsWith("https://")) return null
        cached(url)?.let { return it }
        // Rows that only fly past ask for nothing.
        delay(120)
        return try {
            permits.withPermit { runInterruptible(Dispatchers.IO) { read(url) } }?.also { memory.put(url, it) }?.asImageBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    private fun read(url: String): Bitmap? {
        val file = File(directory, MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })
        val fresh = file.isFile && System.currentTimeMillis() - file.lastModified() < TimeUnit.DAYS.toMillis(30)
        val bytes = if (fresh) file.readBytes() else fetch(url)
        val bitmap = decode(bytes)
        if (bitmap == null) file.delete() else if (!fresh) {
            directory.mkdirs()
            val part = File.createTempFile("icon", null, directory)
            part.writeBytes(bytes)
            if (!part.renameTo(file)) part.delete()
        }
        return bitmap
    }

    private fun decode(bytes: ByteArray): Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (size.outWidth <= 0) return null
        var sample = 1
        while (size.outWidth / (sample * 2) >= 144) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    companion object {
        private const val MAX_BYTES = 512 * 1024

        @Volatile private var instance: IconLoader? = null

        fun get(context: Context): IconLoader = instance ?: synchronized(this) {
            instance ?: IconLoader(File(context.cacheDir, "icons")).also { instance = it }
        }

        private fun download(url: String): ByteArray {
            val connection = URL(url).openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("User-Agent", "Shiori")
                if (connection.responseCode != 200) throw IOException("No icon")
                return connection.inputStream.use { input ->
                    val bytes = ByteArray(MAX_BYTES + 1)
                    var size = 0
                    while (size < bytes.size) {
                        val read = input.read(bytes, size, bytes.size - size)
                        if (read < 0) break
                        size += read
                    }
                    if (size > MAX_BYTES) throw IOException("Icon too large")
                    bytes.copyOf(size)
                }
            } finally {
                connection.disconnect()
            }
        }
    }
}

/** Null means the app's own loader; tests pass another. */
val LocalIconLoader = staticCompositionLocalOf<IconLoader?> { null }

/** The extension's icon, enlarged so a baked-in white border never shows; its first letter until then. Decorative. */
@Composable
fun SourceIcon(name: String, url: String?, modifier: Modifier = Modifier, size: Dp = 28.dp, onAccent: Boolean = false) {
    val context = LocalContext.current
    val loader = LocalIconLoader.current ?: IconLoader.get(context)
    val icon by produceState(loader.cached(url), url, loader) { value = loader.load(url) }
    Box(modifier.size(size).clip(Radius.tile)) {
        when (val image = icon) {
            // One of the tile colors is the window's own.
            null -> LetterTile(name, Modifier.border(1.dp, if (onAccent) Color.Transparent else Shiori.colors.divider, Radius.tile), size, onAccent)
            else -> Image(image, null, Modifier.size(size).scale(1.4f), contentScale = ContentScale.Crop)
        }
    }
}
