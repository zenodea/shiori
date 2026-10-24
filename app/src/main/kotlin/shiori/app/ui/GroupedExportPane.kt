package shiori.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import shiori.core.Chapter
import shiori.core.ExportPlan
import shiori.core.ExportRoute

/** Layout A: surface controls on a transparent pane, with a flexible file list. */
@Composable
internal fun GroupedExportPane(
    state: WorkbenchUiState,
    onEvent: (WorkbenchEvent) -> Unit,
    modifier: Modifier = Modifier,
    kindlePickerInitiallyExpanded: Boolean = false,
) {
    val palette = LocalShioriPalette.current
    val selected = remember(state.chapters, state.selectedChapterIds) {
        state.chapters.filter { it.id in state.selectedChapterIds }
            .sortedWith(compareBy<Chapter> { it.number }.thenBy { it.uploadDate })
    }
    val parts = remember(selected, state.chaptersPerFile, state.appearance.firstPartNumber) {
        ExportPlan.planParts(selected, state.chaptersPerFile, state.appearance.firstPartNumber)
    }
    val path = displayOutputPath(state.outputDirectory)
    val missingCalibre = state.route == ExportRoute.USB && !state.calibreAvailable
    val help = if (missingCalibre) state.calibreHelpText ?: "USB export requires Calibre. Install it, or use Send to Kindle." else null
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val smallText = MaterialTheme.typography.bodySmall
    BoxWithConstraints(modifier) {
        // At short window heights (or with an unusually long path) allow a safety
        // scroll rather than clipping controls. At normal height only Files scrolls.
        val pathWidth = with(density) { (maxWidth - 154.dp).coerceAtLeast(1.dp).roundToPx() }
        val pathHeight = with(density) {
            measurer.measure(path, smallText, constraints = Constraints(maxWidth = pathWidth)).size.height.toDp()
        }
        val helpHeight = if (help == null) 0.dp else with(density) {
            measurer.measure(help, smallText, constraints = Constraints(maxWidth = (maxWidth - 24.dp).roundToPx())).size.height.toDp() + 8.dp
        }
        val minimumHeight = 820.dp + (pathHeight + 12.dp - 46.dp).coerceAtLeast(0.dp) + helpHeight
        val contentHeight = maxHeight.coerceAtLeast(minimumHeight)
        val paneScroll = rememberScrollState()
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(paneScroll)) {
                Column(
                    Modifier.fillMaxWidth().height(contentHeight).padding(horizontal = 12.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        WText("Export", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = palette.text)
                        WText("${parts.size} ${if (parts.size == 1) "file" else "files"}", style = smallText, color = palette.textMuted)
                    }
                    ExportSection("Device") {
                        KindlePicker(state.kindleModel, { onEvent(WorkbenchEvent.SetKindleModel(it)) }, kindlePickerInitiallyExpanded)
                    }
                    ExportSection("Delivery") {
                        SegmentedTrack(
                            selectedIndex = if (state.route == ExportRoute.SEND_TO_KINDLE) 0 else 1,
                            optionCount = 2,
                            modifier = Modifier.fillMaxWidth(),
                            trackColor = palette.surface,
                            height = 44.dp,
                        ) {
                            SegmentedOption("Send to Kindle", state.route == ExportRoute.SEND_TO_KINDLE, { onEvent(WorkbenchEvent.SetRoute(ExportRoute.SEND_TO_KINDLE)) }, Modifier.weight(1f))
                            SegmentedOption("USB cable", state.route == ExportRoute.USB, { onEvent(WorkbenchEvent.SetRoute(ExportRoute.USB)) }, Modifier.weight(1f))
                        }
                        WText(if (state.route == ExportRoute.SEND_TO_KINDLE) "EPUB for Send to Kindle." else "AZW3 files for USB transfer.", style = smallText, color = palette.textMuted)
                        KindleConnectionStatusLine(state.kindleDeviceStatus) { onEvent(WorkbenchEvent.EjectKindle) }
                        if (help != null) WText(help, style = smallText, color = palette.pillStatusText)
                    }
                    ExportSection("Pages") {
                        ExportControlCard {
                            Column {
                                Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        WText("Crop margins", style = MaterialTheme.typography.labelLarge, color = palette.text)
                                        WText("Trim plain white or black borders", style = smallText, color = palette.textFaint)
                                    }
                                    ToggleSwitch(state.cropPageMargins, "Crop margins") { onEvent(WorkbenchEvent.SetCropPageMargins(it)) }
                                }
                                TextDivider()
                                Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    WText("Chapters per file", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = palette.text)
                                    StepperButton("−", "Decrease chapters per file", state.chaptersPerFile > 1) { onEvent(WorkbenchEvent.SetChaptersPerFile(state.chaptersPerFile - 1)) }
                                    Box(Modifier.widthIn(min = 24.dp).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                                        WText(state.chaptersPerFile.toString(), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"), color = palette.text)
                                    }
                                    StepperButton("+", "Increase chapters per file", state.chaptersPerFile < Int.MAX_VALUE) { onEvent(WorkbenchEvent.SetChaptersPerFile(state.chaptersPerFile + 1)) }
                                }
                            }
                        }
                    }
                    ExportSection("Book") {
                        BookCard(state, onOpen = { onEvent(WorkbenchEvent.OpenExportAppearance) })
                    }
                    ExportSection("Save to") {
                        ExportControlCard {
                            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FolderIcon()
                                SelectionContainer(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                    WText(path, Modifier.fillMaxWidth(), style = smallText, color = palette.text2)
                                }
                                Box(
                                    Modifier.width(72.dp).heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
                                        .clickable(role = Role.Button) { onEvent(WorkbenchEvent.ChooseOutputFolder) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    WText("Choose…", style = MaterialTheme.typography.labelLarge, color = if (palette.isDark) palette.pillTintText else palette.accent)
                                }
                            }
                        }
                    }
                    ExportSection("Files", Modifier.weight(1f)) {
                        val filesScroll = rememberLazyListState()
                        ExportControlCard(Modifier.fillMaxWidth().weight(1f), radius = 16.dp) {
                            Box(Modifier.fillMaxSize()) {
                                LazyColumn(state = filesScroll, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (parts.isEmpty()) item {
                                        WText("Select chapters to preview files.", style = smallText, color = palette.textMuted)
                                    }
                                    items(parts) { part ->
                                        Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(palette.raised).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            WText(part.label, Modifier.weight(1f), style = smallText, color = palette.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (part.chapters.all { it.pageCount != null }) {
                                                val count = part.chapters.sumOf { it.pageCount ?: 0 }
                                                WText("$count pages", style = smallText, color = palette.textMuted, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                                VerticalOverflowFades(filesScroll.canScrollBackward, filesScroll.canScrollForward, palette.surface, Modifier.matchParentSize(), fadeSize = 16.dp)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SecondaryButton("Preview", { onEvent(WorkbenchEvent.OpenPreview) }, Modifier.weight(1f), height = 50.dp)
                        PrimaryButton(
                            "Export", { onEvent(WorkbenchEvent.StartExport) },
                            Modifier.weight(1f).semantics { contentDescription = if (state.route == ExportRoute.USB) "Export for USB" else "Export for Send to Kindle" },
                            enabled = selected.isNotEmpty() && !missingCalibre,
                            height = 50.dp,
                        )
                    }
                }
            }
            VerticalOverflowFades(paneScroll.canScrollBackward, paneScroll.canScrollForward, palette.bg, Modifier.matchParentSize())
        }
    }
}

@Composable
private fun ExportSection(label: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalShioriPalette.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WText(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = palette.textMuted)
        content()
    }
}

@Composable
private fun ExportControlCard(modifier: Modifier = Modifier.fillMaxWidth(), radius: Dp = 12.dp, content: @Composable () -> Unit) {
    val palette = LocalShioriPalette.current
    val shape = RoundedCornerShape(radius)
    Surface(
        modifier = modifier.controlShadow(palette, shape),
        shape = shape,
        color = palette.surface,
        border = if (palette.isDark) BorderStroke(1.dp, palette.surfaceBorder) else null,
        content = content,
    )
}

/** Title and cover-label summary; opens the Title & cover editor once a manga is open. */
@Composable
private fun BookCard(state: WorkbenchUiState, onOpen: () -> Unit) {
    val palette = LocalShioriPalette.current
    val manga = state.selectedManga
    val title = state.appearance.title.ifBlank { manga?.title.orEmpty() }
    val cover = if (state.appearance.coverLabelEnabled) "Cover text: ${state.appearance.coverLabelTemplate}" else "Cover text: off"
    val actionColor = if (palette.isDark) palette.pillTintText else palette.accent
    ExportControlCard {
        Row(
            Modifier.fillMaxWidth().height(52.dp)
                .clickable(enabled = manga != null, role = Role.Button, onClick = onOpen)
                .padding(horizontal = 12.dp)
                .semantics { contentDescription = "Edit title and cover" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                WText(
                    if (manga == null) "Open a manga to set its title" else title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (manga == null) palette.textMuted else palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (manga != null) WText(cover, style = MaterialTheme.typography.bodySmall, color = palette.textFaint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (manga != null) WText("Edit", style = MaterialTheme.typography.labelLarge, color = actionColor)
        }
    }
}

@Composable
internal fun ToggleSwitch(checked: Boolean, description: String, onChange: (Boolean) -> Unit) {
    val palette = LocalShioriPalette.current
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(8.dp))
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(38.dp, 22.dp).clip(CircleShape).background(if (checked) palette.accent else palette.controlBorder).padding(2.dp)) {
            Box(Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).size(18.dp).clip(CircleShape).background(palette.onAccent))
        }
    }
}

@Composable
internal fun FolderIcon() {
    val palette = LocalShioriPalette.current
    Canvas(Modifier.size(18.dp)) {
        val folder = Path().apply {
            moveTo(size.width * 0.08f, size.height * 0.22f)
            lineTo(size.width * 0.4f, size.height * 0.22f)
            lineTo(size.width * 0.5f, size.height * 0.36f)
            lineTo(size.width * 0.92f, size.height * 0.36f)
            lineTo(size.width * 0.92f, size.height * 0.82f)
            lineTo(size.width * 0.08f, size.height * 0.82f)
            close()
        }
        drawPath(folder, palette.textMuted, style = Stroke(1.5.dp.toPx()))
    }
}
