package shiori.app.device

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KindleDeviceTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun detectsMacMassStorageOnlyWhenDocumentsAndSystemFoldersExist() = runBlocking {
        val volumes = tempDir.resolve("Volumes")
        val mount = volumes.resolve("Kindle")
        Files.createDirectories(mount.resolve("documents"))
        Files.createDirectories(mount.resolve("system"))
        val toolsLocator = MtpCliToolsLocator(pathValue = "", additionalDirectories = emptyList())
        val runner = KindleCommandRunner { _ -> error("MTP should not be queried for a mounted Kindle") }

        val status = KindleDeviceDetector(
            platform = HostPlatform.MACOS,
            volumesDirectory = volumes,
            toolsLocator = toolsLocator,
            commandRunner = runner,
        ).detect()

        val device = assertIs<KindleDeviceStatus.Connected>(status).device
        assertEquals("Kindle", device.name)
        assertEquals(mount.resolve("documents"), assertIs<KindleDevice.MassStorage>(device).documentsDirectory)
    }

    @Test
    fun linuxDetectionSearchesBothStandardMountRoots() = runBlocking {
        val media = tempDir.resolve("media")
        val runMedia = tempDir.resolve("run/media")
        val mount = runMedia.resolve("reader-user/Kindle")
        Files.createDirectories(mount.resolve("documents"))
        Files.createDirectories(mount.resolve("system"))
        val status = KindleDeviceDetector(
            platform = HostPlatform.LINUX,
            username = "reader-user",
            mediaDirectory = media,
            runMediaDirectory = runMedia,
            toolsLocator = MtpCliToolsLocator(pathValue = "", additionalDirectories = emptyList()),
            commandRunner = KindleCommandRunner { _ -> error("MTP should not be queried for a mounted Kindle") },
        ).detect()

        val device = assertIs<KindleDevice.MassStorage>(assertIs<KindleDeviceStatus.Connected>(status).device)
        assertEquals(mount.resolve("documents"), device.documentsDirectory)
    }

    @Test
    fun detectsMtpKindleAndFindsDocumentsFolder() = runBlocking {
        val tools = makeToolsDirectory()
        val runner = RecordingRunner { arguments, _, _ ->
            when (Path.of(arguments.first()).fileName.toString()) {
                "mtp-detect" -> KindleCommandResult(0, mtpDeviceOutput)
                "mtp-folders" -> KindleCommandResult(0, mtpFoldersOutput)
                else -> error("Unexpected command: $arguments")
            }
        }
        val status = KindleDeviceDetector(
            platform = HostPlatform.OTHER,
            toolsLocator = MtpCliToolsLocator(pathValue = "", additionalDirectories = listOf(tools)),
            commandRunner = runner,
        ).detect()

        val device = assertIs<KindleDevice.Mtp>(assertIs<KindleDeviceStatus.Connected>(status).device)
        assertEquals("Amazon Kindle Paperwhite", device.name)
        assertEquals("0x0000002a", device.documentsFolderId)
        assertEquals(2, runner.commands.size)
    }

    @Test
    fun busyMtpDetectionNamesTheExclusiveOwnerOfTheKindleInterface() = runBlocking {
        val tools = makeToolsDirectory()
        val runner = RecordingRunner { arguments, _, _ ->
            when (Path.of(arguments.first()).fileName.toString()) {
                "mtp-detect" -> KindleCommandResult(1, "LIBMTP_ERROR_DEVICE_BUSY")
                "ioreg" -> KindleCommandResult(0, ioregKindlePtpcameradOutput)
                else -> error("Unexpected command: $arguments")
            }
        }
        val status = KindleDeviceDetector(
            platform = HostPlatform.MACOS,
            volumesDirectory = tempDir.resolve("Volumes"),
            toolsLocator = MtpCliToolsLocator(pathValue = "", additionalDirectories = listOf(tools)),
            commandRunner = runner,
        ).detect()

        val unavailable = assertIs<KindleDeviceStatus.Unavailable>(status)
        assertTrue(unavailable.helpText.contains("ptpcamerad"))
        assertTrue(unavailable.helpText.contains("PID 314"))
        assertTrue(unavailable.helpText.contains("Do not kill it"))
        assertTrue(runner.commands.any { Path.of(it.first()).fileName.toString() == "ioreg" })
    }

    @Test
    fun ioregLookupIgnoresOwnersOnOtherUsbDevices() {
        assertEquals(
            MtpDeviceHolder(314, "ptpcamerad"),
            findUsbExclusiveOwner(ioregOtherAndKindleOutput, "Amazon Kindle Paperwhite"),
        )
    }

    @Test
    fun busyMessagesNameKnownHoldersWithoutGuessingCalibre() {
        assertTrue(deviceBusyMessage(null).contains("Quit other USB transfer apps"))
        assertTrue(deviceBusyMessage(MtpDeviceHolder(21, "calibre")).contains("Calibre (PID 21)"))
        assertTrue(deviceBusyMessage(MtpDeviceHolder(22, "OpenMTP")).contains("OpenMTP (PID 22)"))
        assertTrue(deviceBusyMessage(MtpDeviceHolder(23, "Android File Transfer Agent")).contains("Android File Transfer (PID 23)"))
        assertTrue(deviceBusyMessage(MtpDeviceHolder(24, "icdd")).contains("icdd (PID 24)"))
    }

    @Test
    fun mtpParserRejectsMultipleConnectedDevicesAndParsesFolderFields() {
        assertNull(parseMtpDevice("Found 2 device(s):\n0: Amazon Kindle\n1: Android Phone"))
        assertEquals("Amazon Kindle", parseMtpDevice("Found 1 device(s):\n0: Amazon Kindle")?.name)
        assertEquals(
            listOf(MtpFolder("0x2a", "0x00", "0x10001", "documents")),
            parseMtpFolders("Folder ID: 0x2a Parent ID: 0x00 StorageID: 0x10001 Name: \"documents\""),
        )
        assertEquals("42", folderIdForSendFile("0x0000002a"))
    }

    @Test
    fun detectsMissingMtpToolsWithInstallHelp() = runBlocking {
        val status = KindleDeviceDetector(
            platform = HostPlatform.OTHER,
            toolsLocator = MtpCliToolsLocator(pathValue = "", additionalDirectories = emptyList()),
        ).detect()

        val unavailable = assertIs<KindleDeviceStatus.Unavailable>(status)
        assertTrue(unavailable.helpText.contains("mtp-sendfile"))
        assertTrue(unavailable.helpText.contains("brew install libmtp"))
    }

    @Test
    fun mtpSendFileCommandUsesAbsolutePathsAndDecimalFolderId() {
        val tools = MtpCliTools(Path.of("/tools/mtp-detect"), Path.of("/tools/mtp-folders"), Path.of("/tools/mtp-sendfile"))
        val file = Path.of("relative", "part 01.azw3")

        assertEquals(
            listOf("/tools/mtp-sendfile", file.toAbsolutePath().toString(), "42"),
            buildMtpSendFileArguments(tools, file, "0x0000002a"),
        )
    }

    private fun makeToolsDirectory(): Path {
        val bin = tempDir.resolve("bin")
        Files.createDirectories(bin)
        listOf("mtp-detect", "mtp-folders", "mtp-sendfile").forEach { name ->
            Files.createFile(bin.resolve(name)).toFile().setExecutable(true)
        }
        return bin
    }

    private class RecordingRunner(
        private val response: suspend (List<String>, Long?, (String) -> Unit) -> KindleCommandResult,
    ) : KindleCommandRunner {
        val commands = mutableListOf<List<String>>()

        override suspend fun run(arguments: List<String>): KindleCommandResult = run(arguments, null, {})

        override suspend fun run(
            arguments: List<String>,
            timeoutMillis: Long?,
            onOutput: (String) -> Unit,
        ): KindleCommandResult {
            commands += arguments
            return response(arguments, timeoutMillis, onOutput)
        }
    }

    private companion object {
        val mtpDeviceOutput = """
            libmtp version: 1.1.23
            Listing raw device(s)
               Found 1 device(s):
               0: Amazon Kindle Paperwhite
            Attempting to connect device(s)
            Device 0 (VID=1949 and PID=0004) is a Amazon Kindle Paperwhite
        """.trimIndent()

        val mtpFoldersOutput = """
            StorageID: 0x00010001
            Folder ID: 0x00000000 Parent ID: 0x00000000 StorageID: 0x00010001 Name: "Internal Storage"
            Folder ID: 0x0000002a Parent ID: 0x00000000 StorageID: 0x00010001 Name: "documents"
        """.trimIndent()

        val ioregKindlePtpcameradOutput = """
            +-o IOUSBHostInterface@0 <class IOUSBHostInterface>
            {
              "USB Product Name" = "Kindle Paperwhite"
              "UsbExclusiveOwner" = "pid 314, ptpcamerad"
            }
        """.trimIndent()

        val ioregOtherAndKindleOutput = """
            +-o IOUSBHostInterface@0 <class IOUSBHostInterface>
            {
              "USB Product Name" = "Camera"
              "UsbExclusiveOwner" = "pid 111, Photos"
            }
            +-o IOUSBHostInterface@1 <class IOUSBHostInterface>
            {
              "USB Product Name" = "Kindle Paperwhite"
              "UsbExclusiveOwner" = "pid 314, ptpcamerad"
            }
        """.trimIndent()
    }
}
