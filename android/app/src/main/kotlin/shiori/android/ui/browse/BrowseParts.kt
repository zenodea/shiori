package shiori.android.ui.browse

import shiori.android.ui.manga.stateChange
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import shiori.android.design.motion.LocalReducedMotion
import shiori.android.design.motion.pressScale
import shiori.android.design.parts.ShioriIconButton
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiori.android.catalog.coverSource
import shiori.android.catalog.toRef
import shiori.android.design.motion.Motion
import shiori.android.design.parts.Cover
import shiori.android.design.parts.Radius
import shiori.android.design.parts.ShioriIcons
import shiori.android.design.parts.Skeleton
import shiori.android.design.parts.surface
import shiori.android.design.theme.Shiori
import shiori.android.design.theme.ShioriType
import shiori.android.design.theme.tabular
import shiori.android.nav.sharedCover
import shiori.android.ui.manga.thisDevice
import shiori.android.ui.repositories.SourceIcon
import shiori.android.ui.repositories.languageCode
import shiori.android.ui.repositories.languageName
import shiori.android.ui.repositories.opensHere
import shiori.app.library.SavedManga
import shiori.core.Manga

@Composable
internal fun SourceChips(
    groups: List<SourceGroup>,
    selected: SourceGroup?,
    onSelect: (SourceGroup) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    scroll: ScrollState,
    edge: Dp = 0.dp,
    /** Null when there is only one source. */
    onAll: (() -> Unit)? = null,
) {
    val colors = Shiori.colors
    Row(
        modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = edge, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.selectableGroup().semantics { contentDescription = "Sources" },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (onAll != null) {
                val on = selected == null
                val fill by animateColorAsState(if (on) colors.accent else colors.surface, Motion.spec(Motion.THUMB_MS), label = "chip")
                Row(
                    Modifier
                        .pressScale(0.96f)
                        .surface(Radius.row, fill, if (on) colors.accent else colors.surfaceBorder, elevation = 2.dp)
                        .selectable(on, role = Role.Tab, onClick = onAll)
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(ShioriIcons.Search, null, Modifier.size(18.dp), tint = if (on) colors.onAccent else colors.textMuted)
                    Text("All", color = if (on) colors.onAccent else colors.text, style = ShioriType.control, maxLines = 1)
                }
            }
            groups.forEach { group ->
                val on = group.key == selected?.key
                val fill by animateColorAsState(if (on) colors.accent else colors.surface, Motion.spec(Motion.THUMB_MS), label = "chip")
                val words by animateColorAsState(if (on) colors.onAccent else colors.text, Motion.spec(Motion.THUMB_MS), label = "chip text")
                Row(
                    Modifier
                        .pressScale(0.96f)
                        .surface(Radius.row, fill, if (on) colors.accent else colors.surfaceBorder, elevation = 2.dp)
                        .selectable(on, role = Role.Tab) { onSelect(group) }
                        .heightIn(min = 48.dp)
                        .padding(start = 8.dp, end = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SourceIcon(group.name, group.iconUrl, onAccent = on)
                    Text(group.name, color = words, style = ShioriType.control, maxLines = 1)
                }
            }
        }
        Box(
            Modifier.surface(Radius.row, elevation = 2.dp).clickable(role = Role.Button, onClick = onAdd).size(48.dp),
            contentAlignment = Alignment.Center,
        ) { Icon(ShioriIcons.Plus, "Add a source", Modifier.size(20.dp), tint = colors.accentText) }
    }
}

/** The source's languages; the current one has a check, the arrow turns while the menu is open. */
@Composable
internal fun LanguageChoice(
    group: SourceGroup,
    selected: String,
    menu: MutableState<Boolean>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Shiori.colors
    var open by menu
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.spec(Motion.THUMB_MS), label = "arrow")
    Box(modifier) {
        Row(
            Modifier
                .surface(Radius.row, elevation = 2.dp)
                .clickable(role = Role.DropdownList) { open = true }
                .semantics(mergeDescendants = true) { contentDescription = "Language: ${languageName(selected)}" }
                .heightIn(min = 56.dp)
                .widthIn(min = 64.dp)
                .padding(start = 12.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(languageCode(selected), Modifier.clearAndSetSemantics {}, color = colors.text, style = ShioriType.control, maxLines = 1)
            Icon(ShioriIcons.Down, null, Modifier.size(14.dp).rotate(turn), tint = colors.accentText)
        }
        DropdownMenu(open, { open = false }, shape = Radius.row, containerColor = colors.raised) {
            group.sources.forEach { source ->
                val on = source.lang == selected
                DropdownMenuItem(
                    text = { Text(languageName(source.lang), color = colors.text, style = ShioriType.body) },
                    onClick = {
                        open = false
                        onSelect(source.lang)
                    },
                    modifier = Modifier.opensHere(on).heightIn(min = 48.dp).semantics {
                        role = Role.RadioButton
                        this.selected = on
                    },
                    trailingIcon = { if (on) Icon(ShioriIcons.Check, null, Modifier.size(18.dp), tint = colors.accentText) },
                )
            }
        }
    }
}

/** Popular or Latest, behind one button. */
@Composable
internal fun OrderChoice(selected: Listing, menu: MutableState<Boolean>, onSelect: (Listing) -> Unit) {
    val colors = Shiori.colors
    var open by menu
    Box {
        ShioriIconButton(
            ShioriIcons.Filter,
            "Order: ${selected.label}",
            { open = true },
            tint = if (selected == Listing.POPULAR) colors.text2 else colors.accentText,
        )
        DropdownMenu(open, { open = false }, shape = Radius.row, containerColor = colors.raised) {
            Listing.entries.forEach { listing ->
                val on = listing == selected
                DropdownMenuItem(
                    text = { Text(listing.label, color = colors.text, style = ShioriType.body) },
                    onClick = {
                        open = false
                        onSelect(listing)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).widthIn(min = 160.dp).semantics {
                        role = Role.RadioButton
                        this.selected = on
                    },
                    trailingIcon = { if (on) Icon(ShioriIcons.Check, null, Modifier.size(18.dp), tint = colors.accentText) },
                )
            }
        }
    }
}

private val Listing.label: String get() = if (this == Listing.POPULAR) "Popular" else "Latest"

internal sealed interface CountLine {
    data object Loading : CountLine
    data object None : CountLine
    data class Known(val count: Int) : CountLine
}

@Composable
internal fun ResultCard(
    manga: Manga,
    saved: SavedManga?,
    count: CountLine,
    onClick: () -> Unit,
    loadCount: suspend () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    val colors = Shiori.colors
    LaunchedEffect(manga.id, count == CountLine.Loading) { loadCount() }
    Row(
        modifier
            .pressScale(0.98f)
            .fillMaxWidth()
            .surface(Radius.card)
            .clickable(role = Role.Button, onClickLabel = "open", onClick = onClick)
            .padding(if (large) 14.dp else 12.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(if (large) 16.dp else 14.dp),
    ) {
        val width = if (large) 92.dp else 76.dp
        // A fixed size: the cover measures itself with constraints and so has no intrinsic one.
        Box(Modifier.size(width, width * 7 / 5)) {
            Cover(manga.coverSource(saved), Modifier.sharedCover(manga.toRef()).width(width), Radius.row)
        }
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(if (large) 4.dp else 3.dp),
        ) {
            Text(
                manga.title,
                color = colors.text,
                style = if (large) ShioriType.cardTitle.copy(fontSize = 17.sp) else ShioriType.cardTitle,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            manga.author?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = colors.textMuted, style = ShioriType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val reduced = LocalReducedMotion.current
            AnimatedContent(count, contentKey = { it::class }, transitionSpec = { stateChange(reduced) }, label = "count") { line ->
                when (line) {
                    CountLine.Loading -> Skeleton(Modifier.padding(vertical = 3.dp).size(84.dp, 12.dp).clearAndSetSemantics {})
                    is CountLine.Known -> Text(chapters(line.count), color = colors.textMuted, style = ShioriType.meta.tabular())
                    CountLine.None -> Spacer(Modifier)
                }
            }
            if (saved != null && saved.chapters.isNotEmpty()) {
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(ShioriIcons.Check, null, Modifier.size(14.dp), tint = colors.accentText)
                    Text("${saved.chapters.size} on ${thisDevice()}", color = colors.accentText, style = ShioriType.label.tabular())
                }
            }
        }
    }
}

internal fun chapters(count: Int): String = if (count == 1) "1 chapter" else "$count chapters"
