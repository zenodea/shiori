package shiori.android.testing

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import shiori.android.design.layout.Hinge
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.layout.WindowLayout
import shiori.android.design.theme.ShioriTheme
import java.io.File

/** Shared by the unit tests of every Android module (added to their test sources in android/build.gradle.kts). */
object Screens {
    /** Robolectric qualifiers; put one on the test with `@Config(qualifiers = ...)`. */
    const val COVER = "w470dp-h742dp-mdpi"
    const val PHONE = "w390dp-h844dp-mdpi"
    const val INNER = "w960dp-h720dp-land-mdpi"

    val cover = WindowLayout(DpSize(470.dp, 742.dp))
    val phone = WindowLayout(DpSize(390.dp, 844.dp))
    val inner = WindowLayout(DpSize(960.dp, 720.dp), hinge(separating = false))
    val halfOpened = WindowLayout(DpSize(960.dp, 720.dp), hinge(separating = true))

    private fun hinge(separating: Boolean) = Hinge(DpRect(480.dp, 0.dp, 480.dp, 720.dp), isVertical = true, isSeparating = separating)
}

/** The theme and window a screen sees. Motion is off, so screenshots are stable. */
@Composable
fun TestWindow(layout: WindowLayout, dark: Boolean = true, fontScale: Float = 1f, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalWindowLayout provides layout, LocalDensity provides Density(density.density, fontScale)) {
        ShioriTheme(dark = dark, reducedMotion = true) {
            Box(Modifier.requiredSize(layout.size)) { content() }
        }
    }
}

/** Saves the screen as `<module>/build/screenshots/<name>.png` to look at; it compares nothing. */
fun SemanticsNodeInteractionsProvider.saveScreenshot(name: String) {
    val dir = File(System.getProperty("shiori.screenshots") ?: return).apply { mkdirs() }
    val bitmap = onNode(isRoot()).captureToImage().asAndroidBitmap()
    File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
