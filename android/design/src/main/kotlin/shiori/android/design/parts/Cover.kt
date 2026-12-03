package shiori.android.design.parts

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType

/**
 * Where a cover comes from. A saved [file] wins over [remote], which is whatever the app's loader
 * needs to fetch it. Both must have a stable `equals`.
 */
data class CoverSource(val title: String, val file: String? = null, val remote: Any? = null)

/**
 * Loads and caches covers, scaled down to about [widthPx][load]. Null means show the letter tile.
 * [load] may take long, because it tries again while the network is away.
 */
interface CoverLoader {
    /** The cover when it is already in memory, in whatever size. */
    fun cached(source: CoverSource): ImageBitmap?

    suspend fun load(source: CoverSource, widthPx: Int): ImageBitmap?

    /** Returns when no cover is being fetched: sources allow few requests, and covers come first. */
    suspend fun awaitIdle() {}
}

val LocalCoverLoader = staticCompositionLocalOf<CoverLoader> {
    object : CoverLoader {
        override fun cached(source: CoverSource): ImageBitmap? = null
        override suspend fun load(source: CoverSource, widthPx: Int): ImageBitmap? = null
    }
}

/**
 * A 5:7 cover that fills the width it is given; the manga's first letter while it loads or when
 * there is none. Decorative unless [description] is set: the title is normally next to it.
 * [ring] draws the 3dp selection ring inside the edge, so the size never changes.
 */
@Composable
fun Cover(
    source: CoverSource,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    ring: Boolean = false,
    description: String? = null,
) {
    val colors = Shiori.colors
    val loader = LocalCoverLoader.current
    val (background, letter) = colors.avatar(source.title)
    BoxWithConstraints(
        modifier
            .aspectRatio(5f / 7f)
            .clip(shape)
            .background(background)
            .then(if (ring) Modifier.border(3.dp, colors.accent, shape) else Modifier)
            .clearAndSetSemantics { if (description != null) contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
        // A copy in memory can be a small one: it shows until the one for this size is there.
        // The same manga keeps its picture while another copy of it loads.
        var image by remember(source.title, loader) { mutableStateOf(loader.cached(source)) }
        LaunchedEffect(source, loader, widthPx) {
            loader.cached(source)?.let { image = it }
            loader.load(source, widthPx)?.let { image = it }
        }
        val bitmap = image
        if (bitmap != null) {
            Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text(firstLetter(source.title), color = letter, style = ShioriType.screenTitle)
        }
    }
}
