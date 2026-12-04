package shiori.android.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.Motion
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import kotlin.math.roundToInt

/** Left and right panes around a vertical fold, or the halves of a large window. */
internal val splitControls: Boolean
    @Composable get() = LocalWindowLayout.current.let { it.twoPane && it.hinge?.isVertical != false }

/** Space taken by system bars and cutouts, whether the bars are showing or not. */
@OptIn(ExperimentalLayoutApi::class)
internal val readerInsets: WindowInsets
    @Composable get() = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)

/** What lies over the pages. Nothing of it is on the hinge. */
@Composable
internal fun BoxScope.Controls(
    reader: ReaderState,
    visible: Boolean,
    onBack: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenSettings: () -> Unit,
    rightToLeft: Boolean,
    onStrip: ((Boolean) -> Unit)? = null,
) {
    val layout = LocalWindowLayout.current
    val split = splitControls
    val hinge = layout.hinge?.bounds?.takeIf { layout.hinge?.isVertical == true }
    // Not mirrored: the fold is where it is.
    val insets = readerInsets.asPaddingValues()
    val direction = LocalLayoutDirection.current
    val side = if (split) 20.dp else 8.dp
    val left = insets.calculateStartPadding(direction) + side
    val right = insets.calculateEndPadding(direction) + side
    val gap = 24.dp
    val leftEnd = hinge?.left ?: (layout.size.width / 2)
    val rightStart = hinge?.right ?: (layout.size.width / 2)

    Glide(visible, from = (-32).dp, Modifier.align(Alignment.TopStart)) {
        Row(
            Modifier.fillMaxWidth().padding(start = left, end = right, top = insets.calculateTopPadding() + 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(ShioriIcons.Back, "Back to ${reader.mangaTitle}", onBack, primary = true)
            val pill = if (split) Modifier.widthIn(max = (leftEnd - left - 58.dp - gap).coerceAtLeast(96.dp)) else Modifier
            Box(Modifier.weight(1f), contentAlignment = if (split) Alignment.CenterStart else Alignment.Center) {
                ChapterPill(reader.chapter, reader.spokenChapter.ifEmpty { "Chapters" }, onOpenChapters, pill)
            }
            if (onStrip != null) RoundButton(if (reader.scrolls) ShioriIcons.Book else ShioriIcons.Strip, if (reader.scrolls) "Read as pages" else "Read as a long strip", { onStrip(!reader.scrolls) })
            RoundButton(ShioriIcons.Sliders, "Reading settings", onOpenSettings)
        }
    }
    if (reader.count > 0) {
        val place = if (split) {
            Modifier.align(Alignment.BottomEnd).padding(end = right).width(layout.size.width - rightStart - gap - right)
        } else {
            Modifier.align(Alignment.BottomCenter).padding(start = left + 8.dp, end = right + 8.dp).widthIn(max = 560.dp)
        }
        Glide(visible, from = 48.dp, place.padding(bottom = insets.calculateBottomPadding() + 16.dp)) { Toolbar(reader, rightToLeft) }
    }
}

/** Fades and slides in from [from] its place. */
@Composable
private fun Glide(visible: Boolean, from: Dp, modifier: Modifier, content: @Composable () -> Unit) {
    val distance = with(LocalDensity.current) { from.roundToPx() }
    val fade: FiniteAnimationSpec<Float> = Motion.spec(Motion.FADE_MS)
    val slide: FiniteAnimationSpec<IntOffset> = Motion.spec(Motion.PANEL_MS)
    AnimatedVisibility(
        visible, modifier,
        enter = fadeIn(fade) + slideInVertically(slide) { distance },
        exit = fadeOut(fade) + slideOutVertically(slide) { distance },
    ) { content() }
}

@Composable
private fun Modifier.floating(shape: Shape): Modifier {
    val colors = Shiori.colors
    return shadow(10.dp, shape).background(colors.surface, shape).border(1.dp, colors.controlBorder, shape).clip(shape)
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit, primary: Boolean = false) {
    ShioriIconButton(
        icon, label, onClick,
        Modifier.floating(Radius.pill),
        tint = if (primary) Shiori.colors.text else Shiori.colors.text2,
    )
}

@Composable
private fun ChapterPill(chapter: ReaderChapter?, spoken: String, onClick: () -> Unit, modifier: Modifier) {
    val colors = Shiori.colors
    Row(
        modifier
            .floating(RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClickLabel = "Show chapters", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = spoken }
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!chapter?.number.isNullOrBlank()) {
            Text(chapter.number, Modifier.clearAndSetSemantics {}, colors.textFaint, style = ShioriType.control.tabular(), maxLines = 1)
        }
        Text(
            if (chapter == null) "Chapters" else chapter.title.ifBlank { "Chapter" }, Modifier.weight(1f, fill = false).clearAndSetSemantics {}, colors.text,
            style = ShioriType.control, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Icon(ShioriIcons.Down, null, Modifier.size(14.dp), tint = colors.accentText)
    }
}

/** Next, slider, counter and previous, in the direction pages are read, whatever the language. */
@Composable
private fun Toolbar(reader: ReaderState, rightToLeft: Boolean) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    var preview by remember(reader.loadKey) { mutableStateOf<Int?>(null) }
    val pages = preview?.let { it..it } ?: reader.visiblePages
    Row(
        Modifier
            .fillMaxWidth()
            .floating(RoundedCornerShape(28.dp))
            .pointerInput(Unit) {} // Taps beside the buttons do not reach the page.
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TurnButton(reader, forward = rightToLeft, atLeft = true)
        PageSlider(reader, pages, Modifier.weight(1f)) { preview = it }
        Counter(pages, reader.count)
        TurnButton(reader, forward = !rightToLeft, atLeft = false)
    }
}

@Composable
private fun TurnButton(reader: ReaderState, forward: Boolean, atLeft: Boolean) {
    val many = if (reader.frame.isSpread) "pages" else "page"
    ShioriIconButton(
        if (atLeft) ShioriIcons.Back else ShioriIcons.Forward,
        if (reader.scrolls) if (forward) "Scroll down" else "Scroll up" else if (forward) "Next $many" else "Previous $many",
        onClick = { reader.turn(forward) },
        tint = Shiori.colors.text,
        background = Shiori.colors.sunken,
        iconSize = 20.dp,
        enabled = reader.canTurn(forward),
    )
}

@Composable
private fun Counter(pages: IntRange, count: Int) {
    val colors = Shiori.colors
    val shown = if (pages.first == pages.last) "${pages.first + 1}" else "${pages.first + 1}–${pages.last + 1}"
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(colors.text, fontWeight = FontWeight.SemiBold)) { append(shown) }
            append(" / $count")
        },
        Modifier.widthIn(min = 58.dp).clearAndSetSemantics {},
        color = colors.textMuted,
        style = ShioriType.meta.tabular(),
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

/** Shows the page while it is dragged and goes there when let go. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageSlider(reader: ReaderState, pages: IntRange, modifier: Modifier, onPreview: (Int?) -> Unit) {
    val colors = Shiori.colors
    val last = (reader.count - 1).coerceAtLeast(1)
    var target by remember(reader.loadKey) { mutableStateOf<Int?>(null) }
    CompositionLocalProvider(LocalLayoutDirection provides if (reader.rightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Slider(
            value = (target ?: pages.first).toFloat(),
            onValueChange = {
                target = it.roundToInt()
                onPreview(target)
            },
            onValueChangeFinished = {
                target?.let(reader::jumpTo)
                target = null
                onPreview(null)
            },
            modifier = modifier.semantics {
                contentDescription = "Page"
                stateDescription = pagesText(pages, reader.count)
            },
            enabled = reader.count > 1,
            valueRange = 0f..last.toFloat(),
            steps = (last - 1).coerceAtLeast(0),
            thumb = {
                // As tall as a finger needs.
                Box(Modifier.size(18.dp, 48.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(18.dp).background(colors.accent, Radius.pill)) }
            },
            track = { state ->
                val part = state.value / last
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 4.dp).drawBehind {
                        val height = 4.dp.toPx()
                        val corner = CornerRadius(height / 2)
                        val filled = size.width * part
                        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - filled else 0f
                        drawRoundRect(colors.track, size = Size(size.width, height), cornerRadius = corner)
                        drawRoundRect(colors.accent, Offset(x, 0f), Size(filled, height), corner)
                    },
                )
            },
        )
    }
}
