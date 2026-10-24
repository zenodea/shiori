package shiori.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiori.core.Manga

@Composable
fun WText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = LocalShioriPalette.current.text,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    Text(
        text = text,
        modifier = modifier,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
    )
}

@Composable
fun VerticalOverflowFades(
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
    background: Color,
    modifier: Modifier = Modifier,
    fadeSize: Dp = 20.dp,
) {
    if (!canScrollBackward && !canScrollForward) return
    Box(modifier) {
        if (canScrollBackward) {
            Spacer(
                Modifier.align(Alignment.TopCenter).fillMaxWidth().height(fadeSize).background(
                    Brush.verticalGradient(listOf(background, background.copy(alpha = 0f))),
                ),
            )
        }
        if (canScrollForward) {
            Spacer(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(fadeSize).background(
                    Brush.verticalGradient(listOf(background.copy(alpha = 0f), background)),
                ),
            )
        }
    }
}

@Composable
fun HorizontalOverflowFades(
    canScrollBackward: Boolean,
    canScrollForward: Boolean,
    background: Color,
    modifier: Modifier = Modifier,
    fadeSize: Dp = 20.dp,
) {
    if (!canScrollBackward && !canScrollForward) return
    Box(modifier) {
        if (canScrollBackward) {
            Spacer(
                Modifier.align(Alignment.CenterStart).fillMaxHeight().width(fadeSize).background(
                    Brush.horizontalGradient(listOf(background, background.copy(alpha = 0f))),
                ),
            )
        }
        if (canScrollForward) {
            Spacer(
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(fadeSize).background(
                    Brush.horizontalGradient(listOf(background.copy(alpha = 0f), background)),
                ),
            )
        }
    }
}

@Composable
fun PaneCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val shape = RoundedCornerShape(20.dp)
    val panelModifier = if (palette.isDark) {
        Modifier
            .shadow(5.dp, shape, ambientColor = Color.Black.copy(alpha = 0.22f), spotColor = Color.Black.copy(alpha = 0.3f))
            .border(1.dp, palette.surfaceBorder, shape)
    } else {
        Modifier.shadow(8.dp, shape = shape, ambientColor = Color(0x0F3B2A30), spotColor = Color(0x0F3B2A30))
    }
    Surface(
        modifier = modifier.then(panelModifier),
        shape = shape,
        color = palette.surface,
        contentColor = palette.text,
        tonalElevation = 0.dp,
    ) {
        content()
    }
}

/** Explicit downward shadows render consistently in Desktop's software and GPU backends. */
fun Modifier.controlShadow(
    palette: ShioriPalette,
    shape: Shape,
    primary: Boolean = false,
    enabled: Boolean = true,
): Modifier = dropShadow(
    shape,
    Shadow(
        radius = if (primary) 9.dp else 5.dp,
        offset = DpOffset(0.dp, if (primary) 5.dp else 3.dp),
        color = (if (primary) palette.accent else if (palette.isDark) Color.Black else palette.text)
            .copy(alpha = (if (primary) 0.24f else if (palette.isDark) 0.38f else 0.13f) * if (enabled) 1f else 0.45f),
    ),
)

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 50.dp,
) {
    val palette = LocalShioriPalette.current
    val shape = RoundedCornerShape(14.dp)
    Button(
        onClick = onClick,
        modifier = modifier.height(height).controlShadow(palette, shape, primary = true, enabled = enabled),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.accent,
            contentColor = palette.onAccent,
            disabledContainerColor = palette.accent.copy(alpha = 0.34f),
            disabledContentColor = palette.onAccent.copy(alpha = 0.72f),
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
    ) {
        WText(text, style = MaterialTheme.typography.labelLarge, color = palette.onAccent, maxLines = 1)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 46.dp,
    enabled: Boolean = true,
    loading: Boolean = false,
) {
    val palette = LocalShioriPalette.current
    val shape = RoundedCornerShape(14.dp)
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(height).controlShadow(palette, shape, enabled = enabled),
        enabled = enabled,
        shape = shape,
        border = BorderStroke(1.dp, palette.controlBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = palette.surface,
            contentColor = palette.text,
            disabledContentColor = palette.textMuted,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            WText(text, modifier = if (loading) Modifier.alpha(0f) else Modifier, style = MaterialTheme.typography.labelLarge, color = if (enabled) palette.text else palette.textMuted, maxLines = 1)
            if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
        }
    }
}

@Composable
internal fun SkeletonLine(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(5.dp)).background(LocalShioriPalette.current.controlBorder.copy(alpha = 0.55f)))
}

@Composable
fun SmallAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    minWidth: Dp = 44.dp,
) {
    val palette = LocalShioriPalette.current
    val bg = if (selected) palette.accent else Color.Transparent
    val fg = if (selected) palette.onAccent else palette.text
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = minWidth, minHeight = 44.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(if (enabled) bg else palette.sunken)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        WText(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = if (enabled) fg else palette.textFaint,
            maxLines = 1,
        )
    }
}

@Composable
fun SegmentedOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalShioriPalette.current
    val labelColor by animateColorAsState(
        targetValue = if (selected) palette.onAccent else palette.text2,
        animationSpec = tween(durationMillis = 200),
        label = "segmented-label-color",
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(9.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        WText(
            text,
            modifier = Modifier.padding(horizontal = 10.dp),
            style = MaterialTheme.typography.labelMedium,
            color = labelColor,
            maxLines = 1,
        )
    }
}

@Composable
fun SegmentedTrack(
    selectedIndex: Int,
    optionCount: Int,
    modifier: Modifier = Modifier,
    trackColor: Color = LocalShioriPalette.current.sunken,
    height: Dp = 48.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val palette = LocalShioriPalette.current
    val count = optionCount.coerceAtLeast(1)
    BoxWithConstraints(
        modifier = modifier
            .controlShadow(palette, RoundedCornerShape(12.dp))
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(trackColor)
            .padding(4.dp),
    ) {
        val thumbWidth = (maxWidth - 2.dp * (count - 1)) / count
        val thumbOffset by animateDpAsState(
            targetValue = (thumbWidth + 2.dp) * selectedIndex.coerceIn(0, count - 1),
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            label = "segmented-thumb-offset",
        )
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .width(thumbWidth)
                .fillMaxHeight()
                .clip(RoundedCornerShape(9.dp))
                .background(palette.accent),
        )
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

@Composable
fun ActionTrack(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    val palette = LocalShioriPalette.current
    Row(
        modifier = modifier
            .shadow(4.dp, RoundedCornerShape(12.dp), ambientColor = Color.Black.copy(alpha = if (palette.isDark) 0.24f else 0.08f), spotColor = Color.Black.copy(alpha = if (palette.isDark) 0.3f else 0.12f))
            .height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.sunken)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    background: Color = LocalShioriPalette.current.pillTint,
    color: Color = LocalShioriPalette.current.pillTintText,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = background,
        contentColor = color,
    ) {
        WText(
            text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
        )
    }
}

@Composable
fun rememberRemoteImageBitmap(image: ImageBitmap?): ImageBitmap? = remember(image) { image }

// Approximately 120%; 125% also clears the ~10% baked margin in the MangaDex icon.
private const val SOURCE_ICON_SCALE = 1.25f

@Composable
fun AvatarTile(
    letter: String,
    index: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    iconUrl: String? = null,
    iconBytes: ImageBitmap? = null,
    onLoadIcon: (String, Int, Int) -> Unit = { _, _, _ -> },
    onReleaseIcon: (String) -> Unit = {},
) {
    val palette = LocalShioriPalette.current
    val base = palette.avatarTiles[index % palette.avatarTiles.size]
    val letterColor = palette.avatarLetters[index % palette.avatarLetters.size]
    val bitmap = rememberRemoteImageBitmap(iconBytes)
    val targetSizePx = with(LocalDensity.current) { (28.dp.roundToPx() * 2 * SOURCE_ICON_SCALE).toInt() }
    LaunchedEffect(iconUrl) {
        iconUrl?.takeIf(String::isNotBlank)?.let { onLoadIcon(it, targetSizePx, targetSizePx) }
    }
    DisposableEffect(iconUrl) {
        val url = iconUrl?.takeIf(String::isNotBlank)
        onDispose { url?.let(onReleaseIcon) }
    }
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color.White.copy(alpha = 0.22f) else base),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(bitmap, contentDescription = "$letter source icon", modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = SOURCE_ICON_SCALE; scaleY = SOURCE_ICON_SCALE }, contentScale = ContentScale.Crop)
        } else {
            WText(
                letter.take(1).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) palette.onAccent else letterColor,
            )
        }
    }
}

@Composable
fun MangaCover(
    manga: Manga,
    bytes: ImageBitmap?,
    onLoad: (String, Int, Int) -> Unit,
    onRelease: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val bitmap = rememberRemoteImageBitmap(bytes)
    val targetWidthPx = with(LocalDensity.current) { (if (compact) 58.dp else 88.dp).roundToPx() * 2 }
    val targetHeightPx = with(LocalDensity.current) { (if (compact) 80.dp else 124.dp).roundToPx() * 2 }
    LaunchedEffect(manga.coverUrl) {
        manga.coverUrl?.takeIf(String::isNotBlank)?.let { onLoad(it, targetWidthPx, targetHeightPx) }
    }
    DisposableEffect(manga.coverUrl) {
        val url = manga.coverUrl?.takeIf(String::isNotBlank)
        onDispose { url?.let(onRelease) }
    }
    if (bitmap == null) {
        FakeCover(manga, modifier, compact)
    } else {
        Image(
            bitmap = bitmap,
            contentDescription = "Cover for ${manga.title}",
            modifier = modifier
                .size(if (compact) 58.dp else 88.dp, if (compact) 80.dp else 124.dp)
                .clip(RoundedCornerShape(12.dp)),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
fun FakeCover(
    manga: Manga,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val palette = LocalShioriPalette.current
    val index = manga.id.hashCode().ushr(1) % palette.avatarTiles.size
    val tileColor = palette.avatarTiles[index]
    val height = if (compact) 80.dp else 124.dp
    val width = if (compact) 58.dp else 88.dp
    Box(
        modifier = modifier
            .size(width, height)
            .clip(RoundedCornerShape(12.dp))
            .background(tileColor),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                modifier = Modifier
                    .size(if (compact) 26.dp else 44.dp)
                    .clip(CircleShape)
                    .background(if (palette.isDark) palette.accent.copy(alpha = 0.8f) else palette.surface.copy(alpha = 0.75f)),
                contentAlignment = Alignment.Center,
            ) {
                WText(
                    manga.title.firstOrNull()?.uppercase() ?: "M",
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.text,
                )
            }
            if (!compact) {
                WText(
                    manga.title.take(16),
                    modifier = Modifier.padding(horizontal = 5.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.text2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun LoadingBlock(label: String, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(color = palette.accent, trackColor = palette.divider, modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
        WText(label, color = palette.textMuted, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun EmptyHint(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val palette = LocalShioriPalette.current
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WText(title, style = MaterialTheme.typography.titleMedium, color = palette.text)
        WText(body, style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
    }
}

@Composable
fun InsetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalShioriPalette.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = palette.sunken,
        contentColor = palette.text,
        tonalElevation = 0.dp,
    ) {
        Column(content = content)
    }
}

@Composable
fun TextDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LocalShioriPalette.current.divider))
}

@Composable
fun SectionTitle(title: String, trailing: (@Composable () -> Unit)? = null) {
    val palette = LocalShioriPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WText(title, style = MaterialTheme.typography.titleMedium, color = palette.text)
        if (trailing != null) trailing()
        else Spacer(Modifier.width(0.dp))
    }
}

@Composable
fun CheckControl(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val palette = LocalShioriPalette.current
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.size(44.dp),
        enabled = enabled,
        colors = CheckboxDefaults.colors(
            checkedColor = palette.accent,
            uncheckedColor = palette.controlBorder,
            checkmarkColor = palette.onAccent,
            disabledCheckedColor = palette.accent.copy(alpha = 0.4f),
            disabledUncheckedColor = palette.controlBorder.copy(alpha = 0.6f),
        ),
    )
}
