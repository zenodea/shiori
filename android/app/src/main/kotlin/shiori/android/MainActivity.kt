package shiori.android

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(style, style)
                onDispose {}
            }
            ShioriTheme(dark) {
                CompositionLocalProvider(LocalVolumeKeys provides volumeKeys) {
                    ProvideWindowLayout { AppRoot(container) }
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val up = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> true
            KeyEvent.KEYCODE_VOLUME_DOWN -> false
            else -> return super.dispatchKeyEvent(event)
        }
        val handler = volumeKeys.handler ?: return super.dispatchKeyEvent(event)
        // The reader takes the press; the release is swallowed too so no volume panel shows.
        return if (event.action == KeyEvent.ACTION_DOWN) handler(up) || super.dispatchKeyEvent(event) else true
    }
}
