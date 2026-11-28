package shiori.app.ui.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import shiori.app.library.DownloadJob
import shiori.app.library.DownloadStatus
import shiori.app.library.LibraryState
import shiori.app.library.SavedChapter
import shiori.app.library.SavedManga
import shiori.app.ui.CaptureRevealViewport
import shiori.app.ui.EmptyHint
import shiori.app.ui.FigtreeFamily
import shiori.app.ui.IconActionButton
import shiori.app.ui.LoadingBlock
import shiori.app.ui.LocalShioriPalette
import shiori.app.ui.PaneCard
import shiori.app.ui.PrimaryButton
import shiori.app.ui.SecondaryButton
import shiori.app.ui.ShioriIcons
import shiori.app.ui.TextDivider
import shiori.app.ui.VerticalOverflowFades
import shiori.app.ui.WText
import shiori.app.ui.WorkbenchDialog
import shiori.app.ui.rememberReducedMotion
import shiori.app.ui.rememberRevealBatch
import shiori.app.ui.revealItem

private const val DOUBLE_CLICK_MS = 400L

/** Every cover on the shelf is this size (5:7), whatever the width of the shelf. */
private val ShelfCoverWidth = 168.dp
private val ShelfCoverHeight = 235.dp

/**
 * The Downloads shelf: the "Downloaded" card with the grid of saved manga and, at its right,
 * the 340dp detail pane for the selected one. Holds no app state; everything goes out through [actions].
 *
 * @param deviceName "this Mac" or "this computer".
 * @param sourceNames source id to display name, for the "Author · Source" line. Unknown sources are left out.
 * @param selectedMissingChapterCount chapters of the selected manga that are not saved; shows
 *   "Get the other <k>" and "<n> of <total> chapters" when it is above zero.
 */
@Composable
fun DownloadsShelf(
    library: LibraryState,
    jobs: List<DownloadJob>,
    selectedMangaId: String?,
    deviceName: String,
    actions: DownloadsActions,
    modifier: Modifier = Modifier,
    sourceNames: Map<String, String> = emptyMap(),
    selectedMissingChapterCount: Int? = null,
) {
    val selected = remember(library.manga, selectedMangaId) { library.manga.firstOrNull { it.manga.id == selectedMangaId } }
    var confirmRemove by remember { mutableStateOf<SavedManga?>(null) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PaneCard(Modifier.weight(1f).fillMaxHeight()) {
            ShelfCard(library, jobs, selected?.manga?.id, actions)
        }
        if (selected != null) {
            PaneCard(Modifier.width(340.dp).fillMaxHeight()) {
                ShelfDetail(
                    saved = selected,
                    deviceName = deviceName,
                    sourceNames = sourceNames,
                    missingChapterCount = selectedMissingChapterCount?.takeIf { it > 0 },
                    actions = actions,
                    onRemove = { confirmRemove = selected },
                )
            }
        }
    }
    confirmRemove?.let { saved ->
        RemoveMangaDialog(
            saved = saved,
            deviceName = deviceName,
            onCancel = { confirmRemove = null },
            onConfirm = {
                confirmRemove = null
                actions.removeManga(saved.manga.id)
            },
        )
    }
}

@Composable
private fun ShelfCard(
    library: LibraryState,
    jobs: List<DownloadJob>,
    selectedId: String?,
    actions: DownloadsActions,
) {
    val palette = LocalShioriPalette.current
    val items = library.manga
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WText("Downloaded", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = palette.text, maxLines = 1)
            IconActionButton(ShioriIcons.Folder, "Show folder", { actions.showFolder(null) })
        }
        TextDivider()
        when {
            !library.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingBlock("Loading downloads…")
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyHint("Nothing saved yet", "Chapters you save in Browse show up here.")
            }
            else -> ShelfGrid(items, jobs, selectedId, actions)
        }
    }
}

@Composable
private fun ShelfGrid(
    items: List<SavedManga>,
    jobs: List<DownloadJob>,
    selectedId: String?,
    actions: DownloadsActions,
) {
    val palette = LocalShioriPalette.current
    val reducedMotion = rememberReducedMotion()
    val keys = remember(items) { items.map { it.manga.id } }
    // One reveal per time the shelf appears; later library changes never replay it.
    val reveal = rememberRevealBatch(Unit, keys, reducedMotion)
    val activeJobs = remember(jobs) {
        jobs.filter { it.isActive }
            .sortedBy { if (it.status == DownloadStatus.RUNNING) 0 else 1 }
            .groupBy { it.manga.id }
            .mapValues { it.value.first() }
    }
    val gridState = rememberLazyGridState()
    val lastClick = remember { arrayOf<Any?>(null, 0L) }
    CaptureRevealViewport(reveal, gridState)
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            // Fixed cells: a wider or narrower shelf changes how many covers fit in a row, never their size.
            columns = GridCells.FixedSize(ShelfCoverWidth),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(24.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.Start),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(items, key = { it.manga.id }) { saved ->
                val id = saved.manga.id
                ShelfItem(
                    saved = saved,
                    selected = id == selectedId,
                    job = activeJobs[id],
                    // The ring is drawn 5dp outside the cover, so the reveal layer is 6dp larger than the item.
                    modifier = Modifier.revealWithOutset(6.dp, Modifier.revealItem(reveal, id, reducedMotion)),
                    onClick = {
                        val now = System.currentTimeMillis()
                        val isDoubleClick = lastClick[0] == id && now - (lastClick[1] as Long) <= DOUBLE_CLICK_MS
                        lastClick[0] = if (isDoubleClick) null else id
                        lastClick[1] = now
                        if (isDoubleClick) actions.openManga(id) else actions.selectManga(id)
                    },
                )
            }
        }
        VerticalOverflowFades(gridState.canScrollBackward, gridState.canScrollForward, palette.surface, Modifier.fillMaxSize())
    }
}

@Composable
private fun ShelfItem(
    saved: SavedManga,
    selected: Boolean,
    job: DownloadJob?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val ring = palette.accent
    Column(
        modifier = modifier
            .width(ShelfCoverWidth)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(ShelfCoverWidth, ShelfCoverHeight).drawWithContent {
                drawContent()
                if (!selected) return@drawWithContent
                // A 3dp rose ring drawn on the cover's own edge, so a selected cover is the same size as the others.
                val stroke = 3.dp.toPx()
                val corner = 14.dp.toPx() - stroke / 2
                drawRoundRect(
                    color = ring,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(corner, corner),
                    style = Stroke(stroke),
                )
            },
        ) {
            SavedCover(saved, Modifier.fillMaxSize(), radius = 14.dp, letterSize = 44.sp)
            if (job != null) DownloadingStrip(job, Modifier.align(Alignment.BottomCenter))
        }
        Column(Modifier.width(ShelfCoverWidth), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            WText(
                saved.manga.title,
                style = MaterialTheme.typography.titleSmall.copy(fontFamily = FigtreeFamily),
                color = palette.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            WText(
                "${chapterCountLabel(saved.chapters.size)} · ${formatSavedSize(saved.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TabularNumbers),
                color = palette.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The strip over the bottom of a cover while its manga is downloading. It sits on artwork, so it is dark in both themes. */
@Composable
private fun DownloadingStrip(job: DownloadJob, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    val total = job.chapterTotal.coerceAtLeast(1)
    val running = job.status == DownloadStatus.RUNNING
    val pageFraction = if (job.currentPageCount > 0) job.currentPage.toFloat() / job.currentPageCount else 0f
    val fraction = ((job.chaptersDone + pageFraction.coerceIn(0f, 1f)) / total).coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .padding(8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xE0160E11))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        WText(
            if (running) "Downloading ${(job.chaptersDone + 1).coerceAtMost(total)} of $total" else "Waiting to download",
            style = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = TabularNumbers),
            color = Color(0xFFFFF1F5),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF3A2830))) {
            Box(Modifier.fillMaxWidth(fraction).height(4.dp).clip(RoundedCornerShape(2.dp)).background(palette.accent))
        }
    }
}

@Composable
private fun ShelfDetail(
    saved: SavedManga,
    deviceName: String,
    sourceNames: Map<String, String>,
    missingChapterCount: Int?,
    actions: DownloadsActions,
    onRemove: () -> Unit,
) {
    val palette = LocalShioriPalette.current
    val mangaId = saved.manga.id
    val chapters = remember(saved.chapters) { saved.chapters.sortedBy { it.chapter.number } }
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SavedCover(saved, Modifier.size(72.dp, 102.dp), radius = 10.dp, letterSize = 28.sp)
            Column(Modifier.weight(1f).padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                WText(saved.manga.title, style = MaterialTheme.typography.titleMedium, color = palette.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val credit = saved.creditParts(sourceNames)
                if (credit.isNotEmpty()) {
                    WText(credit.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                val count = saved.chapters.size
                WText(
                    if (missingChapterCount != null) "$count of ${count + missingChapterCount} chapters on $deviceName"
                    else "${chapterCountLabel(count)} on $deviceName",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TabularNumbers),
                    color = palette.textFaint,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShelfButton("Read", { actions.read(mangaId, null) }, Modifier.weight(1f), primary = true, icon = ShioriIcons.OpenBook)
            ShelfButton("Export to Kindle", { actions.exportToKindle(mangaId) }, Modifier.weight(1f))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                WText("Chapters", style = MaterialTheme.typography.labelLarge, color = palette.textMuted)
                Spacer(Modifier.weight(1f))
                if (missingChapterCount != null) {
                    TextAction("Get the other $missingChapterCount", { actions.getMissing(mangaId) })
                }
            }
            val reducedMotion = rememberReducedMotion()
            val keys = remember(chapters) { chapters.map { it.chapter.id } }
            val reveal = rememberRevealBatch(mangaId, keys, reducedMotion)
            val listState = rememberLazyListState()
            CaptureRevealViewport(reveal, listState)
            Box(Modifier.weight(1f, fill = false).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.sunken)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(chapters, key = { it.chapter.id }) { chapter ->
                        DetailChapterRow(
                            chapter = chapter,
                            modifier = Modifier.revealItem(reveal, chapter.chapter.id, reducedMotion),
                            onRead = { actions.read(mangaId, chapter.chapter.id) },
                        )
                    }
                }
                VerticalOverflowFades(listState.canScrollBackward, listState.canScrollForward, palette.sunken, Modifier.matchParentSize())
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconActionButton(ShioriIcons.Folder, "Show in folder", { actions.showFolder(mangaId) })
            Spacer(Modifier.weight(1f))
            IconActionButton(
                ShioriIcons.Trash,
                "Remove from $deviceName",
                onRemove,
                tint = palette.textMuted,
                hoverTint = if (palette.isDark) Color(0xFFFFCAD4) else palette.accent,
            )
        }
    }
}

@Composable
private fun DetailChapterRow(chapter: SavedChapter, modifier: Modifier, onRead: () -> Unit) {
    val palette = LocalShioriPalette.current
    val faint = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = TabularNumbers)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.raised)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WText(formatSavedChapterNumber(chapter.chapter.number), modifier = Modifier.widthIn(min = 28.dp), style = faint, color = palette.textFaint, maxLines = 1)
        WText(
            chapter.chapter.name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge,
            color = palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        WText(pageCountLabel(chapter.pageCount), style = faint, color = palette.textFaint, maxLines = 1)
        TextAction("Read", onRead, horizontalPadding = 10.dp)
    }
}

@Composable
private fun RemoveMangaDialog(saved: SavedManga, deviceName: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    val palette = LocalShioriPalette.current
    WorkbenchDialog(onDismissRequest = onCancel, maxWidth = 460.dp) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 360.dp, max = 460.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WText("Remove from $deviceName?", style = MaterialTheme.typography.titleLarge, color = palette.text)
                WText(
                    "${saved.manga.title}: ${chapterCountLabel(saved.chapters.size)} (${formatSavedSize(saved.sizeBytes)}) will be deleted from $deviceName. You can download them again later.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    SecondaryButton("Cancel", onCancel)
                    PrimaryButton("Remove", onConfirm)
                }
            }
        }
    }
}

/**
 * Lets the reveal layer of a shelf item reach [outset] past the item on every side. While an item
 * fades in, its layer is drawn through an offscreen buffer that cuts off everything outside the
 * layer, which hid the selection ring (it sits outside the cover) until the fade had ended.
 * The item keeps its size and place in the grid.
 */
private fun Modifier.revealWithOutset(outset: Dp, reveal: Modifier): Modifier =
    layout { measurable, constraints ->
        val extra = outset.roundToPx() * 2
        val placeable = measurable.measure(constraints.offset(horizontal = extra, vertical = extra))
        layout((placeable.width - extra).coerceAtLeast(0), (placeable.height - extra).coerceAtLeast(0)) {
            placeable.place(-extra / 2, -extra / 2)
        }
    }.then(reveal).padding(outset)
