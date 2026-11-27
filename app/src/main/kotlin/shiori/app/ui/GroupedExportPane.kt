package shiori.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import shiori.app.library.sanitiseFileName
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import shiori.app.device.KindleDeviceStatus
import shiori.core.Chapter
import shiori.core.ExportPlan
import shiori.core.ExportRoute

/**
 * The right pane: "Export to Kindle | Save to <device>" on top, then the export controls or the
 * download summary. A manga opened from the Downloads shelf is already saved, so it gets the
 * export controls alone.
 */
@Composable
internal fun WorkbenchRightPane(
    state: WorkbenchUiState,
    onEvent: (WorkbenchEvent) -> Unit,
    modifier: Modifier = Modifier,
    kindlePickerInitiallyExpanded: Boolean = false,
) {
    val palette = LocalShioriPalette.current
    val exportOnly = state.openedSavedMangaId != null
    val mode = if (exportOnly) RightPaneMode.EXPORT else state.rightPaneMode
    Column(modifier) {
        if (!exportOnly) {
            SegmentedTrack(
                selectedIndex = if (mode == RightPaneMode.EXPORT) 0 else 1,
                optionCount = 2,
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 16.dp),
                trackColor = palette.surface,
                height = 44.dp,
            ) {
                SegmentedOption("Export to Kindle", mode == RightPaneMode.EXPORT, { onEvent(WorkbenchEvent.SetRightPaneMode(RightPaneMode.EXPORT)) }, Modifier.weight(1f))
                SegmentedOption("Save to $thisDeviceName", mode == RightPaneMode.SAVE, { onEvent(WorkbenchEvent.SetRightPaneMode(RightPaneMode.SAVE)) }, Modifier.weight(1f))
            }
        }
        if (mode == RightPaneMode.SAVE) SaveToDevicePane(state, onEvent, Modifier.weight(1f).fillMaxWidth())
        else GroupedExportPane(state, onEvent, Modifier.weight(1f).fillMaxWidth(), kindlePickerInitiallyExpanded)
    }
}

/** SAVE mode: where the selected chapters go, how many are already there, and the Download button. */
@Composable
private fun SaveToDevicePane(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    val manga = state.selectedManga
    val selectedCount = state.selectedChapterIds.size
    val alreadySaved = state.selectedChapterIds.count { it in state.savedChapterIds }
    val toDownload = selectedCount - alreadySaved
    val savedFolder = manga?.let { open -> state.library.manga.firstOrNull { it.manga.id == open.id } }?.folder?.takeUnless { state.isFakeMode }
    val path = when {
        savedFolder != null -> displayOutputPath(savedFolder.toString())
        manga != null -> "${state.downloadsDirectory.trimEnd('/')}/${sanitiseFileName(manga.title)}"
        else -> state.downloadsDirectory
    }
    val pink = if (palette.isDark) palette.pillTintText else palette.accent
    val scroll = rememberScrollState()
    Box(modifier) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                WText("Download", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = palette.text)
                WText("$selectedCount ${if (selectedCount == 1) "chapter" else "chapters"} selected", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted)
            }
            ExportSection("Saved in") {
                ExportControlCard {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ShioriIcon(ShioriIcons.Folder, size = 16.dp, tint = palette.textMuted)
                        // The path wraps onto more lines; it is never cut.
                        SelectionContainer(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            WText(path, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = palette.text2)
                        }
                        Box(
                            Modifier.heightIn(min = 44.dp).widthIn(min = 52.dp).clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { onEvent(WorkbenchEvent.ShowMangaFolder(manga?.id)) }
                                .semantics { contentDescription = "Show folder $path" },
                            contentAlignment = Alignment.Center,
                        ) {
                            WText("Show", style = MaterialTheme.typography.labelLarge, color = pink)
                        }
                    }
                }
            }
            ExportSection("Chapters") {
                ExportControlCard(radius = 16.dp) {
                    Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SaveCountRow(ShioriIcons.Check, pink, "Already on $thisDeviceName", alreadySaved)
                        SaveCountRow(ShioriIcons.Download, palette.textMuted, "To download", toDownload)
                    }
                }
            }
            PrimaryButton(
                "Download $toDownload ${if (toDownload == 1) "chapter" else "chapters"}",
                { onEvent(WorkbenchEvent.DownloadSelectedChapters) },
                Modifier.fillMaxWidth(),
                enabled = manga != null && toDownload > 0,
                height = 50.dp,
            )
        }
        VerticalOverflowFades(scroll.canScrollBackward, scroll.canScrollForward, palette.bg, Modifier.matchParentSize())
    }
}

@Composable
private fun SaveCountRow(icon: ImageVector, iconTint: Color, label: String, count: Int) {
    val palette = LocalShioriPalette.current
    Row(
        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(palette.raised).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ShioriIcon(icon, size = 14.dp, tint = iconTint)
        WText(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        WText(count.toString(), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted)
    }
}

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
    val kindleStatus = state.kindleDeviceStatus
    val missingMtpTools = kindleStatus is KindleDeviceStatus.Unavailable && isMtpToolsMissing(kindleStatus.helpText)
    val deliveryProblems = remember(missingCalibre, missingMtpTools) {
        buildList {
            if (missingCalibre) add(DeliveryProblem.CALIBRE)
            if (missingMtpTools) add(DeliveryProblem.MTP_TOOLS)
        }
    }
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
        // The warning button makes the description row 44dp tall instead of one 18dp line.
        val helpHeight = if (deliveryProblems.isEmpty()) 0.dp else 26.dp
        // 98dp is the "After export" section: label, 52dp row and the gap above it.
        val minimumHeight = 918.dp + (pathHeight + 12.dp - 46.dp).coerceAtLeast(0.dp) + helpHeight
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
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            WText(
                                if (state.route == ExportRoute.SEND_TO_KINDLE) "EPUB for Send to Kindle." else "AZW3 files for USB transfer.",
                                Modifier.weight(1f),
                                style = smallText,
                                color = palette.textMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (deliveryProblems.isNotEmpty()) DeliveryProblemsButton(deliveryProblems)
                        }
                        // Missing MTP tools are explained by the warning button, not by an inline line.
                        if (!missingMtpTools) KindleConnectionStatusLine(kindleStatus) { onEvent(WorkbenchEvent.EjectKindle) }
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
                    ExportSection("After export") {
                        ExportControlCard {
                            Row(Modifier.fillMaxWidth().height(52.dp).padding(start = 12.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                WText("Keep chapters on $thisDeviceName", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                ToggleSwitch(state.keepChaptersAfterExport, "Keep chapters on $thisDeviceName") { onEvent(WorkbenchEvent.SetKeepChaptersAfterExport(it)) }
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

/** A set-up problem that stops USB delivery. Explained in the popover of [DeliveryProblemsButton]. */
private enum class DeliveryProblem { CALIBRE, MTP_TOOLS }

/** Warning triangle with an exclamation mark, on the 24×24 grid of [ShioriIcons]. */
private val WarningTriangle: ImageVector by lazy {
    ShioriIcons.stroked("Warning", "M12 4.5L21 19.5H3zM12 10.5v4M12 17.2v.1", 2f)
}

/**
 * The warning button at the right end of the Delivery description. Its popover hangs below it,
 * opens at its final size and closes on an outside click or Esc.
 */
@Composable
private fun DeliveryProblemsButton(problems: List<DeliveryProblem>) {
    val palette = LocalShioriPalette.current
    val density = LocalDensity.current
    var open by remember { mutableStateOf(false) }
    val tint = if (palette.isDark) Color(0xFFFFCAD4) else palette.accent
    val label = problems.joinToString(" ") { problemTitle(it) + "." } + " Show how to fix it."
    // Shifted 8dp right so the triangle, not the 44dp target, lines up with the right end of the control above.
    Box(Modifier.offset(x = 8.dp)) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(10.dp))
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable(role = Role.Button) { open = !open }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            ShioriIcon(WarningTriangle, size = 18.dp, tint = tint)
        }
        if (open) {
            Popup(
                alignment = Alignment.TopEnd,
                offset = with(density) { IntOffset(-8.dp.roundToPx(), 42.dp.roundToPx()) },
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
            ) {
                val shape = RoundedCornerShape(16.dp)
                val shadowColor = if (palette.isDark) Color.Black.copy(alpha = 0.45f) else palette.text.copy(alpha = 0.12f)
                Surface(
                    modifier = Modifier.width(300.dp).shadow(if (palette.isDark) 28.dp else 24.dp, shape, ambientColor = shadowColor, spotColor = shadowColor),
                    shape = shape,
                    color = palette.surface,
                    contentColor = palette.text,
                    border = BorderStroke(1.dp, palette.controlBorder),
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        problems.forEachIndexed { index, problem ->
                            if (index > 0) TextDivider()
                            DeliveryProblemBlock(problem)
                        }
                    }
                }
            }
        }
    }
}

private fun problemTitle(problem: DeliveryProblem): String = when (problem) {
    DeliveryProblem.CALIBRE -> "Calibre is not installed"
    DeliveryProblem.MTP_TOOLS -> "MTP tools are missing"
}

/** Title, what does not work, numbered steps, then a muted note that Send to Kindle still works. */
@Composable
private fun DeliveryProblemBlock(problem: DeliveryProblem) {
    val palette = LocalShioriPalette.current
    val isMac = remember { System.getProperty("os.name").orEmpty().contains("mac", ignoreCase = true) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WText(problemTitle(problem), style = MaterialTheme.typography.titleSmall, color = palette.text)
        when (problem) {
            DeliveryProblem.CALIBRE -> {
                WText("Shiori needs Calibre to make AZW3 files, so it cannot export for a USB cable.", style = MaterialTheme.typography.bodyMedium, color = palette.text2)
                ProblemStep(1, "Install Calibre from calibre-ebook.com")
                ProblemStep(2, "Restart Shiori")
                WText("Send to Kindle works without Calibre.", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
            }
            DeliveryProblem.MTP_TOOLS -> {
                WText("Shiori cannot see a Kindle on a USB cable, so it cannot copy files to it.", style = MaterialTheme.typography.bodyMedium, color = palette.text2)
                ProblemStep(1, if (isMac) "Open Terminal" else "Open a terminal")
                ProblemStep(2, "Run this command:", command = if (isMac) "brew install libmtp" else "sudo apt install libmtp-runtime mtp-tools")
                ProblemStep(3, "Restart Shiori")
                WText("Send to Kindle works without these tools.", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
            }
        }
    }
}

/** One numbered step. A [command] is shown under the text in a monospace chip whose text can be selected. */
@Composable
private fun ProblemStep(number: Int, text: String, command: String? = null) {
    val palette = LocalShioriPalette.current
    val body = MaterialTheme.typography.bodyMedium
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        WText("$number.", Modifier.width(16.dp), style = body.copy(fontFeatureSettings = "tnum"), color = palette.textMuted, maxLines = 1)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            WText(text, style = body, color = palette.text)
            if (command != null) {
                val chipShape = RoundedCornerShape(8.dp)
                Box(
                    Modifier.fillMaxWidth().clip(chipShape).background(palette.sunken)
                        .border(1.dp, palette.controlBorder, chipShape)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                    SelectionContainer {
                        WText(command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = palette.text)
                    }
                }
            }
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
