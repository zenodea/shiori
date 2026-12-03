package shiori.android.reader

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Hides the system bars while [hidden]; a swipe from the edge shows them for a moment. */
@Composable
internal fun SystemBars(hidden: Boolean) {
    val window = LocalActivity.current?.window ?: return
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    DisposableEffect(window, hidden) {
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hidden) controller.hide(WindowInsetsCompat.Type.systemBars()) else controller.show(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

@Composable
internal fun KeepScreenOn(on: Boolean) {
    val view = LocalView.current
    DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}

/** Volume down is the next page. Nothing is taken from the system while not [enabled]. */
@Composable
internal fun TurnWithVolumeKeys(enabled: Boolean, onTurn: (forward: Boolean) -> Unit) {
    val keys = LocalVolumeKeys.current
    val turn by rememberUpdatedState(onTurn)
    DisposableEffect(keys, enabled) {
        if (enabled) {
            keys.handler = { up ->
                turn(!up)
                true
            }
        }
        onDispose { keys.handler = null }
    }
}

@Composable
internal fun OnLowMemory(action: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val current by rememberUpdatedState(action)
    DisposableEffect(context) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) = current()

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() = current()
            override fun onConfigurationChanged(newConfig: Configuration) = Unit
        }
        context.registerComponentCallbacks(callbacks)
        onDispose { context.unregisterComponentCallbacks(callbacks) }
    }
}
