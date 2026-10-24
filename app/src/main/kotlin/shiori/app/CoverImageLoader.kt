package shiori.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.FileTime
import java.net.URI
import java.security.MessageDigest
import java.util.LinkedHashMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Loads small cover/icon bitmaps and keeps the full response bytes out of the application cache. */
internal class CoverImageLoader(
    private val cacheDirectory: Path,
    private val fetchImage: suspend (String) -> ByteArray,
    private val maxMemoryBytes: Long = DEFAULT_MEMORY_CACHE_BYTES,
    private val maxDiskBytes: Long = DEFAULT_DISK_CACHE_BYTES,
    parallelLoads: Int = DEFAULT_PARALLEL_LOADS,
) {
    private val permits = Semaphore(parallelLoads.also { require(it > 0) })
    // Source avatars share the same global bound but never occupy more than one slot ahead of visible covers.
    private val sourceIconPermits = Semaphore(1)
    private val diskMutex = Mutex()
    private val memoryLock = Any()
    private val memoryImages = LinkedHashMap<String, ImageBitmap>(16, 0.75f, true)
    private var memoryBytes = 0L
    private var lastDiskAccessMillis = 0L

    internal val memoryCacheEntryCount: Int
        get() = synchronized(memoryLock) { memoryImages.size }

    internal fun hasMemoryCached(imageUrl: String, maxWidthPx: Int, maxHeightPx: Int): Boolean =
        synchronized(memoryLock) { cacheKey(imageUrl, maxWidthPx, maxHeightPx) in memoryImages }

    suspend fun load(
        imageUrl: String,
        maxWidthPx: Int,
        maxHeightPx: Int,
        sourceIcon: Boolean = false,
    ): ImageBitmap {
        require(imageUrl.isNotBlank())
        require(maxWidthPx > 0 && maxHeightPx > 0)
        val key = cacheKey(imageUrl, maxWidthPx, maxHeightPx)
        memoryImage(key)?.let { return it }
        return if (sourceIcon) {
            sourceIconPermits.withPermit { loadMissingImage(key, imageUrl, maxWidthPx, maxHeightPx) }
        } else {
            loadMissingImage(key, imageUrl, maxWidthPx, maxHeightPx)
        }
    }

    private suspend fun loadMissingImage(key: String, imageUrl: String, maxWidthPx: Int, maxHeightPx: Int): ImageBitmap =
        permits.withPermit {
            memoryImage(key)?.let { return@withPermit it }
            readDiskImage(key)?.let { cached ->
                cacheImage(key, cached)
                return@withPermit cached
            }
            val originalBytes = fetchImage(imageUrl)
            val processed = withContext(Dispatchers.Default) {
                downsample(originalBytes, maxWidthPx, maxHeightPx)
            }
            writeDiskImage(key, processed.jpegBytes)
            cacheImage(key, processed.image)
            processed.image
        }

    private fun memoryImage(key: String): ImageBitmap? = synchronized(memoryLock) { memoryImages[key] }

    private fun cacheImage(key: String, image: ImageBitmap) {
        val size = image.width.toLong() * image.height * BYTES_PER_PIXEL
        if (size > maxMemoryBytes || maxMemoryBytes <= 0L) return
        synchronized(memoryLock) {
            memoryImages.remove(key)?.let { previous -> memoryBytes -= imageBytes(previous) }
            memoryImages[key] = image
            memoryBytes += size
            val iterator = memoryImages.entries.iterator()
            while (memoryBytes > maxMemoryBytes && iterator.hasNext()) {
                val eldest = iterator.next().value
                memoryBytes -= imageBytes(eldest)
                iterator.remove()
            }
        }
    }

    private fun imageBytes(image: ImageBitmap): Long = image.width.toLong() * image.height * BYTES_PER_PIXEL

    private suspend fun readDiskImage(key: String): ImageBitmap? = diskMutex.withLock {
        withContext(Dispatchers.IO) {
            val path = cachePath(key)
            if (!Files.isRegularFile(path)) return@withContext null
            runCatching {
                val image = SkiaImage.makeFromEncoded(Files.readAllBytes(path))
                touchDiskFile(path)
                image.toComposeImageBitmap()
            }.onFailure { Files.deleteIfExists(path) }.getOrNull()
        }
    }

    private suspend fun writeDiskImage(key: String, bytes: ByteArray) = diskMutex.withLock {
        withContext(Dispatchers.IO) {
            if (maxDiskBytes <= 0L) return@withContext
            Files.createDirectories(cacheDirectory)
            val destination = cachePath(key)
            val temporary = destination.resolveSibling("${destination.fileName}.part")
            try {
                Files.write(temporary, bytes)
                try {
                    Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING)
                }
                touchDiskFile(destination)
                evictDiskEntries()
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }

    private fun touchDiskFile(path: Path) {
        if (lastDiskAccessMillis == 0L && Files.isDirectory(cacheDirectory)) {
            lastDiskAccessMillis = Files.list(cacheDirectory).use { paths ->
                paths.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jpg") }
                    .mapToLong { Files.getLastModifiedTime(it).toMillis() }
                    .max()
                    .orElse(0L)
            }
        }
        val previousTimestamp = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L)
        lastDiskAccessMillis = maxOf(System.currentTimeMillis(), lastDiskAccessMillis + 1, previousTimestamp + 1)
        Files.setLastModifiedTime(path, FileTime.fromMillis(lastDiskAccessMillis))
    }

    private fun evictDiskEntries() {
        val entries = Files.list(cacheDirectory).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".jpg") }
                .map { path -> path to Files.size(path) }
                .sorted(compareBy<Pair<Path, Long>> { Files.getLastModifiedTime(it.first).toMillis() }.thenBy { it.first.fileName.toString() })
                .toList()
        }
        var totalBytes = entries.sumOf { it.second }
        for ((path, size) in entries) {
            if (totalBytes <= maxDiskBytes) break
            Files.deleteIfExists(path)
            totalBytes -= size
        }
    }

    private fun cachePath(key: String): Path = cacheDirectory.resolve("$key.jpg")

    private fun cacheKey(imageUrl: String, width: Int, height: Int): String {
        val uri = runCatching { URI(imageUrl) }.getOrNull()
        val host = uri?.host?.removeSurrounding("[", "]")?.lowercase()
        val stableUrl = uri?.takeIf { host == "127.0.0.1" || host == "localhost" || host == "::1" }
            ?.let { localUri -> "suwayomi-local://${localUri.rawPath.orEmpty()}" + localUri.rawQuery?.let { "?$it" }.orEmpty() }
            ?: imageUrl
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$stableUrl\n$width\n$height".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun downsample(encodedBytes: ByteArray, maxWidthPx: Int, maxHeightPx: Int): ProcessedImage {
        val source = SkiaImage.makeFromEncoded(encodedBytes)
        try {
            val scale = minOf(1.0, maxWidthPx.toDouble() / source.width, maxHeightPx.toDouble() / source.height)
            val width = (source.width * scale).toInt().coerceAtLeast(1)
            val height = (source.height * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap()
            check(bitmap.allocN32Pixels(width, height, true)) { "Skia could not allocate a cover bitmap" }
            val scaledImage = try {
                Canvas(bitmap).use { canvas ->
                    canvas.clear(OPAQUE_WHITE)
                    canvas.drawImageRect(
                        source,
                        Rect.makeWH(source.width.toFloat(), source.height.toFloat()),
                        Rect.makeWH(width.toFloat(), height.toFloat()),
                        SamplingMode.MITCHELL,
                        Paint(),
                        true,
                    )
                }
                SkiaImage.makeFromBitmap(bitmap)
            } finally {
                bitmap.close()
            }
            val jpeg = scaledImage.encodeToData(EncodedImageFormat.JPEG, JPEG_QUALITY)
                ?.use { data -> data.bytes }
                ?: error("Skia could not encode a cover thumbnail")
            return ProcessedImage(scaledImage.toComposeImageBitmap(), jpeg)
        } finally {
            source.close()
        }
    }

    private data class ProcessedImage(val image: ImageBitmap, val jpegBytes: ByteArray)

    private companion object {
        const val BYTES_PER_PIXEL = 4L
        const val JPEG_QUALITY = 82
        const val OPAQUE_WHITE = -1
        const val DEFAULT_PARALLEL_LOADS = 6
        const val DEFAULT_MEMORY_CACHE_BYTES = 24L * 1024 * 1024
        const val DEFAULT_DISK_CACHE_BYTES = 50L * 1024 * 1024
    }
}
