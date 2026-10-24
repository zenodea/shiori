package shiori.app

import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image as SkiaImage
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals

class CoverImageLoaderTest {
    @TempDir
    lateinit var temporaryDirectory: Path

    @Test
    fun downsampledCoverIsBoundedByRequestedDisplayPixelsAndStoredAsJpeg() = runBlocking {
        val source = solidPng(width = 400, height = 800)
        val loader = CoverImageLoader(
            cacheDirectory = temporaryDirectory.resolve("covers"),
            fetchImage = { source },
        )

        val bitmap = loader.load("https://covers.test/large.png", maxWidthPx = 80, maxHeightPx = 80)

        assertEquals(40, bitmap.width)
        assertEquals(80, bitmap.height)
        val cachedFile = Files.list(temporaryDirectory.resolve("covers")).use { it.findFirst().orElseThrow() }
        val jpegHeader = Files.readAllBytes(cachedFile).take(2)
        assertEquals(listOf(0xff, 0xd8), jpegHeader.map { it.toInt() and 0xff })
    }

    @Test
    fun memoryCacheEvictsLeastRecentlyUsedSmallBitmaps() = runBlocking {
        val source = solidPng(width = 400, height = 800)
        val loader = CoverImageLoader(
            cacheDirectory = temporaryDirectory.resolve("memory-covers"),
            fetchImage = { source },
            maxMemoryBytes = 26_000,
            maxDiskBytes = 10_000_000,
        )

        loader.load("https://covers.test/a", 40, 80)
        loader.load("https://covers.test/b", 40, 80)
        loader.load("https://covers.test/a", 40, 80)
        loader.load("https://covers.test/c", 40, 80)

        assertTrue(loader.hasMemoryCached("https://covers.test/a", 40, 80))
        assertFalse(loader.hasMemoryCached("https://covers.test/b", 40, 80))
        assertTrue(loader.hasMemoryCached("https://covers.test/c", 40, 80))
        assertEquals(2, loader.memoryCacheEntryCount)
    }

    @Test
    fun diskCacheEvictsLeastRecentlyUsedJpegsAtItsConfiguredLimit() = runBlocking {
        val source = solidPng(width = 400, height = 800)
        val probeDirectory = temporaryDirectory.resolve("probe")
        CoverImageLoader(probeDirectory, fetchImage = { source }, maxMemoryBytes = 0).load("probe", 40, 80)
        val jpegSize = Files.list(probeDirectory).use { paths -> Files.size(paths.findFirst().orElseThrow()) }
        val cacheDirectory = temporaryDirectory.resolve("disk-covers")
        val fetchCount = AtomicInteger()
        val loader = CoverImageLoader(
            cacheDirectory = cacheDirectory,
            fetchImage = { fetchCount.incrementAndGet(); source },
            maxMemoryBytes = 0,
            maxDiskBytes = jpegSize * 2,
        )

        loader.load("https://covers.test/a", 40, 80)
        loader.load("https://covers.test/b", 40, 80)
        loader.load("https://covers.test/a", 40, 80)
        loader.load("https://covers.test/c", 40, 80)
        val cachedBytes = Files.list(cacheDirectory).use { paths -> paths.mapToLong { Files.size(it) }.sum() }
        loader.load("https://covers.test/b", 40, 80)

        assertTrue(cachedBytes <= jpegSize * 2)
        assertEquals(4, fetchCount.get(), "The least-recently-used disk entry should be fetched again after eviction")
    }

    private fun solidPng(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap()
        check(bitmap.allocN32Pixels(width, height, true))
        Canvas(bitmap).use { it.clear(0xffbb5474.toInt()) }
        return try {
            SkiaImage.makeFromBitmap(bitmap).use { image ->
                image.encodeToData(EncodedImageFormat.PNG)?.use { it.bytes }
                    ?: error("Skia could not encode the test image")
            }
        } finally {
            bitmap.close()
        }
    }
}
