package shiori.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import shiori.app.device.KindleDevice
import shiori.app.device.KindleDeviceStatus

enum class KindleCopyStatus { COPYING, COMPLETE, CANCELLED, FAILED }

data class KindleCopyUiState(
    val status: KindleCopyStatus,
    val completedFiles: Int = 0,
    val totalFiles: Int = 0,
    val currentFileName: String? = null,
    val fileProgress: Double? = null,
    val error: String? = null,
)

/** True when the Kindle cannot be reached because libmtp's command-line tools are not installed. */
internal fun isMtpToolsMissing(help: String): Boolean = help.contains("install libmtp", ignoreCase = true)

internal fun kindleUnavailableHeadline(help: String): String = when {
    help.contains("ejected", ignoreCase = true) -> "Kindle ejected"
    isMtpToolsMissing(help) -> "MTP tools missing"
    help.contains("busy", ignoreCase = true) || help.contains("exclusive", ignoreCase = true) -> "Kindle busy"
    else -> "Kindle unavailable"
}

internal fun kindleUnavailableDetail(help: String): String =
    if (help.contains("brew install libmtp")) help.substringAfter(". ", help) else help

@Composable
internal fun KindleConnectionStatusLine(status: KindleDeviceStatus, onEject: (() -> Unit)? = null) {
    val palette = LocalShioriPalette.current
    val message = when (status) {
        KindleDeviceStatus.Disconnected -> return
        is KindleDeviceStatus.Connected -> "Kindle connected · ${status.device.name}"
        is KindleDeviceStatus.Unavailable -> kindleUnavailableHeadline(status.helpText)
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 20.dp).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        if (status is KindleDeviceStatus.Connected) WText("●", style = MaterialTheme.typography.labelSmall, color = palette.accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            WText(message, style = MaterialTheme.typography.bodySmall, color = palette.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (status is KindleDeviceStatus.Unavailable) WText(kindleUnavailableDetail(status.helpText), style = MaterialTheme.typography.bodySmall, color = palette.textFaint, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { contentDescription = status.helpText })
        }
        if (onEject != null && status is KindleDeviceStatus.Connected && status.device is KindleDevice.MtpHeld) {
            Box(
                Modifier.heightIn(min = 28.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onEject).padding(horizontal = 8.dp)
                    .semantics { contentDescription = "Eject Kindle" },
                contentAlignment = Alignment.Center,
            ) {
                WText("Eject", style = MaterialTheme.typography.labelMedium, color = if (palette.isDark) palette.pillTintText else palette.accent)
            }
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
