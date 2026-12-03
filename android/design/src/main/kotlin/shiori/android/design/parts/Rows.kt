package shiori.android.design.parts

import shiori.android.design.motion.Motion
import androidx.compose.runtime.getValue
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular

/**
 * A list row: [leading] (number, cover, checkbox), title with an optional second line, [trailing]
 * (check, percent, button). It is as tall as its text needs. [selected] tints it.
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    selected: Boolean = false,
    /** Filled rose, for the current chapter in the reader's list. */
    current: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    minHeight: Dp = 52.dp,
    titleLines: Int = 1,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    val colors = Shiori.colors
    val background by animateColorAsState(
        when {
            current -> colors.accent
            selected -> colors.rowSelected
            else -> colors.rowSelected.copy(alpha = 0f)
        },
        Motion.spec(Motion.TAB_MS), label = "row",
    )
    val click = when {
        onClick == null -> Modifier
        onLongClick == null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> Modifier.combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
    }
    Row(
        modifier.fillMaxWidth().clip(Radius.row).background(background).then(click).heightIn(min = minHeight).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(
                title,
                color = if (current) colors.onAccent else colors.text,
                style = ShioriType.row,
                maxLines = titleLines,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(detail, color = if (current) colors.onAccent else colors.textMuted, style = ShioriType.meta.tabular())
            }
        }
        trailing()
    }
}

/** The number column of a chapter row, e.g. "031". */
@Composable
fun RowNumber(text: String, modifier: Modifier = Modifier, color: Color = Shiori.colors.textFaint) {
    Text(text, modifier.widthIn(min = 30.dp).padding(end = 14.dp), color = color, style = ShioriType.meta.tabular(), maxLines = 1)
}

/** Title row of a screen. Pads below the status bar. [onBack] adds the back button. */
@Composable
fun ScreenHeader(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    leading: @Composable RowScope.() -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .heightIn(min = 56.dp)
            .padding(start = if (onBack == null) 20.dp else 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) ShioriIconButton(ShioriIcons.Back, "Back", onBack, tint = Shiori.colors.text, iconSize = 24.dp)
        leading()
        Text(title, Modifier.weight(1f).semantics { heading() }, color = Shiori.colors.text, style = ShioriType.screenTitle)
        actions()
    }
}

/** A letter on a soft tile: the fallback for a source icon or a missing cover. */
@Composable
fun LetterTile(name: String, modifier: Modifier = Modifier, size: Dp = 28.dp, onAccent: Boolean = false) {
    val colors = Shiori.colors
    val (background, letter) = if (onAccent) colors.onAccent.copy(alpha = 0.22f) to colors.onAccent else colors.avatar(name)
    Box(modifier.size(size).clip(Radius.tile).background(background), contentAlignment = Alignment.Center) {
        Text(firstLetter(name), color = letter, style = ShioriType.label.copy(fontSize = fixed(size * 0.46f)))
    }
}

internal fun firstLetter(name: String): String {
    val start = name.trim()
    return if (start.isEmpty()) "?" else start.substring(0, start.offsetByCodePoints(0, 1)).uppercase()
}
