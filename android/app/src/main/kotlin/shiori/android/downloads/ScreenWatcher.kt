package shiori.android.downloads

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.lang.ref.WeakReference

/** Knows whether the app is on screen, and asks for notifications on the first download. */
internal class ScreenWatcher(private val application: Application) : Application.ActivityLifecycleCallbacks {
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible
    private val _resumes = MutableStateFlow(0)

    /** Grows whenever the app comes to the front. */
    val resumes: StateFlow<Int> = _resumes
    private var started = 0
    private var resumed = WeakReference<Activity>(null)

    init {
        application.registerActivityLifecycleCallbacks(this)
    }

    /** Asks once, ever. Downloads work the same when the answer is no. */
    fun askForNotifications() {
        if (Build.VERSION.SDK_INT < 33) return
        Handler(Looper.getMainLooper()).post {
            val activity = resumed.get() ?: return@post
            val asked = application.getSharedPreferences("downloads", Context.MODE_PRIVATE)
            val granted = application.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (granted || asked.getBoolean(ASKED, false)) return@post
            asked.edit { putBoolean(ASKED, true) }
            activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST)
        }
    }

    // Started is enough: under a permission dialog the app is on screen, but not resumed.
    override fun onActivityStarted(activity: Activity) {
        started++
        _visible.value = true
    }

    override fun onActivityResumed(activity: Activity) {
        resumed = WeakReference(activity)
        _resumes.value++
    }

    override fun onActivityPaused(activity: Activity) {
        resumed.clear()
    }

    override fun onActivityStopped(activity: Activity) {
        started = maxOf(0, started - 1)
        if (started == 0) _visible.value = false
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    private companion object {
        const val ASKED = "asked_for_notifications"
        const val REQUEST = 4100
    }
}
