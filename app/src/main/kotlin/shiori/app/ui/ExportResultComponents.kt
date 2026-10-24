package shiori.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import shiori.app.device.KindleDeviceStatus
import shiori.core.ExportRoute
import java.math.BigDecimal
import java.util.Locale

internal val ExportJobUiState.isUsb: Boolean get() = route == ExportRoute.USB || files.any { it.name.endsWith(".azw3", true) }
internal fun formatExportSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024))
    bytes >= 1024 -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
internal fun exportFileSummary(job: ExportJobUiState) = "${job.files.size} ${if (job.files.size == 1) "file" else "files"} · ${formatExportSize(job.files.sumOf { it.sizeBytes })}"
internal fun copyProgress(copy: KindleCopyUiState): Float =
    ((copy.completedFiles + (copy.fileProgress ?: 0.0)) / copy.totalFiles.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)

internal data class KindleStripPresentation(val text: String, val detail: String? = null, val action: String? = null)
internal fun kindleStripPresentation(job: ExportJobUiState, status: KindleDeviceStatus, copy: KindleCopyUiState?): KindleStripPresentation = when (copy?.status) {
    KindleCopyStatus.COPYING -> KindleStripPresentation("Copying ${(copy.completedFiles + 1).coerceAtMost(copy.totalFiles.coerceAtLeast(1))} of ${copy.totalFiles.coerceAtLeast(1)}…", action = "Cancel")
    KindleCopyStatus.COMPLETE -> KindleStripPresentation("✓ Copied to Kindle")
    KindleCopyStatus.FAILED -> KindleStripPresentation(copy.error ?: "Could not copy to Kindle", action = "Retry")
    KindleCopyStatus.CANCELLED -> KindleStripPresentation("Copy cancelled", action = "Retry")
    null -> when (status) {
        KindleDeviceStatus.Disconnected -> KindleStripPresentation("No Kindle connected", "Plug it in over USB to copy these files.", "Check again")
        is KindleDeviceStatus.Unavailable -> KindleStripPresentation(kindleUnavailableHeadline(status.helpText), kindleUnavailableDetail(status.helpText), "Check again")
        is KindleDeviceStatus.Connected -> {
            val count = job.files.count { it.name.endsWith(".azw3", true) }
            KindleStripPresentation("${status.device.name} connected", action = "Copy $count ${if (count == 1) "file" else "files"}")
        }
    }
}

@Composable
internal fun ExportCover(job: ExportJobUiState, images: Map<String, ImageBitmap>, onEvent: (WorkbenchEvent) -> Unit, width: Dp, height: Dp, radius: Dp) {
    val palette = LocalShioriPalette.current
    val url = job.coverUrl?.takeIf(String::isNotBlank)
    val density = LocalDensity.current
    DisposableEffect(url, width, height, density) {
        if (url != null) onEvent(WorkbenchEvent.LoadRemoteImage(url, with(density) { width.roundToPx() * 2 }, with(density) { height.roundToPx() * 2 }))
        onDispose { if (url != null) onEvent(WorkbenchEvent.ReleaseRemoteImage(url)) }
    }
    Box(Modifier.size(width, height).clip(RoundedCornerShape(radius)).background(palette.avatarTiles[job.mangaId.hashCode().ushr(1) % palette.avatarTiles.size]), contentAlignment = Alignment.Center) {
        val image = images[url]
        if (image != null) Image(image, "Cover for ${job.mangaTitle}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else WText(job.mangaTitle.firstOrNull()?.uppercase() ?: "M", style = MaterialTheme.typography.titleMedium, color = palette.text)
    }
}

/** Compact visual inside a 44px pointer target; never a full-width retry/error control. */
@Composable
internal fun ExportAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, filled: Boolean = false, height: Dp = 32.dp, enabled: Boolean = true, description: String = text) {
    val palette = LocalShioriPalette.current
    Box(modifier.height(44.dp).widthIn(min = 44.dp).clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Box(Modifier.height(height).clip(RoundedCornerShape(8.dp)).background(if (filled) palette.accent else androidx.compose.ui.graphics.Color.Transparent).padding(horizontal = if (text == "×" || text == "⋯") 8.dp else 10.dp), contentAlignment = Alignment.Center) {
            WText(text, style = MaterialTheme.typography.labelMedium, color = if (!enabled) palette.textFaint else if (filled) palette.onAccent else if (palette.isDark) palette.pillTintText else palette.accent, maxLines = 1)
        }
    }
}

@Composable
internal fun ExportProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val palette = LocalShioriPalette.current
    Box(modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(palette.divider).semantics { progressBarRangeInfo = ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f) }) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(palette.accent))
    }
}

@Composable
internal fun KindleResultStrip(job: ExportJobUiState, status: KindleDeviceStatus, copy: KindleCopyUiState?, onEvent: (WorkbenchEvent) -> Unit) {
    if (!job.isUsb) return
    val palette = LocalShioriPalette.current
    val presentation = kindleStripPresentation(job, status, copy)
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(palette.sunken).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // A simple device outline, independent of platform emoji/font availability.
        Box(Modifier.size(18.dp, 24.dp).clip(RoundedCornerShape(3.dp)).background(palette.textMuted).padding(2.dp)) {
            Box(Modifier.fillMaxSize().background(palette.sunken))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            WText(presentation.text, style = MaterialTheme.typography.bodySmall, color = if (copy?.status == KindleCopyStatus.COMPLETE) if (palette.isDark) palette.pillTintText else palette.accent else palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { contentDescription = presentation.text })
            presentation.detail?.let { WText(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp), color = palette.textFaint, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            if (copy?.status == KindleCopyStatus.COPYING) ExportProgressBar(copyProgress(copy))
        }
        presentation.action?.let { action ->
            ExportAction(action, {
                onEvent(when (action) {
                    "Check again" -> WorkbenchEvent.RetryKindleConnection
                    "Cancel" -> WorkbenchEvent.CancelKindleCopy(job.id)
                    else -> WorkbenchEvent.CopyJobToKindle(job.id)
                })
            }, filled = action.startsWith("Copy "), height = 36.dp)
        }
    }
}

private fun chapterLabel(number: Double): String = if (number.isFinite()) BigDecimal.valueOf(number).stripTrailingZeros().toPlainString() else "?"
internal fun exportChapterSummary(job: ExportJobUiState): String {
    val chapters = job.parts.flatMap { it.chapters }
    if (chapters.isEmpty()) return "Chapters exported"
    val first = chapterLabel(chapters.first().number)
    val last = chapterLabel(chapters.last().number)
    return "Chapters " + if (first == last) first else "$first–$last"
}
internal fun exportFileLabels(job: ExportJobUiState, index: Int): Pair<String, String> {
    // File names reflect final automatic size-cap re-splitting, unlike the initial plan.
    val match = Regex(" — Part (\\d+) — Chapters (.+)\\.(?:epub|azw3)$", RegexOption.IGNORE_CASE).find(job.files[index].name)
    if (match != null) {
        val numbers = match.groupValues[2].split('–').map { it.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: it }
        val range = if (numbers.distinct().size == 1) numbers.first() else numbers.joinToString("–")
        return "Part ${match.groupValues[1].padStart(2, '0')}" to "Ch $range"
    }
    return "Part ${(index + 1).toString().padStart(2, '0')}" to (job.parts.getOrNull(index)?.label?.substringAfter(" · ") ?: job.files[index].name)
}

@Composable
internal fun ExportCompleteDialog(state: WorkbenchUiState, onEvent: (WorkbenchEvent) -> Unit) {
    val palette = LocalShioriPalette.current
    val job = state.exportJobs.firstOrNull { it.id == state.activeExportJobId } ?: ExportJobUiState(
        "legacy", state.selectedManga?.id.orEmpty(), state.exportTitle ?: state.selectedManga?.title ?: "Manga", ExportUiStatus.COMPLETE,
        state.exportOutputDirectory.ifBlank { state.outputDirectory }, parts = state.exportParts,
        files = state.filesWritten.map { ExportJobFile(it.substringBefore(" · "), 0) }, coverUrl = state.selectedManga?.coverUrl, route = state.route,
    )
    val copy = state.kindleCopyStates[job.id]
    WorkbenchDialog({ onEvent(WorkbenchEvent.CloseExportProgress) }, 560.dp) {
        Surface(shape = RoundedCornerShape(20.dp), color = palette.surface, contentColor = palette.text, shadowElevation = 12.dp) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    ExportCover(job, state.remoteImages, onEvent, 72.dp, 104.dp, 10.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        WText("✓ Export complete", style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold), color = if (palette.isDark) palette.pillTintText else palette.accent)
                        WText(job.mangaTitle, style = MaterialTheme.typography.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold), color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        WText("${exportChapterSummary(job)} · ${exportFileSummary(job)} · ${if (job.isUsb) "AZW3" else "EPUB"}", style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"), color = palette.textMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    ExportAction("×", { onEvent(WorkbenchEvent.CloseExportProgress) }, description = "Close export complete")
                }
                val scroll = rememberLazyListState()
                Box(Modifier.weight(1f, fill = false).heightIn(max = 208.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(palette.sunken).padding(4.dp).clip(RoundedCornerShape(12.dp))) {
                    LazyColumn(Modifier.fillMaxWidth().height((job.files.size.coerceIn(1, 5) * 40).dp), state = scroll) {
                        itemsIndexed(job.files) { index, file ->
                            val labels = exportFileLabels(job, index)
                            val copyIndex = job.files.take(index).count { it.name.endsWith(".azw3", true) }
                            val eligible = file.name.endsWith(".azw3", true)
                            val copied = eligible && copy != null && (copy.status == KindleCopyStatus.COMPLETE || copyIndex < copy.completedFiles)
                            val copying = eligible && copy?.status == KindleCopyStatus.COPYING && file.name == copy.currentFileName
                            Column(Modifier.fillMaxWidth().height(40.dp).background(palette.raised).padding(horizontal = 10.dp), verticalArrangement = Arrangement.Center) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    WText(labels.first, Modifier.width(58.dp), style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp), color = palette.text, maxLines = 1)
                                    WText(labels.second, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    WText(formatExportSize(file.sizeBytes), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = palette.textMuted, maxLines = 1)
                                    if (copied) WText("✓", color = if (palette.isDark) palette.pillTintText else palette.accent, modifier = Modifier.semantics { contentDescription = "${file.name} copied" })
                                }
                                if (copying) ExportProgressBar(copy.fileProgress?.toFloat() ?: 0f, Modifier.padding(top = 3.dp))
                            }
                        }
                    }
                    VerticalOverflowFades(scroll.canScrollBackward, scroll.canScrollForward, palette.sunken, Modifier.matchParentSize(), fadeSize = 18.dp)
                }
                KindleResultStrip(job, state.kindleDeviceStatus, copy, onEvent)
                Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)).background(palette.sunken).clickable(role = Role.Button) { onEvent(WorkbenchEvent.ShowInFolder) }.padding(horizontal = 12.dp).semantics { contentDescription = "Show export folder ${job.outputDirectory}" }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FolderIcon()
                    WText(job.outputDirectory, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                    WText("Show", style = MaterialTheme.typography.labelLarge, color = if (palette.isDark) palette.pillTintText else palette.accent)
                }
                PrimaryButton("Done", { onEvent(WorkbenchEvent.CloseExportProgress) }, Modifier.align(Alignment.End))
            }
        }
    }
}
