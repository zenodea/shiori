@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package shiori.app.ui

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.Dp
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
    if (state.showExportAppearance) ExportAppearanceDialog(state, onEvent)
    if (state.showPreview) PreviewDialog(state, onEvent)
    if (state.showExportProgress) ExportProgressDialog(state, onEvent)
    if (state.showCloseWithExportsWarning) RunningExportsQuitDialog(state, onEvent)
    if (state.showSettings) SettingsDialog(state, onEvent)
}

// Constrain before filling: fillMaxWidth before widthIn otherwise forces window-wide dialogs.
@Composable
internal fun WorkbenchDialog(
    onDismissRequest: () -> Unit,
    maxWidth: Dp,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.padding(24.dp).widthIn(max = maxWidth).fillMaxWidth()) { content() }
    }
}

@Composable
private fun RepositoryManagerDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    WorkbenchDialog(onDismissRequest = { onEvent(WorkbenchEvent.CloseRepositoryManager) }, maxWidth = 680.dp) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(600.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.surface,
            contentColor = palette.text,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        WText("Repositories and extensions", style = MaterialTheme.typography.titleLarge, color = palette.text)
                        WText("Manage repositories and their source extensions.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                    }
                    SmallAction("Close", { onEvent(WorkbenchEvent.CloseRepositoryManager) })
                }
                TextDivider()
                WText("Repositories", style = MaterialTheme.typography.titleSmall, color = palette.text)
                val repositoryScrollState = rememberLazyListState()
                Box(Modifier.fillMaxWidth().heightIn(max = 104.dp)) {
                    LazyColumn(state = repositoryScrollState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.repositories.isEmpty()) {
                        item { WText("No repositories yet. Add a URL below.", color = palette.textMuted) }
                    }
                    items(state.repositories, key = { it.id }) { repo ->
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
                    }
                    VerticalOverflowFades(repositoryScrollState.canScrollBackward, repositoryScrollState.canScrollForward, palette.surface, Modifier.matchParentSize())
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
                        isSearch = true,
                    )
                    state.repositoryOperationError?.let { message ->
                        WText(message, style = MaterialTheme.typography.bodySmall, color = palette.pillStatusText)
                    }
                    val query = state.extensionSearchQuery.trim()
                    val extensions = state.extensions.filter { extension ->
                        (state.languageFilter == "All" || extension.language.equals(state.languageFilter, true) || extension.language.equals("all", true)) &&
                            (query.isBlank() || extension.name.contains(query, true) || extension.id.contains(query, true))
                    }
                    val extensionScrollState = rememberLazyListState()
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        LazyColumn(
                            state = extensionScrollState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 4.dp),
                        ) {
                    if (extensions.isEmpty() && !state.repositoriesLoading) {
                        item { EmptyHint("No extensions found", "Choose another language or search term, or add a repository.") }
                    }
                    if (state.repositoriesLoading) {
                        items(5) {
                            Row(Modifier.fillMaxWidth().height(60.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                SkeletonLine(Modifier.size(32.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SkeletonLine(Modifier.fillMaxWidth(0.6f).height(12.dp))
                                    SkeletonLine(Modifier.width(84.dp).height(10.dp))
                                }
                                SkeletonLine(Modifier.width(64.dp).height(28.dp))
                            }
                        }
                    }
                    items(if (state.repositoriesLoading) emptyList() else extensions, key = { it.id }) { extension ->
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
                    }
                    VerticalOverflowFades(extensionScrollState.canScrollBackward, extensionScrollState.canScrollForward, palette.surface, Modifier.matchParentSize())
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
    WorkbenchDialog(onDismissRequest = { onEvent(WorkbenchEvent.CancelAddRepository) }, maxWidth = 460.dp) {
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
private fun InputBox(value: String, onValueChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier, isSearch: Boolean = false) {
    val palette = LocalShioriPalette.current
    var focused by remember { mutableStateOf(false) }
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
            modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused }.onKeyEvent {
                if (isSearch && it.key == Key.Escape && it.type == KeyEventType.KeyDown) { onValueChange(""); true } else false
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.text),
            cursorBrush = SolidColor(palette.accent),
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty() && !focused) WText(placeholder, style = MaterialTheme.typography.bodyMedium, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (isSearch && value.isNotEmpty()) {
            SmallAction("×", { onValueChange("") }, modifier = Modifier.semantics { contentDescription = "Clear extension search" })
        }
    }
}

@Composable
private fun RangeSelectionDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    WorkbenchDialog(onDismissRequest = { onEvent(WorkbenchEvent.CloseRangeDialog) }, maxWidth = 460.dp) {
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
    WorkbenchDialog(onDismissRequest = { onEvent(WorkbenchEvent.ClosePreview) }, maxWidth = 880.dp) {
        Surface(
            modifier = Modifier.widthIn(max = 880.dp).fillMaxWidth().heightIn(max = 760.dp),
            shape = RoundedCornerShape(20.dp),
            color = palette.surface,
            contentColor = palette.text,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        WText("Preview pages", style = MaterialTheme.typography.titleLarge, color = palette.text)
                        WText("Processed page preview · ${state.kindleModel.displayName}", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                    }
                    SmallAction("Close", { onEvent(WorkbenchEvent.ClosePreview) })
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    val maxPageHeight = (maxHeight - 12.dp).coerceAtLeast(1.dp)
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
                val previewListState = rememberLazyListState()
                Box(Modifier.fillMaxWidth().height(80.dp)) {
                    LazyRow(
                        state = previewListState,
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 2.dp),
                    ) {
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
                    HorizontalOverflowFades(previewListState.canScrollBackward, previewListState.canScrollForward, palette.surface, Modifier.fillMaxSize(), fadeSize = 18.dp)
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
    if (state.exportStatus == ExportUiStatus.COMPLETE) {
        ExportCompleteDialog(state, onEvent)
        return
    }
    val palette = LocalShioriPalette.current
    val status = state.exportStatus ?: ExportUiStatus.RUNNING
    val targetProgress = if (state.exportTotalPages <= 0) 0f else state.exportCurrentPage.toFloat() / state.exportTotalPages
    val progress by animateFloatAsState(targetProgress.coerceIn(0f, 1f), animationSpec = tween(200), label = "export-progress")
    WorkbenchDialog(onDismissRequest = { onEvent(WorkbenchEvent.RunExportInBackground) }, maxWidth = 560.dp) {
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
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            WText(
                                if (state.exportPageTotal > 0) "Part ${state.exportPartIndex + 1} of ${state.exportParts.size} · page ${state.exportPageIndex} of ${state.exportPageTotal}"
                                else "Part ${state.exportPartIndex + 1} of ${state.exportParts.size} · preparing pages…",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = palette.textMuted,
                            )
                            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(palette.sunken)) {
                                Box(Modifier.fillMaxWidth(progress).height(8.dp).clip(CircleShape).background(palette.accent))
                            }
                            WText(state.exportMessage.orEmpty(), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        LazyColumn(
                            Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(14.dp)).background(palette.sunken),
                            contentPadding = PaddingValues(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            items(state.exportParts.size) { index ->
                                val part = state.exportParts[index]
                                val working = index == state.exportPartIndex
                                val partStatus = when {
                                    index < state.exportPartIndex -> "Ready"
                                    working -> "Working…"
                                    else -> "Waiting"
                                }
                                Row(
                                    Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp)).background(palette.raised).padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    WText(part.label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    WText(partStatus, style = MaterialTheme.typography.bodySmall, color = if (working) (if (palette.isDark) palette.pillTintText else palette.accent) else palette.textMuted)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SecondaryButton("Run in background", { onEvent(WorkbenchEvent.RunExportInBackground) }, Modifier.weight(1f))
                            SecondaryButton("Cancel export", { onEvent(WorkbenchEvent.CancelExport) }, Modifier.weight(1f))
                        }
                    }
                    ExportUiStatus.COMPLETE -> Unit // Dedicated cover-header result dialog above.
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
private fun RunningExportsQuitDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val exports = state.exportJobs.any { it.status == ExportUiStatus.QUEUED || it.status == ExportUiStatus.RUNNING }
    val downloads = state.downloadJobs.any { it.isActive }
    // "exports" also covers the moment after the last job finished while the dialog is still open.
    val running = when {
        exports && downloads -> "exports and downloads"
        downloads -> "downloads"
        else -> "exports"
    }
    WorkbenchDialog(onDismissRequest = { onEvent(WorkbenchEvent.KeepExportsRunning) }, maxWidth = 520.dp) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.widthIn(min = 380.dp, max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                WText("${running.replaceFirstChar { it.uppercaseChar() }} are still running", style = MaterialTheme.typography.titleLarge, color = palette.text)
                WText("If you quit now, the active $running will be cancelled. Keep Shiori open to let them finish.", style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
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
    val cardShape = RoundedCornerShape(12.dp)
    WorkbenchDialog(onDismissRequest = { onEvent(WorkbenchEvent.CloseSettings) }, maxWidth = 520.dp) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = palette.surface,
            contentColor = palette.text,
            border = androidx.compose.foundation.BorderStroke(1.dp, palette.surfaceBorder),
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.widthIn(min = 420.dp, max = 520.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WText("Settings", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp), color = palette.text)
                    Box(
                        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(palette.sunken)
                            .clickable(role = Role.Button) { onEvent(WorkbenchEvent.CloseSettings) }
                            .semantics { contentDescription = "Close" },
                        contentAlignment = Alignment.Center,
                    ) {
                        ShioriIcon(ShioriIcons.Close, size = 16.dp, tint = palette.text2)
                    }
                }

                SettingsGroup("Appearance") {
                    val preferences = listOf(
                        Triple(ThemePreference.SYSTEM, "System", ShioriIcons.Monitor),
                        Triple(ThemePreference.LIGHT, "Light", ShioriIcons.Sun),
                        Triple(ThemePreference.DARK, "Dark", ShioriIcons.Moon),
                    )
                    SegmentedTrack(
                        selectedIndex = preferences.indexOfFirst { it.first == state.themePreference }.coerceAtLeast(0),
                        optionCount = preferences.size,
                        modifier = Modifier.fillMaxWidth(),
                        height = 44.dp,
                    ) {
                        preferences.forEach { (preference, label, icon) ->
                            val selected = state.themePreference == preference
                            val contentColor by animateColorAsState(
                                if (selected) palette.onAccent else palette.textMuted,
                                tween(durationMillis = 200),
                                label = "appearance-option-color",
                            )
                            Row(
                                modifier = Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(9.dp))
                                    .clickable(role = Role.RadioButton) { onEvent(WorkbenchEvent.SetThemePreference(preference)) }
                                    .semantics { this.selected = selected },
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ShioriIcon(icon, size = 15.dp, tint = contentColor)
                                WText(label, style = MaterialTheme.typography.titleSmall, color = contentColor, maxLines = 1)
                            }
                        }
                    }
                }

                SettingsGroup("Reading") {
                    Column(Modifier.fillMaxWidth().clip(cardShape).background(palette.raised).border(1.dp, palette.surfaceBorder, cardShape)) {
                        SettingsChoiceRow(
                            label = "Pages shown",
                            options = listOf("One page", "Two pages"),
                            selectedIndex = if (state.readerTwoPages) 1 else 0,
                            onSelect = { onEvent(WorkbenchEvent.SetReaderTwoPages(it == 1)) },
                        )
                        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.surfaceBorder))
                        SettingsChoiceRow(
                            label = "Page order",
                            options = listOf("Right to left", "Left to right"),
                            selectedIndex = if (state.readerRightToLeft) 0 else 1,
                            onSelect = { onEvent(WorkbenchEvent.SetReaderRightToLeft(it == 0)) },
                        )
                        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.surfaceBorder))
                        Row(
                            Modifier.fillMaxWidth().height(52.dp).padding(start = 14.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            WText("Open in its own window", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = palette.text, maxLines = 1)
                            ToggleSwitch(state.readerOwnWindow, "Open the reader in its own window") { onEvent(WorkbenchEvent.SetReaderOwnWindow(it)) }
                        }
                    }
                }

                SettingsGroup("Downloaded") {
                    val savedManga = state.library.manga
                    val savedChapters = savedManga.sumOf { it.chapters.size }
                    val savedSummary = if (savedManga.isEmpty()) {
                        "Nothing saved yet"
                    } else {
                        "${savedManga.size} manga · $savedChapters ${if (savedChapters == 1) "chapter" else "chapters"} · ${formatExportSize(savedManga.sumOf { it.sizeBytes })}"
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(cardShape).background(palette.raised).border(1.dp, palette.surfaceBorder, cardShape)
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ShioriIcon(ShioriIcons.Folder, size = 16.dp, tint = palette.textMuted)
                        Column(Modifier.weight(1f).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            WText(state.downloadsDirectory, style = MaterialTheme.typography.bodyLarge, color = palette.text)
                            WText(
                                savedSummary,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, fontFeatureSettings = "tnum"),
                                color = palette.textFaint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Box(
                            Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Button) { onEvent(WorkbenchEvent.ShowDownloadsFolder) }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WText("Show", style = MaterialTheme.typography.labelLarge, color = if (palette.isDark) Color(0xFFFFCAD4) else palette.accent)
                        }
                    }
                }

                SettingsGroup("Sources") {
                    val repositoryCount = state.repositories.size
                    val sourceCount = state.extensions.count { it.status != ExtensionStatus.AVAILABLE }
                    Row(
                        Modifier.fillMaxWidth().height(56.dp).clip(cardShape).background(palette.raised).border(1.dp, palette.surfaceBorder, cardShape)
                            .clickable(role = Role.Button) { onEvent(WorkbenchEvent.OpenRepositoryManager) }
                            .padding(start = 14.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            WText("Repositories and extensions", style = MaterialTheme.typography.titleSmall, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            WText(
                                "$repositoryCount ${if (repositoryCount == 1) "repository" else "repositories"} · $sourceCount ${if (sourceCount == 1) "source" else "sources"} installed",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = palette.textFaint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        ShioriIcon(ShioriIcons.ChevronRight, size = 16.dp, tint = palette.textMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WText(title, style = MaterialTheme.typography.labelLarge, color = LocalShioriPalette.current.textMuted)
        content()
    }
}

/** A 52px settings row: label at the left, a two-option segmented switch with a sliding rose thumb at the right. */
@Composable
private fun SettingsChoiceRow(label: String, options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
    val palette = LocalShioriPalette.current
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(start = 14.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WText(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = palette.text, maxLines = 1)
        SegmentedTrack(
            selectedIndex = selectedIndex,
            optionCount = options.size,
            modifier = Modifier.width((options.size * 104 + 10).dp),
            height = 38.dp,
        ) {
            options.forEachIndexed { index, option ->
                val selected = index == selectedIndex
                val labelColor by animateColorAsState(
                    if (selected) palette.onAccent else palette.textMuted,
                    tween(durationMillis = 200),
                    label = "settings-option-color",
                )
                Box(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.RadioButton) { onSelect(index) }
                        .semantics { this.selected = selected },
                    contentAlignment = Alignment.Center,
                ) {
                    WText(option, style = MaterialTheme.typography.labelLarge, color = labelColor, maxLines = 1)
                }
            }
        }
    }
}

private fun statusLabel(status: ExtensionStatus): String = when (status) {
    ExtensionStatus.AVAILABLE -> "Available"
    ExtensionStatus.INSTALLED -> "Installed"
    ExtensionStatus.UPDATE_AVAILABLE -> "Update available"
}
