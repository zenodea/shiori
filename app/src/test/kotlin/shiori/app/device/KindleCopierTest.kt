package shiori.app.device

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KindleCopierTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun copiesOnlySelectedAzW3ToMassStorageAndReportsByteProgress() = runBlocking {
        val source = tempDir.resolve("part 01.azw3")
        val content = ByteArray(180_000) { (it % 251).toByte() }
        Files.write(source, content)
        val documents = tempDir.resolve("Kindle/documents")
        Files.createDirectories(documents)
        val progress = mutableListOf<KindleCopyProgress>()

        KindleCopier().copy(KindleDevice.MassStorage("Kindle", documents), listOf(source), progress::add)

        assertEquals(content.toList(), Files.readAllBytes(documents.resolve(source.fileName)).toList())
        assertTrue(progress.any { (it.bytesCopied ?: 0) > 0 && it.fileProgress != null })
        assertEquals(1, progress.last().completedFiles)
        assertEquals(1.0, progress.last().fileProgress)
    }

    @Test
    fun refusesToOverwriteExistingMassStorageFile() = runBlocking {
        val source = tempDir.resolve("part.azw3")
        val existing = tempDir.resolve("Kindle/documents/part.azw3")
        Files.write(source, byteArrayOf(1, 2, 3))
        Files.createDirectories(existing.parent)
        Files.writeString(existing, "keep this existing file")

        val error = assertFailsWith<KindleCopyException> {
            KindleCopier().copy(KindleDevice.MassStorage("Kindle", existing.parent), listOf(source))
        }

        assertTrue(error.message.orEmpty().contains("already exists"))
        assertEquals("keep this existing file", Files.readString(existing))
    }

    @Test
    fun cancellationRemovesOnlyThePartialMassStorageCopy() = runBlocking {
        val source = tempDir.resolve("part.azw3")
        Files.write(source, ByteArray(2 * 1024 * 1024) { 7 })
        val documents = tempDir.resolve("Kindle/documents")
        Files.createDirectories(documents)
        lateinit var job: Job
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        job = scope.launch(start = CoroutineStart.LAZY) {
            KindleCopier().copy(KindleDevice.MassStorage("Kindle", documents), listOf(source)) { progress ->
                if ((progress.bytesCopied ?: 0) > 0) job.cancel()
            }
        }
        job.start()

        job.join()
        assertTrue(job.isCancelled)
        assertFalse(Files.exists(documents.resolve(source.fileName)))
        scope.cancel()
    }

    @Test
    fun mtpCopyBuildsSendCommandAndReportsPerFileProgress() = runBlocking {
        val source = tempDir.resolve("part.azw3")
        Files.write(source, byteArrayOf(1, 2, 3))
        val tools = MtpCliTools(Path.of("/tools/mtp-detect"), Path.of("/tools/mtp-folders"), Path.of("/tools/mtp-sendfile"))
        val commands = mutableListOf<List<String>>()
        val progress = mutableListOf<KindleCopyProgress>()
        val runner = KindleCommandRunner { arguments ->
            commands += arguments
            KindleCommandResult(0, "Progress: 50%")
        }

        KindleCopier(runner).copy(KindleDevice.Mtp("Kindle", "0x0000002a", tools), listOf(source), progress::add)

        assertEquals(
            listOf("/tools/mtp-sendfile", source.toAbsolutePath().toString(), "42"),
            commands.single(),
        )
        assertTrue(progress.any { it.fileProgress == 0.5 })
        assertEquals(1, progress.last().completedFiles)
    }

    @Test
    fun mtpBusyErrorDoesNotGuessWhichApplicationOwnsTheKindle() = runBlocking {
        val source = tempDir.resolve("part.azw3")
        Files.write(source, byteArrayOf(1))
        val tools = MtpCliTools(Path.of("/tools/mtp-detect"), Path.of("/tools/mtp-folders"), Path.of("/tools/mtp-sendfile"))
        val runner = KindleCommandRunner { _ -> KindleCommandResult(1, "LIBMTP_ERROR_DEVICE_BUSY") }

        val error = assertFailsWith<KindleCopyException> {
            KindleCopier(runner).copy(KindleDevice.Mtp("Kindle", "1", tools), listOf(source))
        }

        assertTrue(error.message.orEmpty().contains("Quit other USB transfer apps"))
        assertFalse(error.message.orEmpty().contains("Calibre"))
    }

    @Test
    fun mtpBusyCopyNamesMacosPtpcameradAndOffersSafeRecovery() = runBlocking {
        val source = tempDir.resolve("part.azw3")
        Files.write(source, byteArrayOf(1))
        val tools = MtpCliTools(Path.of("/tools/mtp-detect"), Path.of("/tools/mtp-folders"), Path.of("/tools/mtp-sendfile"))
        val ioregOutput = """
            +-o IOUSBHostInterface@0 <class IOUSBHostInterface>
            {
              "USB Product Name" = "Kindle Paperwhite"
              "UsbExclusiveOwner" = "pid 77, ptpcamerad"
            }
        """.trimIndent()
        val runner = object : KindleCommandRunner {
            override suspend fun run(arguments: List<String>): KindleCommandResult = when (Path.of(arguments.first()).fileName.toString()) {
                "mtp-sendfile" -> KindleCommandResult(1, "LIBMTP_ERROR_DEVICE_BUSY")
                "ioreg" -> KindleCommandResult(0, ioregOutput)
                else -> error("Unexpected command: $arguments")
            }
        }

        val error = assertFailsWith<KindleCopyException> {
            KindleCopier(
                runner,
                MtpDeviceHolderDetector(platform = HostPlatform.MACOS, commandRunner = runner),
            ).copy(KindleDevice.Mtp("Amazon Kindle Paperwhite", "1", tools), listOf(source))
        }

        assertTrue(error.message.orEmpty().contains("ptpcamerad (PID 77)"))
        assertTrue(error.message.orEmpty().contains("Quit Image Capture"))
        assertTrue(error.message.orEmpty().contains("Do not kill it"))
    }

    @Test
    fun rejectsNonAzW3FilesBeforeStartingTransfer() = runBlocking {
        val source = tempDir.resolve("part.epub")
        Files.write(source, byteArrayOf(1))
        val runner = KindleCommandRunner { _ -> error("Transfer must not start") }

        val error = assertFailsWith<KindleCopyException> {
            KindleCopier(runner).copy(
                KindleDevice.MassStorage("Kindle", tempDir),
                listOf(source),
            )
        }

        assertTrue(error.message.orEmpty().contains("Only finished AZW3 exports"))
    }
}
