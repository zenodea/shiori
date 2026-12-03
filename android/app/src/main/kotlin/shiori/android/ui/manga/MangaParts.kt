package shiori.android.ui.manga

import androidx.compose.animation.core.spring
import androidx.compose.animation.scaleOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import shiori.android.design.layout.LocalWindowLayout
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.Motion
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ShioriIconButton
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.reader.ChapterState

/** PackageManager.FEATURE_SENSOR_HINGE_ANGLE, which is newer than the oldest Android Shiori runs on. */
private const val HINGE_SENSOR = "android.hardware.sensor.hinge_angle"

/** "this phone", or "this tablet" on a large screen that does not fold. */
@Composable
@ReadOnlyComposable
internal fun thisDevice(): String {
    val layout = LocalWindowLayout.current
    // A split screen beside the fold has no hinge of its own, so the device is asked too.
    val folds = layout.hinge != null || LocalContext.current.packageManager.hasSystemFeature(HINGE_SENSOR)
    return if (!folds && minOf(layout.size.width, layout.size.height) >= 600.dp) "this tablet" else "this phone"
}

/** "30 of 42 on this phone" */
@Composable
@ReadOnlyComposable
internal fun onDevice(saved: Int, total: Int?): String = when {
    total == null -> "$saved on ${thisDevice()}"
    saved == 0 -> chapterCount(total)
    else -> "$saved of $total on ${thisDevice()}"
}

/** True when text is so large that rows of text should become columns. */
@Composable
@ReadOnlyComposable
internal fun largeText(): Boolean = LocalDensity.current.fontScale >= 1.5f

/** The old state fades out, then the new one fades in, in the same place: text never slides. */
internal fun stateChange(reducedMotion: Boolean): ContentTransform {
    val enter: FiniteAnimationSpec<Float> = if (reducedMotion) snap() else tween(120, delayMillis = 70, easing = Motion.ease)
    val exit: FiniteAnimationSpec<Float> = if (reducedMotion) snap() else tween(70, easing = Motion.ease)
    return ContentTransform(
        targetContentEnter = fadeIn(enter),
        initialContentExit = fadeOut(exit),
        sizeTransform = null,
    )
}

/** The old mark shrinks away and the new one springs in. */
private fun pop() = ContentTransform(
    targetContentEnter = fadeIn(tween(140, delayMillis = 60)) + scaleIn(spring(dampingRatio = 0.5f, stiffness = 420f), initialScale = 0.5f),
    initialContentExit = fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.6f),
    sizeTransform = null,
)

/** The end of a chapter row: download, percent with a cancel mark, or the check. */
@Composable
internal fun ChapterStateButton(state: ChapterState, spoken: String, onDownload: () -> Unit, onCancel: () -> Unit) {
    val reduced = LocalReducedMotion.current
    AnimatedContent(
        targetState = state,
        contentKey = { it::class },
        transitionSpec = { if (reduced) stateChange(true) else pop() },
        contentAlignment = Alignment.Center,
        label = "chapter state",
    ) { shown ->
        when (shown) {
            ChapterState.Saved -> Box(Modifier.size(48.dp), Alignment.Center) {
                Icon(ShioriIcons.Check, "On ${thisDevice()}", Modifier.size(17.dp), tint = Shiori.colors.accentText)
            }
            ChapterState.Missing -> ShioriIconButton(ShioriIcons.Download, "Download $spoken", onDownload, iconSize = 19.dp)
            ChapterState.Queued -> ActiveButton(null, spoken, onCancel)
            is ChapterState.Downloading -> ActiveButton(shown.percent, spoken, onCancel)
        }
    }
}

@Composable
private fun ActiveButton(percent: Int?, spoken: String, onCancel: () -> Unit) {
    val colors = Shiori.colors
    Row(
        Modifier
            .clip(Radius.row)
            .clickable(onClick = onCancel)
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .padding(horizontal = 8.dp)
            .clearAndSetSemantics {
                contentDescription = "Cancel download of $spoken"
                stateDescription = if (percent == null) "Queued" else "$percent percent"
                role = Role.Button
                onClick { onCancel(); true }
            },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (percent == null) {
            Text("Queued", color = colors.textMuted, style = ShioriType.small)
        } else {
            Text("$percent%", color = colors.accentText, style = ShioriType.nav.tabular())
        }
        Icon(ShioriIcons.Close, null, Modifier.size(13.dp), tint = colors.textMuted)
    }
}

/** Three lines that open on a tap. */
@Composable
internal fun Description(text: String, expanded: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Shiori.colors
    var overflows by remember(text) { mutableStateOf(false) }
    val canToggle = overflows || expanded
    Column(
        modifier
            .clip(RoundedCornerShape(2.dp)) // more would cut into the letters
            .then(
                if (!canToggle) Modifier else {
                    Modifier
                        .clickable(onClickLabel = if (expanded) "Show less" else "Show more", role = Role.Button, onClick = onToggle)
                        .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                },
            )
            .animateContentSize(Motion.spec(Motion.FADE_MS)),
    ) {
        Text(
            text,
            color = colors.text2,
            style = ShioriType.body,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (canToggle) {
            Box(Modifier.heightIn(min = 28.dp), Alignment.CenterStart) {
                Text(
                    if (expanded) "Less" else "More",
                    Modifier.clearAndSetSemantics {},
                    color = colors.accentText,
                    style = ShioriType.label.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}

/** Wide enough for every number in the list, so titles line up from 1 to 1000.5. */
@Composable
internal fun numberWidth(numbers: List<String>): Dp {
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val density = LocalDensity.current
    return remember(numbers, density) {
        // Digits are equally wide, so the longest text is the widest.
        val longest = numbers.maxByOrNull { it.length }.orEmpty()
        if (longest.isEmpty()) 0.dp else with(density) { measurer.measure(longest, ShioriType.meta.tabular()).size.width.toDp() + 1.dp }
    }
}
