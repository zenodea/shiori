package shiori.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import shiori.app.device.KindleDeviceStatus
import shiori.app.library.DownloadJob
import shiori.app.library.DownloadStatus

@Composable
internal fun ExportsControl(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val activeCount = state.exportJobs.count { it.status == ExportUiStatus.QUEUED || it.status == ExportUiStatus.RUNNING } +
        state.downloadJobs.count { it.isActive }
    Box {
        Surface(Modifier.height(36.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onEvent(WorkbenchEvent.ToggleExportsPopover) }.semantics { contentDescription = if (activeCount > 0) "Activity, $activeCount running" else "Activity" }, color = if (state.showExportsPopover) palette.raised else Color.Transparent) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ShioriIcon(ShioriIcons.Activity, size = 18.dp, tint = palette.text2)
                WText("Activity", style = MaterialTheme.typography.labelLarge, color = palette.text2)
                if (activeCount > 0) Box(Modifier.defaultMinSize(minWidth = 18.dp).height(18.dp).clip(CircleShape).background(palette.accent).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                    WText(activeCount.toString(), style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = palette.onAccent)
                }
            }
        }
        if (state.showExportsPopover) {
            Popup(alignment = Alignment.TopEnd, offset = IntOffset(0, with(LocalDensity.current) { 40.dp.roundToPx() }), onDismissRequest = { onEvent(WorkbenchEvent.ToggleExportsPopover) }, properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)) {
                ExportJobsPanel(state, onEvent)
            }
        }
    }
}

@Composable
internal fun ExportJobsPanel(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val observeSize = LocalPopoverSizeObserver.current
    val jobs = state.exportJobs
    val downloads = state.downloadJobs
    val rowCount = jobs.size + downloads.size
    val scroll = rememberLazyListState()
    // Fixed row/footer geometry avoids any first-frame flash from font metrics or scroll measurement.
    Surface(Modifier.width(348.dp).height((rowCount.coerceAtLeast(1) * 65 + 60).coerceAtMost(420).dp).onSizeChanged { observeSize("exports", it) }.shadow(24.dp, RoundedCornerShape(16.dp)), shape = RoundedCornerShape(16.dp), color = palette.surface, border = BorderStroke(1.dp, palette.controlBorder)) {
        Column(Modifier.padding(8.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (rowCount == 0) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    WText("No exports yet", Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                } else LazyColumn(state = scroll, modifier = Modifier.fillMaxSize()) {
                    items(downloads, key = { "download-${it.id}" }) { job ->
                        DownloadJobRow(job, state, onEvent)
                        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.divider))
                    }
                    items(jobs, key = { it.id }) { job ->
                        ExportJobRow(job, state, onEvent)
                        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.divider))
                    }
                }
                VerticalOverflowFades(scroll.canScrollBackward, scroll.canScrollForward, palette.surface, Modifier.matchParentSize(), fadeSize = 18.dp)
            }
            Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(palette.sunken).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val connected = state.kindleDeviceStatus as? KindleDeviceStatus.Connected
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (connected != null) palette.accent else palette.textFaint))
                WText(connected?.let { "${it.device.name} connected" } ?: "No Kindle connected", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val finished = jobs.filter { it.status !in listOf(ExportUiStatus.RUNNING, ExportUiStatus.QUEUED) && state.kindleCopyStates[it.id]?.status != KindleCopyStatus.COPYING }
                val finishedDownloads = downloads.filterNot { it.isActive }
                ExportAction("Clear finished", {
                    finished.forEach { onEvent(WorkbenchEvent.DismissExportJob(it.id)) }
                    finishedDownloads.forEach { onEvent(WorkbenchEvent.DismissDownload(it.id)) }
                }, enabled = finished.isNotEmpty() || finishedDownloads.isNotEmpty())
            }
        }
    }
}

internal fun downloadRowStatus(job: DownloadJob): String = when (job.status) {
    DownloadStatus.QUEUED -> "Queued"
    DownloadStatus.RUNNING -> "Downloading ${(job.chaptersDone + 1).coerceAtMost(job.chapterTotal)} of ${job.chapterTotal}"
    DownloadStatus.COMPLETE -> "${job.chapterTotal} ${if (job.chapterTotal == 1) "chapter" else "chapters"} saved"
    DownloadStatus.CANCELLED -> "Download cancelled"
    DownloadStatus.FAILED -> job.error ?: "Download failed"
}

/** Share of the job that is on disk, counting the pages of the chapter in progress. */
internal fun downloadProgress(job: DownloadJob): Float {
    val currentChapter = if (job.currentPageCount > 0) job.currentPage.toFloat() / job.currentPageCount else 0f
    return ((job.chaptersDone + currentChapter.coerceIn(0f, 1f)) / job.chapterTotal.coerceAtLeast(1)).coerceIn(0f, 1f)
}

@Composable
private fun DownloadJobRow(job: DownloadJob, state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val running = job.status == DownloadStatus.RUNNING
    val progress = downloadProgress(job)
    // The cover tile only needs the manga's id, title and cover.
    val cover = remember(job.manga) { ExportJobUiState(job.id, job.manga.id, job.manga.title, ExportUiStatus.QUEUED, "", coverUrl = job.manga.coverUrl) }
    Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExportCover(cover, state.remoteImages, onEvent, 34.dp, 48.dp, 6.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            WText(job.manga.title, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val status = downloadRowStatus(job)
                WText(status, Modifier.weight(1f).semantics { contentDescription = status }, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (running) WText("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted)
            }
            if (running) ExportProgressBar(progress)
        }
        if (job.isActive) ExportAction("×", { onEvent(WorkbenchEvent.CancelDownload(job.id)) }, description = "Cancel download ${job.manga.title}")
        else ExportAction("×", { onEvent(WorkbenchEvent.DismissDownload(job.id)) }, description = "Dismiss download ${job.manga.title}")
    }
}

internal fun exportRowStatus(job: ExportJobUiState, copy: KindleCopyUiState?): String = when {
    job.status == ExportUiStatus.FAILED -> job.error ?: "Export failed"
    job.status == ExportUiStatus.CANCELLED -> "Export cancelled"
    job.status == ExportUiStatus.QUEUED -> "Queued"
    job.status == ExportUiStatus.RUNNING -> "Exporting"
    copy?.status == KindleCopyStatus.COPYING -> "Copying to Kindle"
    copy?.status == KindleCopyStatus.COMPLETE -> "On Kindle · ${job.files.size} ${if (job.files.size == 1) "file" else "files"}"
    copy?.status == KindleCopyStatus.FAILED -> copy.error ?: "Copy failed"
    copy?.status == KindleCopyStatus.CANCELLED -> "Copy cancelled"
    else -> exportFileSummary(job)
}

@Composable
private fun ExportJobRow(job: ExportJobUiState, state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val copy = state.kindleCopyStates[job.id]
    val exporting = job.status == ExportUiStatus.RUNNING
    val queued = job.status == ExportUiStatus.QUEUED
    val copying = job.status == ExportUiStatus.COMPLETE && copy?.status == KindleCopyStatus.COPYING
    val copied = job.status == ExportUiStatus.COMPLETE && copy?.status == KindleCopyStatus.COMPLETE
    val progress = if (copying) copyProgress(copy) else (job.completedPages.toFloat() / job.totalPages.coerceAtLeast(1)).coerceIn(0f, 1f)
    val inlineCopy = job.status == ExportUiStatus.COMPLETE && job.isUsb && state.kindleDeviceStatus is KindleDeviceStatus.Connected && copy?.status !in listOf(KindleCopyStatus.COPYING, KindleCopyStatus.COMPLETE, KindleCopyStatus.FAILED)
    var menu by remember(job.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button) { onEvent(WorkbenchEvent.OpenExportJobDialog(job.id)) }.padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ExportCover(job, state.remoteImages, onEvent, 34.dp, 48.dp, 6.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            WText(job.mangaTitle, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val status = exportRowStatus(job, copy)
                WText(status, Modifier.weight(1f).semantics { contentDescription = status }, style = MaterialTheme.typography.bodySmall, color = if (copied) if (palette.isDark) palette.pillTintText else palette.accent else palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (exporting || copying) WText("${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted)
            }
            if (exporting || copying) ExportProgressBar(progress)
        }
        if (exporting || queued || copying) {
            ExportAction("×", { onEvent(if (copying) WorkbenchEvent.CancelKindleCopy(job.id) else WorkbenchEvent.CancelExportJob(job.id)) }, description = if (copying) "Cancel Kindle copy" else "Cancel export ${job.mangaTitle}")
        } else {
            if (inlineCopy) ExportAction("Copy to Kindle", { onEvent(WorkbenchEvent.CopyJobToKindle(job.id)) }, filled = true)
            Box {
                ExportAction("⋯", { menu = true }, description = "Actions for ${job.mangaTitle}")
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = palette.surface, shape = RoundedCornerShape(12.dp)) {
                    fun dispatch(event: WorkbenchEvent) { menu = false; onEvent(event) }
                    if (job.status == ExportUiStatus.FAILED) DropdownMenuItem(text = { WText("Retry", color = palette.text) }, onClick = { dispatch(WorkbenchEvent.RetryExportJob(job.id)) })
                    if (job.status == ExportUiStatus.COMPLETE && job.isUsb && !inlineCopy && !copied) DropdownMenuItem(text = { WText(if (copy?.status == KindleCopyStatus.FAILED || copy?.status == KindleCopyStatus.CANCELLED) "Retry" else "Copy to Kindle", color = palette.text) }, onClick = { dispatch(WorkbenchEvent.CopyJobToKindle(job.id)) })
                    DropdownMenuItem(text = { WText("Show in folder", color = palette.text) }, onClick = { dispatch(WorkbenchEvent.ShowExportJobInFolder(job.id)) })
                    DropdownMenuItem(text = { WText("Dismiss", color = palette.text) }, onClick = { dispatch(WorkbenchEvent.DismissExportJob(job.id)) })
                }
            }
        }
    }
}
