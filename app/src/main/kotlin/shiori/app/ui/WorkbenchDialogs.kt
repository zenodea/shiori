@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package shiori.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import shiori.app.fake.FakeWorkbenchStateHolder
import org.jetbrains.skia.Image as SkiaImage

@Composable
fun WorkbenchDialogs(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    if (state.showRepositoryManager) RepositoryManagerDialog(state, onEvent)
    if (state.showRepositoryTrustWarning) RepositoryTrustDialog(onEvent)
    if (state.showRangeDialog) RangeSelectionDialog(state, onEvent)
    if (state.showPreview) PreviewDialog(state, onEvent)
    if (state.showExportProgress) ExportProgressDialog(state, onEvent)
    if (state.showCloseWithExportsWarning) RunningExportsQuitDialog(onEvent)
    if (state.showSettings) SettingsDialog(state, onEvent)
    if (state.showDemoStates) DemoStatesDialog(onEvent)
}

@Composable
private fun RepositoryManagerDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.CloseRepositoryManager) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp).heightIn(max = 760.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.surface,
            contentColor = palette.text,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        WText("Repositories and extensions", style = MaterialTheme.typography.titleLarge, color = palette.text)
                        WText("Manage repositories and their source extensions.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                    }
                    SmallAction("Close", { onEvent(WorkbenchEvent.CloseRepositoryManager) })
                }
                TextDivider()
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WText("Repositories", style = MaterialTheme.typography.titleSmall, color = palette.text)
                    if (state.repositories.isEmpty()) {
                        EmptyHint("No repositories", "Add a Mihon-compatible repository URL below.")
                    }
                    state.repositories.forEach { repo ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.raised,
                            border = androidx.compose.foundation.BorderStroke(1.dp, palette.divider),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    WText(repo.name, style = MaterialTheme.typography.labelLarge, color = palette.text)
                                    WText(repo.url, style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                SmallAction("Remove", { onEvent(WorkbenchEvent.RemoveRepository(repo.id)) })
                            }
                        }
                    }
                    WText("Add repository", style = MaterialTheme.typography.titleSmall, color = palette.text)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InputBox(
                            value = state.repositoryUrlDraft,
                            onValueChange = { onEvent(WorkbenchEvent.RepositoryUrlChanged(it)) },
                            placeholder = "https://example.org/repo/index.min.json",
                            modifier = Modifier.weight(1f),
                        )
                        PrimaryButton("Add", { onEvent(WorkbenchEvent.AddRepository) }, enabled = state.repositoryUrlDraft.isNotBlank() && !state.repositoriesLoading, height = 44.dp)
                    }
                    TextDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WText("Source extensions", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = palette.text)
                        val languages = listOf("All", "EN", "JP", "ES")
                        SegmentedTrack(
                            selectedIndex = languages.indexOf(state.languageFilter).coerceAtLeast(0),
                            optionCount = languages.size,
                            modifier = Modifier.width(200.dp),
                        ) {
                            languages.forEach { language ->
                                SegmentedOption(
                                    text = language,
                                    selected = state.languageFilter == language,
                                    onClick = { onEvent(WorkbenchEvent.SetLanguageFilter(language)) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    InputBox(
                        value = state.extensionSearchQuery,
                        onValueChange = { onEvent(WorkbenchEvent.ExtensionSearchChanged(it)) },
                        placeholder = "Search extensions (e.g. MangaDex)",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (state.repositoriesLoading) {
                        WText("Loading repositories and extensions…", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    }
                    state.repositoryOperationError?.let { message ->
                        WText(message, style = MaterialTheme.typography.bodySmall, color = palette.pillStatusText)
                    }
                    val query = state.extensionSearchQuery.trim()
                    val extensions = state.extensions.filter { extension ->
                        (state.languageFilter == "All" || extension.language.equals(state.languageFilter, true) || extension.language.equals("all", true)) &&
                            (query.isBlank() || extension.name.contains(query, true) || extension.id.contains(query, true))
                    }
                    if (extensions.isEmpty() && !state.repositoriesLoading) {
                        EmptyHint("No extensions found", "Choose another language or search term, or add a repository.")
                    }
                    extensions.take(100).forEach { extension ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, palette.divider),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    WText(extension.name, style = MaterialTheme.typography.labelLarge, color = palette.text)
                                    WText("${extension.language} · ${statusLabel(extension.status)}", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                                }
                                val busy = state.busyExtensionId == extension.id
                                when (extension.status) {
                                    ExtensionStatus.AVAILABLE -> PrimaryButton(
                                        if (busy) "Installing…" else "Install",
                                        { onEvent(WorkbenchEvent.SetExtensionStatus(extension.id, ExtensionStatus.AVAILABLE)) },
                                        enabled = !busy,
                                        height = 44.dp,
                                    )
                                    ExtensionStatus.INSTALLED -> SecondaryButton(
                                        if (busy) "Working…" else "Uninstall",
                                        { onEvent(WorkbenchEvent.SetExtensionStatus(extension.id, ExtensionStatus.INSTALLED)) },
                                        enabled = !busy,
                                        height = 44.dp,
                                    )
                                    ExtensionStatus.UPDATE_AVAILABLE -> PrimaryButton(
                                        if (busy) "Updating…" else "Update",
                                        { onEvent(WorkbenchEvent.SetExtensionStatus(extension.id, ExtensionStatus.UPDATE_AVAILABLE)) },
                                        enabled = !busy,
                                        height = 44.dp,
                                    )
                                }
                            }
                        }
                    }
                    if (extensions.size > 100) {
                        WText("Showing the first 100 matches. Search to narrow the list.", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    }
                }
                if (state.isFakeMode) {
                    Surface(shape = RoundedCornerShape(12.dp), color = palette.pillStatus) {
                        WText(
                            "Demo repositories are simulated; no third-party code is installed.",
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.pillStatusText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepositoryTrustDialog(onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.CancelAddRepository) }) {
        Surface(shape = RoundedCornerShape(18.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 360.dp, max = 460.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WText("Add this repository?", style = MaterialTheme.typography.titleLarge, color = palette.text)
                WText(
                    "Repositories can provide extensions that run code on this computer. Add only a repository you trust.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textMuted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    SecondaryButton("Cancel", { onEvent(WorkbenchEvent.CancelAddRepository) })
                    PrimaryButton("Add repository", { onEvent(WorkbenchEvent.ConfirmAddRepository) })
                }
            }
        }
    }
}

@Composable
private fun InputBox(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.surface)
            .border(1.dp, palette.controlBorder, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.text),
            cursorBrush = SolidColor(palette.accent),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty()) WText(placeholder, style = MaterialTheme.typography.bodyMedium, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
    }
}

@Composable
private fun RangeSelectionDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.CloseRangeDialog) }) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 360.dp, max = 460.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                WText("Select chapter range", style = MaterialTheme.typography.titleLarge, color = palette.text)
                WText("Choose chapter numbers to include. Decimal chapters are supported.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        WText("From chapter", style = MaterialTheme.typography.labelLarge, color = palette.text)
                        InputBox(state.rangeFrom, { onEvent(WorkbenchEvent.RangeFromChanged(it)) }, "1")
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        WText("To chapter", style = MaterialTheme.typography.labelLarge, color = palette.text)
                        InputBox(state.rangeTo, { onEvent(WorkbenchEvent.RangeToChanged(it)) }, "10")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    SecondaryButton("Cancel", { onEvent(WorkbenchEvent.CloseRangeDialog) })
                    PrimaryButton("Apply", { onEvent(WorkbenchEvent.ApplyRange) })
                }
            }
        }
    }
}

@Composable
private fun PreviewDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val pageCount = if (state.isFakeMode) FakeWorkbenchStateHolder.PREVIEW_PAGE_COUNT else state.previewPages.size
    val ratio = state.kindleModel.widthPx.toFloat() / state.kindleModel.heightPx.toFloat()
    val previewBytes = state.previewPages.getOrNull(state.previewPageIndex)
    val previewBitmap = remember(previewBytes) { previewBytes?.let { SkiaImage.makeFromEncoded(it).toComposeImageBitmap() } }
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.ClosePreview) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.widthIn(max = 880.dp).fillMaxWidth().heightIn(max = 760.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.surface,
            contentColor = palette.text,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        WText("Preview pages", style = MaterialTheme.typography.titleLarge, color = palette.text)
                        WText("Processed page preview · ${state.kindleModel.displayName}", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    }
                    SmallAction("Close", { onEvent(WorkbenchEvent.ClosePreview) })
                }
                BoxWithConstraints(Modifier.fillMaxWidth().height(500.dp), contentAlignment = Alignment.Center) {
                    val maxPageHeight = (maxHeight - 12.dp).coerceAtLeast(260.dp)
                    Box(
                        modifier = Modifier
                            .heightIn(max = maxPageHeight)
                            .aspectRatio(ratio)
                            .widthIn(max = 380.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (palette.isDark) Color(0xFF2E292B) else Color(0xFFD8D2CE))
                            .border(1.dp, palette.controlBorder, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        when {
                            state.previewLoading -> CircularProgressIndicator(color = palette.accent, trackColor = palette.divider)
                            state.previewError != null -> WText(state.previewError, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                            previewBitmap != null -> Image(
                                bitmap = previewBitmap,
                                contentDescription = "Processed Kindle page ${state.previewPageIndex + 1} in right-to-left reading order",
                                modifier = Modifier.fillMaxSize().padding(8.dp),
                                contentScale = ContentScale.Fit,
                            )
                            state.isFakeMode -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                WText("Processed Kindle page", style = MaterialTheme.typography.titleSmall, color = if (palette.isDark) Color(0xFFE5DCDF) else Color(0xFF5B5052))
                                WText("${state.kindleModel.widthPx} × ${state.kindleModel.heightPx}", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = if (palette.isDark) Color(0xFFB8AEB1) else Color(0xFF756A6A))
                                WText("Sample ${state.previewPageIndex + 1}", style = MaterialTheme.typography.labelMedium, color = palette.accent)
                            }
                            else -> WText("Select a chapter to preview its processed pages.", modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp)) {
                    items(pageCount) { index ->
                        val isSelected = index == state.previewPageIndex
                        Box(
                            modifier = Modifier
                                .size(width = 56.dp, height = 76.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSelected) palette.rowSelected else palette.sunken)
                                .border(if (isSelected) 2.dp else 1.dp, if (isSelected) palette.accent else palette.controlBorder, RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button) { onEvent(WorkbenchEvent.MovePreviewPage(index - state.previewPageIndex) ) }
                                .semantics { selected = isSelected },
                            contentAlignment = Alignment.Center,
                        ) {
                            WText("${index + 1}", style = MaterialTheme.typography.labelMedium, color = if (isSelected) palette.accent else palette.textMuted)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("‹ Previous", { onEvent(WorkbenchEvent.MovePreviewPage(-1)) }, enabled = state.previewPageIndex > 0)
                    WText(if (pageCount > 0) "Page ${state.previewPageIndex + 1} of $pageCount" else "No pages", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = palette.text, maxLines = 1)
                    SecondaryButton("Next ›", { onEvent(WorkbenchEvent.MovePreviewPage(1)) }, enabled = state.previewPageIndex < pageCount - 1)
                }
            }
        }
    }
}

@Composable
private fun ExportProgressDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val status = state.exportStatus ?: ExportUiStatus.RUNNING
    val targetProgress = if (state.exportTotalPages <= 0) 0f else state.exportCurrentPage.toFloat() / state.exportTotalPages
    val progress by animateFloatAsState(targetProgress.coerceIn(0f, 1f), animationSpec = tween(200), label = "export-progress")
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.RunExportInBackground) }) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 420.dp, max = 560.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WText(
                        when (status) {
                            ExportUiStatus.QUEUED -> "Export queued"
                            ExportUiStatus.RUNNING -> "Exporting ${state.exportTitle ?: "manga"}…"
                            ExportUiStatus.COMPLETE -> "Export complete"
                            ExportUiStatus.CANCELLED -> "Export cancelled"
                            ExportUiStatus.FAILED -> "Export failed"
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.text,
                    )
                    SmallAction(
                        "×",
                        { onEvent(WorkbenchEvent.RunExportInBackground) },
                        modifier = Modifier.semantics { contentDescription = "Run export in background" },
                    )
                }
                when (status) {
                    ExportUiStatus.QUEUED -> {
                        WText("This export is queued and will start when a slot opens.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("Run in background", { onEvent(WorkbenchEvent.RunExportInBackground) }, Modifier.weight(1f))
                            SecondaryButton("Cancel export", { onEvent(WorkbenchEvent.CancelExport) }, Modifier.weight(1f))
                        }
                    }
                    ExportUiStatus.RUNNING -> {
                        WText(
                            "Part ${state.exportPartIndex + 1} of ${state.exportParts.size} · page ${state.exportPageIndex} of ${state.exportPageTotal}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = palette.textMuted,
                        )
                        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(palette.sunken)) {
                            Box(Modifier.fillMaxWidth(progress).height(8.dp).clip(CircleShape).background(palette.accent))
                        }
                        WText(state.exportMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            state.exportParts.forEachIndexed { index, part ->
                                val partStatus = when {
                                    index < state.exportPartIndex -> "Ready"
                                    index == state.exportPartIndex -> "Working…"
                                    else -> "Waiting"
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    WText(part.label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = palette.text)
                                    WText(partStatus, style = MaterialTheme.typography.bodySmall, color = if (index == state.exportPartIndex) palette.accent else palette.textMuted)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("Run in background", { onEvent(WorkbenchEvent.RunExportInBackground) }, Modifier.weight(1f))
                            SecondaryButton("Cancel export", { onEvent(WorkbenchEvent.CancelExport) }, Modifier.weight(1f))
                        }
                    }
                    ExportUiStatus.COMPLETE -> {
                        WText("Files written to ${state.exportOutputDirectory.ifBlank { state.outputDirectory }}", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            state.filesWritten.forEach { file ->
                                WText("•  $file", style = MaterialTheme.typography.bodySmall, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        state.activeExportJobId?.let { jobId ->
                            state.exportJobs.firstOrNull { it.id == jobId }?.let { job ->
                                KindleCopyControls(
                                    job = job,
                                    copyState = state.kindleCopyStates[job.id],
                                    onCopy = { onEvent(WorkbenchEvent.CopyJobToKindle(job.id)) },
                                    onCancel = { onEvent(WorkbenchEvent.CancelKindleCopy(job.id)) },
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                            SecondaryButton("Show in folder", { onEvent(WorkbenchEvent.ShowInFolder) })
                            PrimaryButton("Done", { onEvent(WorkbenchEvent.CloseExportProgress) })
                        }
                    }
                    ExportUiStatus.CANCELLED -> {
                        WText("Export was stopped. No incomplete files were kept.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                        PrimaryButton("Close", { onEvent(WorkbenchEvent.CloseExportProgress) }, Modifier.align(Alignment.End))
                    }
                    ExportUiStatus.FAILED -> {
                        WText(state.exportError ?: "The export could not be completed.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                        PrimaryButton("Close", { onEvent(WorkbenchEvent.CloseExportProgress) }, Modifier.align(Alignment.End))
                    }
                }
            }
        }
    }
}

@Composable
private fun RunningExportsQuitDialog(onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.KeepExportsRunning) }) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 380.dp, max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                WText("Exports are running", style = MaterialTheme.typography.titleLarge, color = palette.text)
                WText("If you quit now, the active exports will be cancelled. Keep Shiori open to let them finish.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    SecondaryButton("Keep running", { onEvent(WorkbenchEvent.KeepExportsRunning) })
                    PrimaryButton("Cancel jobs and quit", { onEvent(WorkbenchEvent.CancelExportsAndQuit) })
                }
            }
        }
    }
}

@Composable
private fun SettingsDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.CloseSettings) }) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 420.dp, max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WText("Settings", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = palette.text)
                    SmallAction("Close", { onEvent(WorkbenchEvent.CloseSettings) })
                }
                WText("Appearance", style = MaterialTheme.typography.labelLarge, color = palette.text)
                val preferences = listOf(ThemePreference.SYSTEM, ThemePreference.LIGHT, ThemePreference.DARK)
                SegmentedTrack(
                    selectedIndex = preferences.indexOf(state.themePreference).coerceAtLeast(0),
                    optionCount = preferences.size,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    preferences.forEach { preference ->
                        SegmentedOption(
                            text = preference.name.lowercase().replaceFirstChar { it.uppercase() },
                            selected = state.themePreference == preference,
                            onClick = { onEvent(WorkbenchEvent.SetThemePreference(preference)) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                TextDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Checkbox) {
                        onEvent(WorkbenchEvent.SetCalibreAvailable(!state.calibreAvailable))
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CheckControl(state.calibreAvailable, { onEvent(WorkbenchEvent.SetCalibreAvailable(it)) })
                    Column {
                        WText("Calibre installed (demo)", style = MaterialTheme.typography.labelLarge, color = palette.text)
                        WText("Makes the USB export path available.", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    }
                }
                TextDivider()
                SecondaryButton("Manage repositories", { onEvent(WorkbenchEvent.OpenRepositoryManager) }, Modifier.fillMaxWidth())
                SecondaryButton("Preview loading and error states", { onEvent(WorkbenchEvent.OpenDemoStates) }, Modifier.fillMaxWidth())
                PrimaryButton("Reset fake demo", { onEvent(WorkbenchEvent.ResetDemo) }, Modifier.fillMaxWidth(), height = 46.dp)
            }
        }
    }
}

@Composable
private fun DemoStatesDialog(onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    Dialog(onDismissRequest = { onEvent(WorkbenchEvent.CloseDemoStates) }) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 380.dp, max = 460.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WText("Preview app states", style = MaterialTheme.typography.titleLarge, color = palette.text)
                WText("Choose an error state in the center pane. Retry returns to the current source.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                SecondaryButton("Show fetch failed", { onEvent(WorkbenchEvent.SimulateError(WorkbenchError.FETCH_FAILED)) }, Modifier.fillMaxWidth())
                SecondaryButton("Show rate limited", { onEvent(WorkbenchEvent.SimulateError(WorkbenchError.RATE_LIMITED)) }, Modifier.fillMaxWidth())
                SecondaryButton("Show extension failed to load", { onEvent(WorkbenchEvent.SimulateError(WorkbenchError.EXTENSION_FAILED)) }, Modifier.fillMaxWidth())
                SecondaryButton("Show loading state", { onEvent(WorkbenchEvent.Refresh) }, Modifier.fillMaxWidth())
                SecondaryButton("Back", { onEvent(WorkbenchEvent.CloseDemoStates) }, Modifier.align(Alignment.End))
            }
        }
    }
}

private fun statusLabel(status: ExtensionStatus): String = when (status) {
    ExtensionStatus.AVAILABLE -> "Available"
    ExtensionStatus.INSTALLED -> "Installed"
    ExtensionStatus.UPDATE_AVAILABLE -> "Update available"
}
