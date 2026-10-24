package shiori.app.device

import kotlinx.coroutines.CancellationException
import java.nio.file.Files
import java.nio.file.Path

sealed interface KindleDevice {
    val name: String

    data class MassStorage(
        override val name: String,
        val documentsDirectory: Path,
    ) : KindleDevice

    data class Mtp(
        override val name: String,
        val documentsFolderId: String,
        val tools: MtpCliTools,
    ) : KindleDevice

    /** A Kindle whose MTP session Shiori keeps open; copies go through that session. */
    class MtpHeld internal constructor(
        override val name: String,
        internal val session: HeldMtpSession,
    ) : KindleDevice {
        override fun equals(other: Any?): Boolean = other is MtpHeld && other.name == name && other.session === session
        override fun hashCode(): Int = name.hashCode()
    }
}

sealed interface KindleDeviceStatus {
    data object Disconnected : KindleDeviceStatus
    data class Connected(val device: KindleDevice) : KindleDeviceStatus
    data class Unavailable(val helpText: String) : KindleDeviceStatus
}

enum class HostPlatform {
    MACOS,
    LINUX,
    OTHER;

    companion object {
        fun current(osName: String = System.getProperty("os.name")): HostPlatform = when {
            osName.contains("mac", ignoreCase = true) || osName.contains("darwin", ignoreCase = true) -> MACOS
            osName.contains("linux", ignoreCase = true) -> LINUX
            else -> OTHER
        }
    }
}

/** Detects mounted Kindles first, then asks libmtp about a connected MTP device. */
class KindleDeviceDetector(
    private val platform: HostPlatform = HostPlatform.current(),
    private val username: String = System.getenv("USER") ?: System.getProperty("user.name"),
    private val volumesDirectory: Path = Path.of("/Volumes"),
    private val mediaDirectory: Path = Path.of("/media"),
    private val runMediaDirectory: Path = Path.of("/run/media"),
    private val toolsLocator: MtpCliToolsLocator = MtpCliToolsLocator(),
    private val commandRunner: KindleCommandRunner = ProcessKindleCommandRunner(),
    private val holderDetector: MtpDeviceHolderDetector = MtpDeviceHolderDetector(platform, commandRunner),
) {
    suspend fun detect(): KindleDeviceStatus {
        findMassStorageDevice()?.let { return KindleDeviceStatus.Connected(it) }

        val tools = toolsLocator.locate() ?: return KindleDeviceStatus.Unavailable(toolsLocator.helpText())
        val deviceResult = try {
            commandRunner.run(listOf(tools.detect.toString()), timeoutMillis = DETECTION_TIMEOUT_MILLIS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return KindleDeviceStatus.Unavailable("Could not check for an MTP Kindle: ${error.message ?: "command failed"}")
        }
        if (deviceResult.exitCode != 0) {
            if (isDeviceBusy(deviceResult.output)) return busyStatus("Kindle")
            return KindleDeviceStatus.Disconnected
        }

        val info = parseMtpDevice(deviceResult.output) ?: return KindleDeviceStatus.Disconnected
        val folderResult = try {
            commandRunner.run(listOf(tools.folders.toString()), timeoutMillis = DETECTION_TIMEOUT_MILLIS)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return KindleDeviceStatus.Unavailable("Could not inspect the Kindle's MTP folders: ${error.message ?: "command failed"}")
        }
        if (folderResult.exitCode != 0) {
            if (isDeviceBusy(folderResult.output)) return busyStatus(info.name)
            return KindleDeviceStatus.Unavailable("Could not inspect the Kindle's MTP folders. Reconnect the Kindle and retry.")
        }
        val documentsFolder = parseMtpFolders(folderResult.output)
            .firstOrNull { it.name.equals("documents", ignoreCase = true) }
            ?: return KindleDeviceStatus.Unavailable("Could not find the Kindle documents folder over MTP. Reconnect the Kindle and retry.")

        return KindleDeviceStatus.Connected(
            KindleDevice.Mtp(info.name, documentsFolder.folderId, tools),
        )
    }

    private suspend fun busyStatus(deviceName: String): KindleDeviceStatus.Unavailable =
        KindleDeviceStatus.Unavailable(deviceBusyMessage(holderDetector.findHolder(deviceName)))

    internal fun findMassStorageDevice(): KindleDevice.MassStorage? {
        val roots = when (platform) {
            HostPlatform.MACOS -> listOf(volumesDirectory)
            HostPlatform.LINUX -> listOf(mediaDirectory.resolve(username), runMediaDirectory.resolve(username))
            HostPlatform.OTHER -> emptyList()
        }
        for (root in roots) {
            for (mount in childDirectories(root)) {
                val documents = childDirectory(mount, "documents") ?: continue
                if (childDirectory(mount, "system") == null) continue
                return KindleDevice.MassStorage(mount.fileName.toString(), documents)
            }
        }
        return null
    }

    private fun childDirectories(parent: Path): List<Path> = runCatching {
        if (!Files.isDirectory(parent)) return@runCatching emptyList()
        Files.list(parent).use { children -> children.filter(Files::isDirectory).toList() }
    }.getOrDefault(emptyList())

    private fun childDirectory(parent: Path, name: String): Path? = runCatching {
        Files.list(parent).use { children ->
            children.filter(Files::isDirectory)
                .filter { it.fileName.toString().equals(name, ignoreCase = true) }
                .findFirst()
                .orElse(null)
        }
    }.getOrNull()

    private companion object {
        const val DETECTION_TIMEOUT_MILLIS = 10_000L
    }
}

internal data class MtpDeviceInfo(val name: String)

internal data class MtpFolder(
    val folderId: String,
    val parentId: String,
    val storageId: String,
    val name: String,
)

/** Returns a Kindle only when libmtp identifies exactly one attached raw device. */
internal fun parseMtpDevice(output: String): MtpDeviceInfo? {
    val count = DEVICE_COUNT_REGEX.find(output)?.groupValues?.get(1)?.toIntOrNull()
    val rawDevices = output.lineSequence().mapNotNull { RAW_DEVICE_LINE_REGEX.find(it)?.groupValues?.get(1)?.trim() }.toList()
    if (count != null && count != 1) return null
    if (count == null && rawDevices.size > 1) return null

    val identified = output.lineSequence().firstNotNullOfOrNull { line ->
        val match = IDENTIFIED_DEVICE_REGEX.find(line) ?: return@firstNotNullOfOrNull null
        val descriptor = match.groupValues[1].trim()
        if (!descriptor.contains("kindle", ignoreCase = true)) return@firstNotNullOfOrNull null
        descriptor.removeSurrounding("\"", "\"").ifBlank { null }
    }
    if (identified != null) return MtpDeviceInfo(identified)

    val listed = output.lineSequence().firstNotNullOfOrNull { line ->
        val match = RAW_DEVICE_LINE_REGEX.find(line) ?: return@firstNotNullOfOrNull null
        val descriptor = match.groupValues[1].trim()
        if (!descriptor.contains("kindle", ignoreCase = true)) return@firstNotNullOfOrNull null
        descriptor.removeSurrounding("\"", "\"").ifBlank { null }
    }
    return listed?.let(::MtpDeviceInfo)
}

internal fun parseMtpFolders(output: String): List<MtpFolder> = output.lineSequence().mapNotNull { line ->
    val match = MTP_FOLDER_REGEX.find(line) ?: return@mapNotNull null
    MtpFolder(
        folderId = match.groupValues[1],
        parentId = match.groupValues[2],
        storageId = match.groupValues[3],
        name = match.groupValues[4].trim().removeSurrounding("\"", "\""),
    )
}.toList()

internal fun folderIdForSendFile(folderId: String): String {
    val normalized = folderId.trim()
    return if (normalized.startsWith("0x", ignoreCase = true)) {
        normalized.substring(2).toLong(16).toString()
    } else {
        normalized.toLong().toString()
    }
}

internal fun isDeviceBusy(output: String): Boolean = BUSY_REGEX.containsMatchIn(output)

private val DEVICE_COUNT_REGEX = Regex("Found\\s+(\\d+)\\s+device\\(s\\)", RegexOption.IGNORE_CASE)
private val IDENTIFIED_DEVICE_REGEX = Regex("\\bDevice\\s+\\d+\\s+\\([^)]*\\)\\s+is\\s+(?:an?\\s+)?(.+)$", RegexOption.IGNORE_CASE)
private val RAW_DEVICE_LINE_REGEX = Regex("^\\s*\\d+\\s*:\\s*(.+)$")
private val MTP_FOLDER_REGEX = Regex(
    "Folder\\s+ID:\\s*(0x[0-9a-f]+|[0-9]+).*?Parent\\s+ID:\\s*(0x[0-9a-f]+|[0-9]+).*?Storage\\s*ID:\\s*(0x[0-9a-f]+|[0-9]+).*?Name:\\s*(.+)$",
    RegexOption.IGNORE_CASE,
)
private val BUSY_REGEX = Regex("(?:device|mtp|usb|resource).{0,50}busy|busy.{0,50}(?:device|mtp|usb|resource)", RegexOption.IGNORE_CASE)
