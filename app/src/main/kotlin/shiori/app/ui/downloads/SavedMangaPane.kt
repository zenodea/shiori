@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package shiori.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiori.app.library.SavedChapter
import shiori.app.library.SavedManga
import shiori.app.ui.ActionTrack
import shiori.app.ui.CaptureRevealViewport
import shiori.app.ui.CheckControl
import shiori.app.ui.LocalShioriPalette
import shiori.app.ui.PaneCard
import shiori.app.ui.ShioriIcon
import shiori.app.ui.ShioriIcons
import shiori.app.ui.SmallAction
import shiori.app.ui.TextDivider
import shiori.app.ui.VerticalOverflowFades
import shiori.app.ui.WText
import shiori.app.ui.rememberReducedMotion
import shiori.app.ui.rememberRevealBatch
import shiori.app.ui.revealItem

/**
 * A saved manga, opened: the middle pane with its header, the selection bar and the chapter rows.
 * The Export pane at its right is not part of this. Holds no app state.
 *
 * @param missingChapterCount chapters not saved yet; "Get the other <k> chapters" is hidden when null or 0.
 * @param deviceName "this Mac" or "this computer".
 * @param sourceNames source id to display name, for the meta line. Unknown sources are left out.
 */
@Composable
fun SavedMangaPane(
    manga: SavedManga,
    selectedChapterIds: Set<String>,
    missingChapterCount: Int?,
    deviceName: String,
    actions: DownloadsActions,
    modifier: Modifier = Modifier,
    sourceNames: Map<String, String> = emptyMap(),
) {
    val palette = LocalShioriPalette.current
    val mangaId = manga.manga.id
    val chapters = remember(manga.chapters) { manga.chapters.sortedBy { it.chapter.number } }
    val selectedCount = remember(chapters, selectedChapterIds) { chapters.count { it.chapter.id in selectedChapterIds } }
    PaneCard(modifier) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(Modifier.width(88.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    SavedCover(manga, Modifier.size(88.dp, 124.dp), radius = 14.dp, letterSize = 34.sp)
                    BackToShelfButton(actions.closeManga)
                }
                Column(Modifier.weight(1f).padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WText(
                        manga.manga.title,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val meta = manga.creditParts(sourceNames) +
                        "${chapterCountLabel(manga.chapters.size)} on $deviceName" +
                        formatSavedSize(manga.sizeBytes)
                    WText(
                        meta.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TabularNumbers),
                        color = palette.textMuted,
                    )
                    FlowRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ShelfButton("Read", { actions.read(mangaId, null) }, primary = true, icon = ShioriIcons.OpenBook, height = 40.dp, radius = 12.dp)
                        val missing = missingChapterCount ?: 0
                        if (missing > 0) {
                            ShelfButton(
                                if (missing == 1) "Get the other chapter" else "Get the other $missing chapters",
                                { actions.getMissing(mangaId) },
                                height = 40.dp,
                                radius = 12.dp,
                            )
                        }
                        ShelfButton("Show in folder", { actions.showFolder(mangaId) }, height = 40.dp, radius = 12.dp)
                    }
                }
            }
            TextDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val body = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = TabularNumbers)
                WText("$selectedCount", style = body.copy(fontWeight = FontWeight.Bold), color = palette.text)
                WText(" of ${chapters.size} selected", style = body, color = palette.textMuted, maxLines = 1)
                Spacer(Modifier.weight(1f))
                ActionTrack {
                    SmallAction("Select range…", actions.openRangeDialog)
                    SmallAction("All", actions.selectAll)
                    SmallAction("None", actions.selectNone)
                }
            }
            TextDivider()
            val reducedMotion = rememberReducedMotion()
            val keys = remember(chapters) { chapters.map { it.chapter.id } }
            val reveal = rememberRevealBatch(mangaId, keys, reducedMotion)
            val listState = rememberLazyListState()
            CaptureRevealViewport(reveal, listState)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(chapters, key = { it.chapter.id }) { chapter ->
                        val id = chapter.chapter.id
                        SavedChapterRow(
                            chapter = chapter,
                            selected = id in selectedChapterIds,
                            modifier = Modifier.revealItem(reveal, id, reducedMotion),
                            onToggle = { actions.toggleChapter(id) },
                            onRead = { actions.read(mangaId, id) },
                        )
                    }
                }
                VerticalOverflowFades(listState.canScrollBackward, listState.canScrollForward, palette.surface, Modifier.fillMaxSize())
            }
        }
    }
}

/** Flat, as wide as the cover, directly below it. The filled shape is 32dp inside a 44dp click target. */
@Composable
private fun BackToShelfButton(onClick: () -> Unit) {
    val palette = LocalShioriPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val pressed by interactionSource.collectIsPressedAsState()
    val rest = if (palette.isDark) Color(0xFF2B1D23) else palette.sunken
    val fill = when {
        pressed -> palette.accent.copy(alpha = 0.22f)
        hovered -> if (palette.isDark) palette.controlBorder else palette.surfaceBorder
        else -> rest
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Back to downloads" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(9.dp)).background(fill),
            contentAlignment = Alignment.Center,
        ) {
            ShioriIcon(ShioriIcons.ChevronLeft, size = 14.dp, tint = palette.text)
        }
    }
}

@Composable
private fun SavedChapterRow(
    chapter: SavedChapter,
    selected: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit,
    onRead: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val faint = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = TabularNumbers)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) palette.rowSelected else Color.Transparent)
            .clickable(role = Role.Checkbox, onClick = onToggle)
            .padding(start = 3.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        CheckControl(checked = selected, onCheckedChange = { onToggle() })
        WText(formatSavedChapterNumber(chapter.chapter.number), modifier = Modifier.widthIn(min = 34.dp), style = faint, color = palette.textFaint, maxLines = 1)
        WText(
            chapter.chapter.name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        WText(pageCountLabel(chapter.pageCount), style = faint, color = palette.textFaint, maxLines = 1)
        TextAction("Read", onRead, horizontalPadding = 10.dp)
    }
}
