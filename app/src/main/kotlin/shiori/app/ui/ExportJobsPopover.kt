package shiori.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties

@Composable
internal fun ExportsControl(
    jobs: List<ExportJobUiState>,
    copyStates: Map<String, KindleCopyUiState>,
    expanded: Boolean,
    onEvent: (WorkbenchEvent) -> Unit,
) {
    val palette = LocalShioriPalette.current
    val observeSize = LocalPopoverSizeObserver.current
    val activeCount = jobs.count { it.status == ExportUiStatus.QUEUED || it.status == ExportUiStatus.RUNNING }
    val runningCount = jobs.count { it.status == ExportUiStatus.RUNNING }
    val shape = RoundedCornerShape(12.dp)
    BoxWithConstraints {
        Surface(
            modifier = Modifier
                .height(44.dp)
                .clip(shape)
                .clickable(role = Role.Button) { onEvent(WorkbenchEvent.ToggleExportsPopover) }
                .semantics { contentDescription = "Exports" },
            shape = shape,
            color = if (expanded) palette.raised else Color.Transparent,
            contentColor = palette.text2,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WText("Exports", style = MaterialTheme.typography.labelLarge, color = palette.text2)
                if (activeCount > 0) {
                    Box(
                        modifier = Modifier.size(18.dp).clip(CircleShape).background(palette.accent),
                        contentAlignment = Alignment.Center,
                    ) {
                        WText(activeCount.toString(), style = MaterialTheme.typography.labelSmall, color = palette.onAccent, maxLines = 1)
                    }
                }
                if (runningCount > 0) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = palette.accent,
                        trackColor = palette.divider,
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
        if (expanded) {
            val shadowColor = if (palette.isDark) Color.Black.copy(alpha = 0.45f) else palette.text.copy(alpha = 0.12f)
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(0, with(androidx.compose.ui.platform.LocalDensity.current) { 44.dp.roundToPx() - 1 }),
                onDismissRequest = { onEvent(WorkbenchEvent.ToggleExportsPopover) },
                properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true),
            ) {
                Surface(
                    modifier = Modifier
                        .width(360.dp)
                        .onSizeChanged { observeSize("exports", it) }
                        .shadow(if (palette.isDark) 28.dp else 24.dp, RoundedCornerShape(14.dp), ambientColor = shadowColor, spotColor = shadowColor)
                        .heightIn(max = 460.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    contentColor = palette.text,
                    border = androidx.compose.foundation.BorderStroke(1.dp, palette.controlBorder),
                ) {
                    val jobsScrollState = rememberScrollState()
                    Box(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().verticalScroll(jobsScrollState).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                WText("Exports", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = palette.text)
                                WText("${jobs.size} jobs", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                            }
                            if (jobs.isEmpty()) {
                                WText("No exports this session.", modifier = Modifier.padding(vertical = 14.dp), style = MaterialTheme.typography.bodyMedium, color = palette.textMuted)
                            } else {
                                jobs.forEach { job -> ExportJobRow(job, copyStates[job.id], onEvent) }
                            }
                        }
                        VerticalOverflowFades(jobsScrollState.canScrollBackward, jobsScrollState.canScrollForward, palette.surface, Modifier.matchParentSize(), fadeSize = 18.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportJobRow(job: ExportJobUiState, copyState: KindleCopyUiState?, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val active = job.status == ExportUiStatus.QUEUED || job.status == ExportUiStatus.RUNNING
    val progressTarget = if (job.totalPages <= 0) 0f else job.completedPages.toFloat() / job.totalPages
    val progress by animateFloatAsState(progressTarget.coerceIn(0f, 1f), animationSpec = tween(200), label = "queued-export-progress-${job.id}")
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.raised)
            .clickable(role = Role.Button) { onEvent(WorkbenchEvent.OpenExportJobDialog(job.id)) }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            WText(job.mangaTitle, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = palette.text, maxLines = 1)
            WText(statusLabel(job.status), style = MaterialTheme.typography.bodySmall, color = if (active) palette.accent else palette.textMuted)
        }
        when (job.status) {
            ExportUiStatus.QUEUED, ExportUiStatus.RUNNING -> {
                WText(
                    if (job.status == ExportUiStatus.QUEUED) "Queued · Part ${job.partIndex} of ${job.partCount}"
                    else "Part ${job.partIndex} of ${job.partCount} · ${job.completedPages} of ${job.totalPages} pages",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted,
                )
                Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(palette.sunken)) {
                    Box(Modifier.fillMaxWidth(progress).height(6.dp).clip(CircleShape).background(palette.accent))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WText(job.message ?: if (job.status == ExportUiStatus.QUEUED) "Waiting for an export slot" else "Working…", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1)
                    SmallAction("Cancel", { onEvent(WorkbenchEvent.CancelExportJob(job.id)) }, minWidth = 56.dp)
                }
            }
            ExportUiStatus.COMPLETE -> {
                val totalBytes = job.files.sumOf { it.sizeBytes }
                WText("${job.files.size} files · ${formatExportSize(totalBytes)}", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                    SmallAction("Show in folder", { onEvent(WorkbenchEvent.ShowExportJobInFolder(job.id)) }, minWidth = 112.dp)
                    SmallAction("Dismiss", { onEvent(WorkbenchEvent.DismissExportJob(job.id)) }, enabled = copyState?.status != KindleCopyStatus.COPYING, minWidth = 64.dp)
                }
                KindleCopyControls(
                    job = job,
                    copyState = copyState,
                    onCopy = { onEvent(WorkbenchEvent.CopyJobToKindle(job.id)) },
                    onCancel = { onEvent(WorkbenchEvent.CancelKindleCopy(job.id)) },
                )
            }
            ExportUiStatus.FAILED -> {
                WText(job.error ?: "Export failed.", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                SmallAction("Dismiss", { onEvent(WorkbenchEvent.DismissExportJob(job.id)) }, modifier = Modifier.align(Alignment.End), minWidth = 64.dp)
            }
            ExportUiStatus.CANCELLED -> {
                WText("Export cancelled.", style = MaterialTheme.typography.bodySmall, color = palette.textMuted)
                SmallAction("Dismiss", { onEvent(WorkbenchEvent.DismissExportJob(job.id)) }, modifier = Modifier.align(Alignment.End), minWidth = 64.dp)
            }
        }
    }
}

private fun statusLabel(status: ExportUiStatus): String = when (status) {
    ExportUiStatus.QUEUED -> "Queued"
    ExportUiStatus.RUNNING -> "Running"
    ExportUiStatus.COMPLETE -> "Complete"
    ExportUiStatus.CANCELLED -> "Cancelled"
    ExportUiStatus.FAILED -> "Failed"
}

private fun formatExportSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
