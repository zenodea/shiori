package shiori.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import shiori.app.device.KindleDeviceStatus

enum class KindleCopyStatus {
    COPYING,
    COMPLETE,
    CANCELLED,
    FAILED,
}

data class KindleCopyUiState(
    val status: KindleCopyStatus,
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val currentFileName: String? = null,
    val fileProgress: Double? = null,
    val error: String? = null,
)

@Composable
internal fun KindleConnectionStatusLine(status: KindleDeviceStatus) {
    val palette = LocalShioriPalette.current
    when (status) {
        KindleDeviceStatus.Disconnected -> Unit
        is KindleDeviceStatus.Connected -> Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            WText("●", style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = palette.accent)
            WText(
                "Kindle connected · ${status.device.name}",
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                color = palette.textMuted,
                maxLines = 1,
            )
        }
        is KindleDeviceStatus.Unavailable -> Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.pillStatus).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            WText("MTP transfer unavailable", style = androidx.compose.material3.MaterialTheme.typography.labelMedium, color = palette.pillStatusText)
            WText(status.helpText, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = palette.pillStatusText, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun KindleCopyControls(
    job: ExportJobUiState,
    copyState: KindleCopyUiState?,
    onCopy: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (job.files.none { it.name.endsWith(".azw3", ignoreCase = true) }) return

    val palette = LocalShioriPalette.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (copyState?.status) {
            KindleCopyStatus.COPYING -> {
                val total = copyState.totalFiles.coerceAtLeast(1)
                val currentProgress = copyState.fileProgress ?: 0.0
                val overallProgress = ((copyState.completedFiles + currentProgress) / total).toFloat().coerceIn(0f, 1f)
                WText(
                    if (copyState.currentFileName == null) "Checking Kindle connection"
                    else "Copying file ${(copyState.completedFiles + 1).coerceAtMost(total)} of $total",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = palette.textMuted,
                    maxLines = 1,
                )
                Box(
                    Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(palette.sunken)
                        .semantics {
                            progressBarRangeInfo = androidx.compose.ui.semantics.ProgressBarRangeInfo(overallProgress, 0f..1f)
                            contentDescription = "Copy to Kindle progress"
                        },
                ) {
                    Box(Modifier.fillMaxWidth(overallProgress).height(6.dp).clip(CircleShape).background(palette.accent))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WText(
                        copyState.currentFileName ?: "Checking the Kindle connection…",
                        modifier = Modifier.weight(1f),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                        color = palette.textMuted,
                        maxLines = 1,
                    )
                    SmallAction("Cancel copy", onCancel, minWidth = 92.dp)
                }
            }
            KindleCopyStatus.COMPLETE -> WText(
                "Copied to Kindle",
                style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                color = palette.accent,
            )
            KindleCopyStatus.FAILED -> {
                WText(
                    copyState.error ?: "Could not copy these files to Kindle. Retry.",
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(palette.pillStatus).padding(10.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = palette.pillStatusText,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                PrimaryButton("Retry copy", onCopy, Modifier.fillMaxWidth(), height = 44.dp)
            }
            KindleCopyStatus.CANCELLED -> {
                WText("Copy cancelled.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = palette.textMuted)
                PrimaryButton("Copy to Kindle", onCopy, Modifier.fillMaxWidth(), height = 44.dp)
            }
            null -> PrimaryButton("Copy to Kindle", onCopy, Modifier.fillMaxWidth(), height = 44.dp)
        }
    }
}

@Composable
internal fun PollKindleDeviceWhileFocused(onPoll: () -> Unit) {
    val windowInfo = LocalWindowInfo.current
    val latestOnPoll by rememberUpdatedState(onPoll)
    LaunchedEffect(windowInfo) {
        while (isActive) {
            if (windowInfo.isWindowFocused) latestOnPoll()
            delay(KINDLE_DEVICE_POLL_INTERVAL_MILLIS)
        }
    }
}

private const val KINDLE_DEVICE_POLL_INTERVAL_MILLIS = 3_000L
