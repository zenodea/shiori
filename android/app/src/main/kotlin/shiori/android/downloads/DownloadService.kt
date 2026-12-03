package shiori.android.downloads

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import shiori.android.ShioriApplication

/**
 * Holds the process while the queue runs, on Android 13 and older. Those versions neither need a
 * foreground service type nor limit how long it runs; Android 14 and newer use the transfer job.
 */
class DownloadService : Service() {
    private val downloads get() = (application as? ShioriApplication)?.container?.downloads as? BackgroundDownloads
    private lateinit var wakeLock: PowerManager.WakeLock

    // Held until the queue stops the service; a timeout would stall a long download in the pocket.
    @SuppressLint("WakelockTimeout")
    override fun onCreate() {
        super.onCreate()
        wakeLock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shiori:downloads")
        wakeLock.acquire()
        downloads?.attach(Host.SERVICE)
    }

    @SuppressLint("ForegroundServiceType") // Required from Android 14 on, where this never runs.
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(DownloadNotifications.PROGRESS_ID, DownloadNotifications(this).progress(downloads?.items?.value.orEmpty()))
        isRunning = true
        if (downloads == null || !isWanted) stopSelf()
        // The resume job brings the queue back, so the system need not restart the service.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        downloads?.detach(Host.SERVICE)
        wakeLock.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        var isRunning = false
            private set
        private var isWanted = false

        /** Android 12 and 13 refuse this unless the app is on screen. Main thread. */
        fun start(context: Context): Boolean =
            try {
                isWanted = true
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
                true
            } catch (_: IllegalStateException) {
                false
            }

        /** Main thread. One that is still starting stops itself: the system crashes apps that stop it earlier. */
        fun stop(context: Context) {
            isWanted = false
            if (isRunning) context.stopService(Intent(context, DownloadService::class.java))
        }
    }
}
