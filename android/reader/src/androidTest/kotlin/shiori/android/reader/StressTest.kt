package shiori.android.reader

import android.app.ActivityManager
import android.content.Intent
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.assertTrue

/** Flings through 200 pages of 2000x3000 as fast as a thumb can and prints frame times and memory. */
@RunWith(AndroidJUnit4::class)
class StressTest {
    // No Compose rule: it would run animations on its own clock, not on real frames.
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun flingsThroughTwoHundredLargePages() = flingThrough("c2", 2000, 3000)

    /** What remains of the slow frames here is the emulator, not the pages. */
    @Test fun flingsThroughTwoHundredTinyPages() = flingThrough("c7", 200, 300)

    private fun flingThrough(chapter: String, pageWidth: Int, pageHeight: Int) {
        GeneratedContent(File(context.cacheDir, "pages")).prepare(chapter, pageWidth, pageHeight)
        val intent = Intent(context, ReaderActivity::class.java).putExtra("chapter", chapter)
        ActivityScenario.launch<ReaderActivity>(intent).use { scenario ->
            waitFor("Page 1 of 200")
            SystemClock.sleep(3000)

            val total = CopyOnWriteArrayList<Long>()
            val main = CopyOnWriteArrayList<Long>()
            val metrics = HandlerThread("metrics").apply { start() }
            val listener = Window.OnFrameMetricsAvailableListener { _, frame, _ ->
                total += frame.getMetric(FrameMetrics.TOTAL_DURATION) / 1000
                main += listOf(
                    FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION,
                    FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION,
                ).sumOf { frame.getMetric(it) } / 1000
            }
            var width = 0
            var height = 0
            scenario.onActivity {
                it.window.addOnFrameMetricsAvailableListener(listener, Handler(metrics.looper))
                width = it.window.decorView.width
                height = it.window.decorView.height
            }

            val peak = Peak().apply { start() }
            val started = SystemClock.uptimeMillis()
            // Unfolded each fling turns two pages. The last ones wait, so as not to open the next chapter.
            var flings = 0
            val perFling = if (width > height) 2 else 1
            while (flings < 400) {
                val last = flings * perFling >= 190
                if (last) {
                    SystemClock.sleep(400)
                    if (shows("Page 200 of 200") || shows("Pages 199 and 200") || shows("Pages 200")) break
                }
                fling(width * 0.3f, width * 0.7f, height * 0.6f)
                flings++
                SystemClock.sleep(60)
            }
            val seconds = (SystemClock.uptimeMillis() - started) / 1000f
            peak.stop()
            assertTrue(flings < 400, "did not reach the last page")
            scenario.onActivity { it.window.removeOnFrameMetricsAvailableListener(listener) }
            metrics.quitSafely()

            report("pages ${pageWidth}x$pageHeight, flings=$flings in ${seconds}s, window ${width}x$height, frames=${total.size}")
            report("frame total ms: ${percentiles(total)}; over 16.7ms: ${share(total, 16_700)}, over 33ms: ${share(total, 33_400)}")
            report("main thread ms: ${percentiles(main)}; over 16.7ms: ${share(main, 16_700)}")
            report("peak MB: java ${peak.java}, native ${peak.native}, graphics ${peak.graphics}, total pss ${peak.pss}; before ${peak.before}")
            val limit = context.getSystemService(ActivityManager::class.java).memoryClass
            report("java heap limit $limit MB")
            assertTrue(peak.java < limit * 3 / 4, "java heap ${peak.java} of $limit MB")
            assertTrue(peak.pss < 700, "total ${peak.pss} MB")
        }
    }

    private fun shows(text: String): Boolean = instrumentation.uiAutomation.rootInActiveWindow?.describes(text) == true

    private fun AccessibilityNodeInfo.describes(text: String): Boolean =
        contentDescription?.startsWith(text) == true || (0 until childCount).any { getChild(it)?.describes(text) == true }

    private fun waitFor(text: String) {
        val end = SystemClock.uptimeMillis() + 20_000
        while (!shows(text)) {
            assertTrue(SystemClock.uptimeMillis() < end, "not shown: $text")
            SystemClock.sleep(100)
        }
    }

    private fun fling(from: Float, to: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        val steps = 7
        for (i in 0..steps + 1) {
            val action = if (i == 0) MotionEvent.ACTION_DOWN else if (i > steps) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
            val x = from + (to - from) * (i.coerceAtMost(steps) / steps.toFloat())
            val time = down + i * 9L
            SystemClock.sleep((time - SystemClock.uptimeMillis()).coerceAtLeast(0))
            val event = MotionEvent.obtain(down, time, action, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            instrumentation.uiAutomation.injectInputEvent(event, false)
            event.recycle()
        }
    }

    private fun percentiles(micros: List<Long>): String {
        val sorted = micros.sorted()
        return listOf(50, 90, 95, 99).joinToString { "p$it ${sorted[sorted.size * it / 100] / 1000f}" } + ", max ${sorted.last() / 1000f}"
    }

    private fun share(micros: List<Long>, limit: Long) = "%.1f%%".format(100f * micros.count { it > limit } / micros.size)

    private fun report(line: String) {
        println("STRESS $line")
    }

    private class Peak {
        var java = 0L
        var native = 0L
        var graphics = 0
        var pss = 0
        var before = ""
        @Volatile private var running = true

        private fun read() {
            val runtime = Runtime.getRuntime()
            val info = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }
            java = maxOf(java, (runtime.totalMemory() - runtime.freeMemory()) shr 20)
            native = maxOf(native, Debug.getNativeHeapAllocatedSize() shr 20)
            graphics = maxOf(graphics, (info.getMemoryStat("summary.graphics")?.toInt() ?: 0) shr 10)
            pss = maxOf(pss, info.totalPss shr 10)
        }

        fun start() {
            read()
            before = "java $java, native $native, graphics $graphics, pss $pss"
            thread { while (running) { read(); SystemClock.sleep(100) } }
        }

        fun stop() {
            running = false
        }
    }
}
