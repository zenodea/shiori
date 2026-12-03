package shiori.android

import android.graphics.Color
import android.os.Bundle
import android.os.Parcel
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import shiori.android.design.layout.ProvideWindowLayout
import shiori.android.design.theme.ShioriTheme
import shiori.android.reader.LocalVolumeKeys
import shiori.android.reader.VolumeKeys
import shiori.android.settings.ThemeMode
import shiori.android.shell.AppRoot

class MainActivity : ComponentActivity() {
    private val volumeKeys = VolumeKeys()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as ShioriApplication).container
        setContent {
            // Wait the moment it takes to read the theme, so the app never flashes the wrong one.
            val settings = container.settings.settings.collectAsStateWithLifecycle().value ?: return@setContent
            val dark = when (settings.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // Again after every fold and rotation: the system then puts back the phone's own choice.
            DisposableEffect(dark, LocalConfiguration.current) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
                onDispose {}
            }
            ShioriTheme(dark) {
                CompositionLocalProvider(LocalVolumeKeys provides volumeKeys) {
                    ProvideWindowLayout { AppRoot(container, onRestart = { RestartActivity.restart(this) }) }
                }
            }
        }
    }

    // Ids and addresses come from sources and have any length; Android ends an app whose state is too large. Starting
    // on the first screen next time is better.
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (outState.parcelSize() > MAX_STATE_BYTES) outState.clear()
    }

    private fun Bundle.parcelSize(): Int {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(this)
            return parcel.dataSize()
        } finally {
            parcel.recycle()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val up = keyCode == KeyEvent.KEYCODE_VOLUME_UP
        val volume = up || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        return (volume && volumeKeys.handler?.invoke(up) == true) || super.onKeyDown(keyCode, event)
    }

    // The release of a key the reader took is swallowed too, so no volume panel or sound follows.
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        val volume = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        return (volume && volumeKeys.handler != null) || super.onKeyUp(keyCode, event)
    }

    private companion object {
        /** All apps' calls to the system share about 1 MB per app. */
        const val MAX_STATE_BYTES = 300_000
    }
}
