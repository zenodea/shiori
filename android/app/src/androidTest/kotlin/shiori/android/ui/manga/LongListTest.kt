package shiori.android.ui.manga

import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import shiori.android.catalog.toRef
import shiori.android.design.layout.ProvideWindowLayout
import shiori.android.design.parts.LocalCoverLoader
import shiori.android.design.theme.ShioriTheme
import shiori.android.design.theme.ShioriWindow
import shiori.android.fake.Demo
import shiori.android.fake.FakeContainer
import shiori.android.fake.FakeDownloads
import shiori.android.fake.FakeSources
import shiori.android.nav.rememberNavigator
import shiori.core.Chapter
import shiori.engine.SourcesFacade
import java.util.Collections
import kotlin.test.assertTrue

/** Flings through 2000 chapters with real touches while a download reports progress. Logs frame times as "LongList". */
@RunWith(AndroidJUnit4::class)
class LongListTest {
    // Not a compose rule: its clock would hold frames back.
    @get:Rule val scenario = ActivityScenarioRule(ComponentActivity::class.java)

    @Test fun scrollsTwoThousandChapters() {
        val chapters = (2000 downTo 1).map { Chapter("c$it", Demo.harbor.id, it.toDouble(), "Chapter title number $it", if (it % 3 == 0) "Hoshi Scans" else null) }
        val sources = object : SourcesFacade by FakeSources() {
            override suspend fun chapters(mangaId: String): List<Chapter> = chapters
        }
        val downloads = FakeDownloads().apply {
            save(Demo.harbor, chapters.takeLast(1200))
            enqueue(Demo.harbor, chapters.take(800))
        }
        val container = FakeContainer(sources, downloads)
        lateinit var activity: ComponentActivity
        scenario.scenario.onActivity { activity = it }
        activity.runOnUiThread { activity.setContent {
            ShioriTheme(dark = true) {
                ProvideWindowLayout {
                    CompositionLocalProvider(LocalCoverLoader provides container.covers) {
                        ShioriWindow { MangaScreen(container, rememberNavigator(), Demo.harbor.toRef()) }
                    }
                }
            }
        } }
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        fun shows(text: String): Boolean {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow?.has(text) == true
        }
        val deadline = System.currentTimeMillis() + 15_000
        while (!shows("number 2000") && System.currentTimeMillis() < deadline) Thread.sleep(200)
        assertTrue(shows("number 2000"))
        Thread.sleep(2_000)

        val thread = HandlerThread("frames").apply { start() }
        val ui = Collections.synchronizedList(ArrayList<Long>())
        val total = Collections.synchronizedList(ArrayList<Long>())
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return@OnFrameMetricsAvailableListener
            ui += listOf(FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION)
                .sumOf { metrics.getMetric(it) }
            total += metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        }
        val window = activity.window
        activity.runOnUiThread { window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
        fun shell(command: String) = android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes() }
        val view = window.decorView
        val x = view.width * 3 / 4
        repeat(12) { round ->
            downloads.items.value = downloads.items.value.map { it.copy(currentChapterId = "c2000", currentChapterPercent = round * 8) }
            shell("input swipe $x ${view.height * 3 / 4} $x ${view.height / 4} 120")
            Thread.sleep(700)
        }
        activity.runOnUiThread { window.removeOnFrameMetricsAvailableListener(listener) }
        Thread.sleep(300)
        Log.i("LongList", "frames=${ui.size} ui ${percentiles(ui)} total ${percentiles(total)}")
        assertTrue(ui.size > 50, "only ${ui.size} frames")
        if (Build.VERSION.SDK_INT >= 34) assertTrue(!shows("number 2000"), "did not scroll")
    }

    private fun AccessibilityNodeInfo.has(text: String): Boolean =
        this.text?.contains(text) == true || (0 until childCount).any { getChild(it)?.has(text) == true }

    private fun percentiles(nanos: List<Long>): String {
        val sorted = nanos.sorted()
        fun at(part: Double) = "%.1f".format(sorted[((sorted.size - 1) * part).toInt()] / 1e6)
        return "p50=${at(0.5)}ms p90=${at(0.9)}ms p95=${at(0.95)}ms p99=${at(0.99)}ms over16.7=${sorted.count { it > 16_700_000 }}"
    }
}
