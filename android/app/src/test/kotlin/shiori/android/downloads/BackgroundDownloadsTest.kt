package shiori.android.downloads

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import shiori.android.covers.isSane
import shiori.android.fake.Demo
import shiori.android.testing.png
import shiori.android.testing.progressiveJpeg
import shiori.android.testing.webp
import shiori.android.fake.FakeSettings
import shiori.android.fake.FakeSources
import shiori.app.library.DownloadLibrary
import shiori.app.library.DownloadStatus
import shiori.core.Page
import shiori.engine.SourcesFacade
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Suppress("DEPRECATION") // JobInfo.networkType says what a test wants to know.
class BackgroundDownloadsTest {
    @get:Rule val folder = TemporaryFolder()
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val network = MutableStateFlow(NetworkState.UNMETERED)
    private val settings = FakeSettings()
    private val jobs get() = app.getSystemService(JobScheduler::class.java)
    @Volatile private var stalled = true
    /** So many pages of a chapter come also while [stalled]. */
    @Volatile private var arrives = 0

    @After fun stop() = scope.cancel()

    private inner class Sources(private val base: SourcesFacade = FakeSources()) : SourcesFacade by base {
        override suspend fun pages(chapterId: String) = List(2) { Page(it, "x") }
        override suspend fun fetchPageImage(page: Page): ByteArray {
            while (stalled && page.index >= arrives) kotlinx.coroutines.delay(10)
            return picture(Bitmap.CompressFormat.JPEG)
        }

        override suspend fun fetchCover(manga: shiori.core.Manga): ByteArray = throw java.io.IOException()
    }

    private fun downloads() = BackgroundDownloads(
        app, Sources(), DownloadLibrary(folder.root.toPath().resolve("library"), ownsRoot = true), settings, scope,
        QueueFile(folder.root.resolve("queue.json")), network,
    )

    private fun eventually(check: () -> Unit) {
        val end = System.nanoTime() + 10_000_000_000
        while (true) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            try {
                return check()
            } catch (error: AssertionError) {
                if (System.nanoTime() > end) throw error
                Thread.sleep(20)
            }
        }
    }

    private val chapters = Demo.chapters(Demo.letters).takeLast(1)

    @Test fun `on screen, a user-initiated job is scheduled and goes away with the work`() {
        val downloads = downloads()
        Robolectric.buildActivity(android.app.Activity::class.java).setup()
        downloads.enqueue(Demo.letters, chapters)
        eventually {
            val job = assertNotNull(jobs.getPendingJob(DownloadScheduler.TRANSFER_JOB))
            assertTrue(job.isUserInitiated && job.isPersisted)
            assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, job.networkType)
        }
        // The safety net.
        eventually { assertEquals(120_000, jobs.getPendingJob(DownloadScheduler.RESUME_JOB)?.minLatencyMillis) }
        kotlinx.coroutines.runBlocking { settings.update { it.copy(downloadOnWifiOnly = false) } }
        eventually { assertEquals(JobInfo.NETWORK_TYPE_ANY, jobs.getPendingJob(DownloadScheduler.TRANSFER_JOB)?.networkType) }
        stalled = false
        eventually { assertEquals(DownloadStatus.COMPLETE, downloads.items.value.single().status) }
        eventually { assertTrue(jobs.allPendingJobs.isEmpty()) }
    }

    @Test fun `a queue found at start without a screen is resumed by a persisted job`() {
        QueueFile(folder.root.resolve("queue.json")).write(listOf(QueueEntry("e", Demo.letters, chapters, 1)).toStored())
        val downloads = downloads()
        eventually { assertTrue(assertNotNull(jobs.getPendingJob(DownloadScheduler.RESUME_JOB)).isPersisted) }
        assertEquals(DownloadStatus.QUEUED, downloads.items.value.single().status)
        // Nothing runs until a host holds the process.
        stalled = false
        Thread.sleep(100)
        assertTrue(downloads.library.value.manga.isEmpty())
        downloads.attach(Host.RESUME_JOB)
        eventually { assertEquals(DownloadStatus.COMPLETE, downloads.items.value.single().status) }
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        eventually { assertEquals(listOf("1 chapter saved."), notifications.allNotifications.map { it.extras.getString(Notification.EXTRA_TEXT) }) }
    }

    @Test fun `a queue the user stopped in the Task Manager waits for the app to be opened`() {
        QueueFile(folder.root.resolve("queue.json")).write(listOf(QueueEntry("e", Demo.letters, chapters, 1)).toStored())
        shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).addApplicationExitInfo(
            org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setReason(android.app.ApplicationExitInfo.REASON_USER_REQUESTED)
                .setDescription("fully stop ${app.packageName}/0 by user request").setTimestamp(System.currentTimeMillis()).build(),
        )
        downloads()
        Thread.sleep(300)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(jobs.allPendingJobs.isEmpty())
        Robolectric.buildActivity(android.app.Activity::class.java).setup()
        eventually { assertNotNull(jobs.getPendingJob(DownloadScheduler.TRANSFER_JOB)) }
    }

    @Test fun `after Stop in the Task Manager no host opens the gate`() {
        QueueFile(folder.root.resolve("queue.json")).write(listOf(QueueEntry("e", Demo.letters, chapters, 1)).toStored())
        shadowOf(app.getSystemService(android.app.ActivityManager::class.java)).addApplicationExitInfo(
            org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setReason(android.app.ApplicationExitInfo.REASON_USER_REQUESTED)
                .setDescription("fully stop ${app.packageName}/0 by user request").setTimestamp(System.currentTimeMillis()).build(),
        )
        stalled = false
        val downloads = downloads()
        assertFalse(downloads.attach(Host.RESUME_JOB))
        assertFalse(downloads.isHosted(Host.RESUME_JOB))
        Thread.sleep(200)
        assertEquals(DownloadStatus.QUEUED, downloads.items.value.single().status)
        Robolectric.buildActivity(android.app.Activity::class.java).setup()
        assertTrue(downloads.attach(Host.TRANSFER_JOB))
    }

    @Test fun `a resume job that was not needed is replaced by a new one, two minutes later`() {
        val scheduler = DownloadScheduler(app)
        scheduler.apply(Plan(Need.NETWORK, wifiOnly = false, visible = false, networkAllowed = true))
        assertEquals(0, jobs.getPendingJob(DownloadScheduler.RESUME_JOB)!!.minLatencyMillis)
        scheduler.renewSafetyNet(wifiOnly = false)
        val job = jobs.getPendingJob(DownloadScheduler.RESUME_JOB)!!
        assertEquals(120_000L to JobInfo.NETWORK_TYPE_ANY, job.minLatencyMillis to job.networkType)
    }

    @Test @Config(sdk = [33]) fun `the safety net of a running service follows Wi-Fi only`() {
        val scheduler = DownloadScheduler(app)
        scheduler.apply(Plan(Need.NETWORK, wifiOnly = false, visible = true, networkAllowed = true))
        val service = Robolectric.buildService(DownloadService::class.java).create().startCommand(0, 1)
        assertEquals(JobInfo.NETWORK_TYPE_ANY, jobs.getPendingJob(DownloadScheduler.RESUME_JOB)!!.networkType)
        scheduler.apply(Plan(Need.NETWORK, wifiOnly = true, visible = true, networkAllowed = true))
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, jobs.getPendingJob(DownloadScheduler.RESUME_JOB)!!.networkType)
        service.destroy()
    }

    @Test fun `a network without internet is no network`() {
        val monitor = NetworkMonitor(app)
        val callback = shadowOf(app.getSystemService(android.net.ConnectivityManager::class.java)).networkCallbacks.single()
        val network = org.robolectric.shadows.ShadowNetwork.newInstance(7)
        val capabilities = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(capabilities).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        callback.onCapabilitiesChanged(network, capabilities)
        assertEquals(NetworkState.NONE, monitor.state.value)
        shadowOf(capabilities).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        callback.onCapabilitiesChanged(network, capabilities)
        assertEquals(NetworkState.UNMETERED, monitor.state.value)
        callback.onLost(network)
        assertEquals(NetworkState.NONE, monitor.state.value)
    }

    @Test @Config(sdk = [33]) fun `up to Android 13 a foreground service runs, with the job as a safety net`() {
        val downloads = downloads()
        downloads.enqueue(Demo.letters, chapters)
        eventually { assertEquals(DownloadService::class.java.name, shadowOf(app).nextStartedService?.component?.className) }
        eventually { assertNotNull(jobs.getPendingJob(DownloadScheduler.RESUME_JOB)) }
        val service = Robolectric.buildService(DownloadService::class.java).create().startCommand(0, 1)
        assertTrue(DownloadService.isRunning)
        network.value = NetworkState.NONE
        eventually { assertNotNull(shadowOf(app).nextStoppedService) }
        service.destroy()
        assertEquals(0, jobs.getPendingJob(DownloadScheduler.RESUME_JOB)!!.minLatencyMillis)
    }

    @Test @Config(sdk = [29]) fun `works on the oldest version`() {
        val downloads = downloads()
        stalled = false
        Robolectric.buildActivity(android.app.Activity::class.java).setup()
        downloads.enqueue(Demo.letters, chapters)
        eventually { assertEquals(DownloadStatus.COMPLETE, downloads.items.value.single().status) }
    }

    @Test fun `wifi only is applied live and says what it waits for`() {
        val downloads = downloads()
        Robolectric.buildActivity(android.app.Activity::class.java).setup()
        downloads.enqueue(Demo.letters, chapters)
        eventually { assertEquals(DownloadStatus.RUNNING, downloads.items.value.single().status) }
        network.value = NetworkState.METERED
        eventually { assertEquals(WaitReason.WIFI, downloads.items.value.single().waitingFor) }
        kotlinx.coroutines.runBlocking { settings.update { it.copy(downloadOnWifiOnly = false) } }
        eventually { assertEquals(DownloadStatus.RUNNING, downloads.items.value.single().status) }
        network.value = NetworkState.NONE
        eventually { assertEquals(WaitReason.NETWORK, downloads.items.value.single().waitingFor) }
    }

    @Test fun `what came back is counted, not what was there or only changed`() {
        val counted = mutableListOf<Int>()
        scope.launch(Dispatchers.Unconfined) { network.returns().collect { counted += it } }
        listOf(NetworkState.METERED, NetworkState.NONE, NetworkState.UNMETERED, NetworkState.METERED, NetworkState.NONE, NetworkState.METERED).forEach { network.value = it }
        assertEquals(listOf(0, 1, 2), counted)
    }

    @Test fun `notifications are asked for once, when the first download shows progress`() {
        val downloads = downloads()
        val activity = Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        assertNull(shadowOf(activity).lastRequestedPermission)
        downloads.enqueue(Demo.letters, chapters)
        eventually { assertEquals(DownloadStatus.RUNNING, downloads.items.value.single().status) }
        repeat(10) { Thread.sleep(20); shadowOf(android.os.Looper.getMainLooper()).idle() }
        assertNull(shadowOf(activity).lastRequestedPermission)
        // One of its two pages.
        arrives = 1
        eventually { assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), shadowOf(activity).lastRequestedPermission?.requestedPermissions?.toList()) }
        assertTrue(app.getSharedPreferences("downloads", Context.MODE_PRIVATE).getBoolean("asked_for_notifications", false))
    }

    @Test fun `the progress notification says what is going on and can cancel`() {
        val notifications = DownloadNotifications(app)
        val one = DownloadItem("a", Demo.letters, DownloadStatus.RUNNING, 12, 6, progress = 0.58f)
        val single = notifications.progress(listOf(one))
        assertEquals("The Blue Hour Letters" to "Chapter 7 of 12", single.extras.getString(Notification.EXTRA_TITLE) to single.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(listOf("Cancel"), single.actions.map { it.title.toString() })
        val two = notifications.progress(listOf(one, one.copy(id = "b", chapterTotal = 2, chaptersDone = 0)))
        assertEquals("6 of 14 chapters" to "Cancel all", two.extras.getString(Notification.EXTRA_TEXT) to two.actions.single().title.toString())
        val waiting = notifications.progress(listOf(one.copy(status = DownloadStatus.QUEUED, waitingFor = WaitReason.WIFI)))
        assertEquals("Waiting for Wi-Fi", waiting.extras.getString(Notification.EXTRA_TEXT))
    }

    @Test fun `gate and need`() {
        val wifiOnly = settings.settings.value
        assertEquals(Gate(false), gateOf(NetworkState.UNMETERED, null, emptySet(), true))
        assertEquals(Gate(false), gateOf(NetworkState.UNMETERED, wifiOnly, emptySet(), false))
        assertEquals(Gate(true), gateOf(NetworkState.UNMETERED, wifiOnly, setOf(Host.SERVICE), false))
        assertEquals(Gate(false, WaitReason.WIFI), gateOf(NetworkState.METERED, wifiOnly, emptySet(), true))
        assertEquals(Gate(true), gateOf(NetworkState.METERED, wifiOnly?.copy(downloadOnWifiOnly = false), emptySet(), true))
    }

    @Test fun `whole pictures pass, cut-off ones and other files do not`() {
        listOf(Bitmap.CompressFormat.JPEG, Bitmap.CompressFormat.PNG, @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP).forEach { format ->
            val bytes = picture(format)
            checkPageImage(bytes)
            assertFailsWith<BadImageException>("cut $format") { checkPageImage(bytes.copyOf(bytes.size / 2)) }
        }
        assertFailsWith<BadImageException> { checkPageImage("<html>Busy</html>".encodeToByteArray()) }
        assertFailsWith<BadImageException> { checkPageImage(byteArrayOf()) }
        checkPageImage(png(800, 30_000))
        listOf(png(10_000, 10_000), webp(16_383, 16_383), progressiveJpeg(65_500, 65_500), progressiveJpeg(9, 9) + progressiveJpeg(65_500, 65_500))
            .forEach { assertFailsWith<TooLargeImageException> { checkPageImage(it) } }
    }

    @Test fun `a cover is kept only when it is a picture of a sensible size`() {
        fun sized(width: Int, height: Int): ByteArray {
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            val out = ByteArrayOutputStream()
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 1, out))
            bitmap.recycle()
            return out.toByteArray()
        }
        assertTrue(isSane(picture(Bitmap.CompressFormat.JPEG)))
        assertTrue(isSane(sized(400, 8000)))
        assertFalse(isSane(sized(400, 150_000)))
        assertFalse(isSane(sized(10_001, 400)))
        assertFalse(isSane("<html>Busy</html>".encodeToByteArray()))
        assertFalse(isSane(byteArrayOf()))
        assertFalse(isSane(picture(Bitmap.CompressFormat.JPEG).copyOf(10 * 1024 * 1024 + 1)))
    }

    private fun picture(format: Bitmap.CompressFormat): ByteArray {
        val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888)
        for (i in 0 until 400) for (j in 0 until 600) bitmap.setPixel(i, j, (i * 7919 + j * 104729) or 0xFF000000.toInt())
        return ByteArrayOutputStream().also { bitmap.compress(format, 90, it) }.toByteArray()
    }
}
