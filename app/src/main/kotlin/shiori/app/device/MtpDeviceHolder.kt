package shiori.app.device

import kotlinx.coroutines.CancellationException

/** The process macOS reports as having exclusive access to a USB device interface. */
data class MtpDeviceHolder(
    val pid: Int,
    val processName: String,
)

/** Reads macOS IOKit ownership metadata only after libmtp reports a busy Kindle. */
class MtpDeviceHolderDetector(
    private val platform: HostPlatform = HostPlatform.current(),
    private val commandRunner: KindleCommandRunner = ProcessKindleCommandRunner(),
) {
    suspend fun findHolder(deviceName: String): MtpDeviceHolder? {
        if (platform != HostPlatform.MACOS) return null
        val result = try {
            commandRunner.run(
                arguments = listOf(
                    IOREG_EXECUTABLE,
                    "-l",
                    "-w0",
                    "-r",
                    "-c",
                    "IOUSBHostInterface",
                    "-k",
                    "USB Vendor Name",
                    "-k",
                    "USB Product Name",
                    "-k",
                    "UsbExclusiveOwner",
                ),
                timeoutMillis = IOREG_TIMEOUT_MILLIS,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
        if (result.exitCode != 0) return null
        return findUsbExclusiveOwner(result.output, deviceName)
    }

    private companion object {
        const val IOREG_EXECUTABLE = "/usr/sbin/ioreg"
        const val IOREG_TIMEOUT_MILLIS = 5_000L
    }
}

internal data class UsbExclusiveOwner(
    val deviceName: String,
    val holder: MtpDeviceHolder,
)

/** Parses ioreg interface records without relying on process-list guesses. */
internal fun findUsbExclusiveOwner(output: String, deviceName: String): MtpDeviceHolder? =
    parseUsbExclusiveOwners(output)
        .firstOrNull { owner ->
            owner.deviceName.contains(deviceName, ignoreCase = true) ||
                deviceName.contains(owner.deviceName, ignoreCase = true) ||
                (owner.deviceName.contains("kindle", ignoreCase = true) && deviceName.contains("kindle", ignoreCase = true))
        }
        ?.holder

internal fun parseUsbExclusiveOwners(output: String): List<UsbExclusiveOwner> {
    val headers = IOREG_NODE_HEADER.findAll(output).toList()
    val sections = if (headers.isEmpty()) {
        listOf(output)
    } else {
        headers.mapIndexed { index, header ->
            output.substring(header.range.last + 1, headers.getOrNull(index + 1)?.range?.first ?: output.length)
        }
    }
    return sections.mapNotNull { section ->
        val deviceName = USB_PRODUCT_REGEX.find(section)?.groupValues?.get(1)?.trim()?.trim('"')
            ?: return@mapNotNull null
        val owner = USB_EXCLUSIVE_OWNER_REGEX.find(section)?.groupValues
            ?: return@mapNotNull null
        val pid = owner[1].toIntOrNull() ?: return@mapNotNull null
        val processName = owner[2].trim().trim('"').substringAfterLast('/').takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        UsbExclusiveOwner(deviceName, MtpDeviceHolder(pid, processName))
    }.distinctBy { it.deviceName to it.holder.pid }
}

internal fun deviceBusyMessage(holder: MtpDeviceHolder?): String {
    if (holder == null) {
        return "The Kindle reports that its MTP interface is busy. Quit other USB transfer apps, wake and unlock the Kindle, then retry."
    }
    val process = holder.processName
    val pid = "PID ${holder.pid}"
    return when (process.lowercase()) {
        "ptpcamerad" ->
            "ptpcamerad ($pid) has exclusive access to this Kindle. Quit Image Capture, Photos, Preview, or Google Drive, then retry. Do not kill it; macOS may restart it."
        "icdd" ->
            "icdd ($pid) has exclusive access to this Kindle. Quit Image Capture or Photos, then retry. Do not kill it; macOS may restart it."
        else -> {
            val normalized = process.lowercase()
            val knownName = when {
                normalized.contains("calibre") -> "Calibre"
                normalized.contains("openmtp") -> "OpenMTP"
                normalized.contains("android") && normalized.contains("file transfer") -> "Android File Transfer"
                else -> process
            }
            "$knownName ($pid) has exclusive access to the Kindle's USB interface. Quit it, wake and unlock the Kindle, then retry."
        }
    }
}

private val IOREG_NODE_HEADER = Regex("(?m)^[\\t |]*\\+-o\\s+[^\\n]*")
private val USB_PRODUCT_REGEX = Regex("(?m)^\\s*\\\"USB Product Name\\\"\\s*=\\s*\\\"([^\\\"]+)\\\"")
private val USB_EXCLUSIVE_OWNER_REGEX = Regex("(?m)^\\s*\\\"UsbExclusiveOwner\\\"\\s*=\\s*\\\"pid\\s+(\\d+)\\s*,\\s*([^\\\"]+)\\\"")
