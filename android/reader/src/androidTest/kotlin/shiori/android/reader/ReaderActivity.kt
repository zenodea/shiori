package shiori.android.reader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.MutableStateFlow
import shiori.android.design.layout.ProvideWindowLayout
import shiori.android.design.theme.ShioriTheme
import java.io.File
import java.io.IOException
import kotlin.random.Random

/**
 * The reader with made-up chapters, without the app:
 * `am start -n shiori.android.reader.test/shiori.android.reader.ReaderActivity --es chapter c1`.
 * Extras: `chapter`; `ltr` (page order), `single`, `rtl` (language) as booleans.
 */
class ReaderActivity : ComponentActivity() {
    private val volumeKeys = VolumeKeys()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val content = GeneratedContent(File(cacheDir, "pages"))
        val settings = ReaderSettings(
            rightToLeft = !intent.getBooleanExtra("ltr", false),
            twoPagesWhenWide = !intent.getBooleanExtra("single", false),
        )
        val direction = if (intent.getBooleanExtra("rtl", false)) LayoutDirection.Rtl else LayoutDirection.Ltr
        val chapter = intent.getStringExtra("chapter") ?: "c1"
        setContent {
            ShioriTheme(isSystemInDarkTheme()) {
                CompositionLocalProvider(LocalVolumeKeys provides volumeKeys, LocalLayoutDirection provides direction) {
                    ProvideWindowLayout {
                        // Settings is an empty screen on top, as far as the reader can tell.
                        var away by rememberSaveable { mutableStateOf(false) }
                        val screens = rememberSaveableStateHolder()
                        if (!away) screens.SaveableStateProvider("reader") {
                            Reader(content, chapter, settings, onBack = ::finish, onOpenSettings = { away = true })
                        }
                        BackHandler(away) { away = false }
                    }
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val up = keyCode == KeyEvent.KEYCODE_VOLUME_UP
        return ((up || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && volumeKeys.handler?.invoke(up) == true) || super.onKeyDown(keyCode, event)
    }
}

/**
 * c1: 24 usual pages, number 6 and 11 landscape. c2: 200 pages of 2000x3000. c3: empty. c4: fails to
 * open until its browser check was opened. c5: page 2 damaged, page 3 cut off, page 4 fails. c6: very tall, huge and tiny pages.
 * c7: 200 tiny pages, to tell what the emulator alone costs.
 */
class GeneratedContent(private val dir: File) : ReaderContent {
    override val mangaTitle = "Generated pages"
    override val chaptersError = MutableStateFlow<String?>(null)
    override val chapters = MutableStateFlow<List<ReaderChapter>?>(
        listOf("Usual pages", "Two hundred large pages", "Empty", "Does not open", "Broken pages", "Odd sizes and a rather long chapter title", "Two hundred tiny pages")
            .mapIndexed { i, title ->
                val state = listOf(ChapterState.Saved, ChapterState.Saved, ChapterState.Downloading(64), ChapterState.Queued)
                ReaderChapter("c${i + 1}", "%03d".format(i + 1), title, state.getOrElse(i) { ChapterState.Missing }, "Lamplight Scans")
            } + ReaderChapter("c8", "007", "Two hundred tiny pages", ChapterState.Missing, "Tidewater") +
            ReaderChapter("c9", "1008.5", "A long number", ChapterState.Missing, "Tidewater"),
    )

    private var checked = false
    override fun actionFor(error: Throwable) = ReaderAction("Open browser check") { checked = true; true }.takeIf { !checked }
    override fun retryChapters() = Unit
    override suspend fun loadPages(chapterId: String): List<ReaderPage> = when (chapterId) {
        "c1" -> List(24) { if (it == 5 || it == 10) page(chapterId, it, 1800, 1200) else page(chapterId, it, 1000, 1500) }
        "c2" -> List(200) { page(chapterId, it, 2000, 3000) }
        "c7", "c8", "c9" -> List(200) { page(chapterId, it, 200, 300) }
        "c4" -> if (checked) List(3) { page(chapterId, it, 1000, 1500) } else throw IOException()
        "c5" -> List(6) { page(chapterId, it, 1000, 1500) }
        "c6" -> listOf(
            page(chapterId, 0, 800, 12_000), page(chapterId, 1, 6000, 9000), page(chapterId, 2, 9000, 6000),
            page(chapterId, 3, 60, 90), page(chapterId, 4, 12_000, 800), page(chapterId, 5, 1000, 1500),
        )
        else -> emptyList()
    }

    private fun page(chapter: String, index: Int, width: Int, height: Int) = ReaderPage("$chapter $index $width $height")

    override suspend fun loadImage(page: ReaderPage): ByteArray {
        val (chapter, index, width, height) = page.key.split(' ')
        lastLoaded = maxOf(lastLoaded, index.toInt())
        val broken = if (chapter == "c5") index.toInt() else 0
        if (broken == 3) throw IOException()
        val file = File(dir, page.key.replace(' ', '-') + ".jpg")
        if (!file.exists()) draw(file, index.toInt() + 1, width.toInt(), height.toInt())
        val bytes = file.readBytes()
        return when (broken) {
            1 -> bytes.copyOf(bytes.size).also { Random(1).nextBytes(it, 0, 4000) }
            2 -> bytes.copyOf(bytes.size / 3)
            else -> bytes
        }
    }

    /** Draws all pages of a stress chapter ahead, so a test measures the reader and not the drawing. */
    fun prepare(chapter: String, width: Int, height: Int) = repeat(200) {
        val file = File(dir, "$chapter-$it-$width-$height.jpg")
        if (!file.exists()) draw(file, it + 1, width, height)
    }

    /** Panels, lines and a big number; about as heavy to decode as a scanned page. */
    private fun draw(file: File, number: Int, width: Int, height: Int) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val random = Random(number)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(2500) {
            val shade = random.nextInt(256)
            paint.color = Color.rgb(shade, shade, shade)
            paint.strokeWidth = random.nextFloat() * 4 + 0.5f
            val x = random.nextFloat() * width
            val y = random.nextFloat() * height
            canvas.drawLine(x, y, x + random.nextFloat() * width / 5, y + random.nextFloat() * height / 5, paint)
        }
        paint.color = Color.WHITE
        val size = minOf(width, height)
        canvas.drawCircle(width / 2f, height / 2f, size * 0.32f, paint)
        paint.color = Color.rgb(59, 42, 48)
        paint.textSize = size * 0.3f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("$number", width / 2f, height / 2f + size * 0.11f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = size / 60f
        canvas.drawRect(paint.strokeWidth, paint.strokeWidth, width - paint.strokeWidth, height - paint.strokeWidth, paint)
        dir.mkdirs()
        val part = File(file.path + ".part")
        part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        part.renameTo(file)
        bitmap.recycle()
    }

    override fun download(chapterIds: List<String>) {
        chapters.value = chapters.value?.map { if (it.id in chapterIds) it.copy(state = ChapterState.Queued) else it }
    }

    override fun describe(error: Throwable) = "Check your connection and try again."

    companion object {
        /** The highest page asked for, for the stress test. */
        @Volatile var lastLoaded = 0
    }
}
