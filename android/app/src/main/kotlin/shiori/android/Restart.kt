package shiori.android

import android.app.Activity
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.RemoteException
import androidx.activity.ComponentActivity
import androidx.annotation.Keep
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Covers [MainActivity] from a process of its own until the app's process is gone. Android then shows the activity
 * below again, in a new process and with the state it saved.
 */
class RestartActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())

    /** Kept, or a garbage collection takes the notice of its death with it and this screen stays for good. The shrinker would drop it. */
    @Keep private var app: IBinder? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = intent.extras?.getBinder(APP)
        try {
            app?.linkToDeath({ main.post(::back) }, 0) ?: back()
        } catch (_: RemoteException) {
            back()
        }
    }

    private fun back() {
        // Without saved state Android drops the activity below.
        if (isTaskRoot) startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        private const val APP = "app"
        private const val SAVE_MS = 500L
        private const val AT_LATEST_MS = 4_000L

        /** Ends this process, and with it all code extensions started in it, and comes back to the same screen. */
        fun restart(activity: ComponentActivity) {
            activity.startActivity(
                Intent(activity, RestartActivity::class.java).putExtras(Bundle().apply { putBinder(APP, Binder()) }),
            )
            val main = Handler(Looper.getMainLooper())
            // Covered, the activity saves its state and hands it to the system; then nothing is lost.
            activity.lifecycle.addObserver(
                LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) main.postDelayed(::end, SAVE_MS) },
            )
            main.postDelayed(::end, AT_LATEST_MS)
        }

        private fun end() = Process.killProcess(Process.myPid())
    }
}
