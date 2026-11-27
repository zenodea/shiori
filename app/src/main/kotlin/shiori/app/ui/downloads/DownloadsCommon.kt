package shiori.app.ui.downloads

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import shiori.app.library.SavedManga
import shiori.app.ui.LocalShioriPalette
import shiori.app.ui.ShioriIcon
import shiori.app.ui.WText
import shiori.app.ui.controlShadow
import shiori.app.ui.formatExportSize
import shiori.core.Manga
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import org.jetbrains.skia.Image as SkiaImage

/**
 * Every callback the Downloads screens can fire. The screens hold no app state: the caller
 * passes one of these and reacts to the calls.
 */
data class DownloadsActions(
    /** A cover on the shelf was clicked: show it in the detail pane. */
    val selectManga: (mangaId: String) -> Unit = {},
    /** A cover on the shelf was double-clicked: open the saved manga (chapters + Export pane). */
    val openManga: (mangaId: String) -> Unit = {},
    /** The back button under the cover of an opened manga: go back to the shelf. */
    val closeManga: () -> Unit = {},
    /** Open the reader. A null [chapterId] means "start with the first saved chapter". */
    val read: (mangaId: String, chapterId: String?) -> Unit = { _, _ -> },
    val exportToKindle: (mangaId: String) -> Unit = {},
    /** Show a manga's folder in the file manager, or the downloads folder when [mangaId] is null. */
    val showFolder: (mangaId: String?) -> Unit = {},
    /** Called only after the user confirmed the removal in the shelf's own dialog. */
    val removeManga: (mangaId: String) -> Unit = {},
    /** Download the chapters of this manga that are not saved yet. */
    val getMissing: (mangaId: String) -> Unit = {},
    val toggleChapter: (chapterId: String) -> Unit = {},
    val selectAll: () -> Unit = {},
    val selectNone: () -> Unit = {},
    val openRangeDialog: () -> Unit = {},
)

/** "499.8 MB" style size. */
internal fun formatSavedSize(bytes: Long): String = formatExportSize(bytes)

/** Whole numbers are padded to three digits ("007"); others stay as written ("12.5"). */
internal fun formatSavedChapterNumber(number: Double): String = when {
    !number.isFinite() || number < 0 -> "–"
    number == Math.floor(number) -> number.toLong().toString().padStart(3, '0')
    else -> BigDecimal.valueOf(number).stripTrailingZeros().toPlainString()
}

internal fun chapterCountLabel(count: Int): String = if (count == 1) "1 chapter" else "$count chapters"

internal fun pageCountLabel(count: Int): String = if (count == 1) "1 page" else "$count pages"

internal fun Manga.authorOrNull(): String? = author?.trim()?.takeIf {
    it.isNotEmpty() && !it.equals("unknown", ignoreCase = true)
}

/** "Author · Source", leaving out whatever is not known. */
internal fun SavedManga.creditParts(sourceNames: Map<String, String>): List<String> =
    listOfNotNull(manga.authorOrNull(), sourceNames[manga.sourceId]?.takeIf(String::isNotBlank))

internal val TabularNumbers = "tnum"

/** Decoded covers kept in memory, keyed by file path. Small, because a shelf shows few covers. */
private object SavedCoverCache {
    private const val MAX_ENTRIES = 64
    private val entries = object : LinkedHashMap<String, ImageBitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean = size > MAX_ENTRIES
    }

    @Synchronized fun get(key: String): ImageBitmap? = entries[key]
    @Synchronized fun put(key: String, image: ImageBitmap) { entries[key] = image }
}

/** Reads and decodes the cover file off the main thread; null until it is ready or when it cannot be read. */
@Composable
internal fun rememberSavedCover(path: Path?): ImageBitmap? {
    val key = path?.toString()
    val image by produceState(initialValue = key?.let(SavedCoverCache::get), key) {
        if (key == null || path == null) {
            value = null
            return@produceState
        }
        value = SavedCoverCache.get(key) ?: withContext(Dispatchers.IO) {
            runCatching { SkiaImage.makeFromEncoded(Files.readAllBytes(path)).toComposeImageBitmap() }.getOrNull()
        }?.also { SavedCoverCache.put(key, it) }
    }
    return image
}

/** The saved cover, or a letter tile in the source-avatar colours when there is none. Size it with [modifier]. */
@Composable
internal fun SavedCover(
    saved: SavedManga,
    modifier: Modifier = Modifier,
    radius: Dp = 14.dp,
    letterSize: TextUnit = 44.sp,
) {
    val palette = LocalShioriPalette.current
    val bitmap = rememberSavedCover(saved.coverPath)
    val shape = RoundedCornerShape(radius)
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Cover for ${saved.manga.title}",
            modifier = modifier.clip(shape),
            contentScale = ContentScale.Crop,
        )
    } else {
        val index = saved.manga.id.hashCode().ushr(1)
        Box(
            modifier = modifier.clip(shape).background(palette.avatarTiles[index % palette.avatarTiles.size]),
            contentAlignment = Alignment.Center,
        ) {
            WText(
                saved.manga.title.trim().take(1).uppercase().ifEmpty { "M" },
                style = TextStyle(fontSize = letterSize, fontWeight = FontWeight.Bold),
                color = palette.avatarLetters[index % palette.avatarLetters.size],
            )
        }
    }
}

/**
 * A text button. The click target is at least 44dp tall; the hover highlight is a 32dp rounded
 * shape inside it, shown only when [horizontalPadding] gives it room.
 */
@Composable
internal fun TextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    horizontalPadding: Dp = 0.dp,
    minHeight: Dp = 44.dp,
) {
    val palette = LocalShioriPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val rest = when {
        muted -> palette.textMuted
        palette.isDark -> Color(0xFFFFCAD4)
        else -> palette.accent
    }
    val active = when {
        muted -> palette.text
        palette.isDark -> Color(0xFFFFF1F5)
        else -> Color(0xFF8F3354)
    }
    val color by animateColorAsState(if (hovered || pressed) active else rest, tween(150), label = "text-action-color")
    val fill = when {
        horizontalPadding == 0.dp -> Color.Transparent
        pressed -> palette.accent.copy(alpha = 0.22f)
        hovered -> palette.accent.copy(alpha = 0.12f)
        else -> Color.Transparent
    }
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = minHeight)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .height(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(fill)
                .padding(horizontal = horizontalPadding),
            contentAlignment = Alignment.Center,
        ) {
            WText(text, style = MaterialTheme.typography.labelLarge, color = color, maxLines = 1)
        }
    }
}

/** Primary (rose) or secondary (outlined) button with an optional leading icon. */
@Composable
internal fun ShelfButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: ImageVector? = null,
    height: Dp = 46.dp,
    radius: Dp = 14.dp,
) {
    val palette = LocalShioriPalette.current
    val shape = RoundedCornerShape(radius)
    val foreground = if (primary) palette.onAccent else palette.text
    val padding = PaddingValues(horizontal = 16.dp)
    val content: @Composable RowScope.() -> Unit = {
        if (icon != null) {
            ShioriIcon(icon, size = 16.dp, tint = foreground)
            Spacer(Modifier.width(8.dp))
        }
        WText(text, style = MaterialTheme.typography.labelLarge, color = foreground, maxLines = 1)
    }
    val sized = modifier.height(height).controlShadow(palette, shape, primary = primary).pointerHoverIcon(PointerIcon.Hand)
    if (primary) {
        Button(
            onClick = onClick,
            modifier = sized,
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
            contentPadding = padding,
            content = content,
        )
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = sized,
            shape = shape,
            border = BorderStroke(1.dp, palette.controlBorder),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = palette.surface, contentColor = palette.text),
            contentPadding = padding,
            content = content,
        )
    }
}
