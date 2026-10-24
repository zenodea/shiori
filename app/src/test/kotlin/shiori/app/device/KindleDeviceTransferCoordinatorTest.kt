package shiori.app.device

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import shiori.app.ui.ExportJobFile
import shiori.app.ui.ExportJobUiState
import shiori.app.ui.ExportUiStatus
import shiori.app.ui.KindleCopyStatus
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class KindleDeviceTransferCoordinatorTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun pollingIsSingleFlightAndPausedUntilCopyFinishes() = runBlocking {
        val toolsDirectory = tempDir.resolve("bin")
        Files.createDirectories(toolsDirectory)
        listOf("mtp-detect", "mtp-folders", "mtp-sendfile").forEach { tool ->
            Files.createFile(toolsDirectory.resolve(tool)).toFile().setExecutable(true)
        }
        val tools = MtpCliTools(
            toolsDirectory.resolve("mtp-detect"),
            toolsDirectory.resolve("mtp-folders"),
            toolsDirectory.resolve("mtp-sendfile"),
        )
        val source = tempDir.resolve("part.azw3")
        Files.write(source, byteArrayOf(1, 2, 3))

        val detectionEntered = CompletableDeferred<Unit>()
        val holdDetection = CompletableDeferred<Unit>()
        val copyEntered = CompletableDeferred<Unit>()
        val releaseCopy = CompletableDeferred<Unit>()
        val copyCompleted = CompletableDeferred<Unit>()
        val detectionCount = AtomicInteger()
        val activeCommands = AtomicInteger()
        val maximumActiveCommands = AtomicInteger()
        val runner = object : KindleCommandRunner {
            override suspend fun run(arguments: List<String>): KindleCommandResult = run(arguments, null, {})

            override suspend fun run(
                arguments: List<String>,
                timeoutMillis: Long?,
                onOutput: (String) -> Unit,
            ): KindleCommandResult {
                val command = Path.of(arguments.first()).fileName.toString()
                val active = activeCommands.incrementAndGet()
                maximumActiveCommands.updateAndGet { previous -> maxOf(previous, active) }
                try {
                    return when (command) {
                        "mtp-detect" -> {
                            if (detectionCount.incrementAndGet() == 1) {
                                detectionEntered.complete(Unit)
                                holdDetection.await()
                            }
                            KindleCommandResult(0, mtpDeviceOutput)
                        }
                        "mtp-folders" -> KindleCommandResult(0, mtpFoldersOutput)
                        "mtp-sendfile" -> {
                            copyEntered.complete(Unit)
                            releaseCopy.await()
                            KindleCommandResult(0, "")
                        }
                        else -> error("Unexpected command: $arguments")
                    }
                } finally {
                    activeCommands.decrementAndGet()
                }
            }
        }
        val detector = KindleDeviceDetector(
            platform = HostPlatform.OTHER,
            volumesDirectory = tempDir.resolve("Volumes"),
            toolsLocator = MtpCliToolsLocator(pathValue = "", additionalDirectories = listOf(toolsDirectory)),
            commandRunner = runner,
        )
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = KindleDeviceTransferCoordinator(
            scope = scope,
            detector = detector,
            copier = KindleCopier(runner, MtpDeviceHolderDetector(HostPlatform.OTHER, runner)),
            heldSessionFactory = { null },
            onDeviceStatus = {},
            onCopyState = { _, state ->
                when (state?.status) {
                    KindleCopyStatus.COMPLETE -> copyCompleted.complete(Unit)
                    KindleCopyStatus.FAILED -> copyCompleted.completeExceptionally(
                        AssertionError(state.error ?: "Copy unexpectedly failed"),
                    )
                    else -> Unit
                }
            },
        )
        val job = ExportJobUiState(
            id = "job-1",
            mangaId = "manga-1",
            mangaTitle = "Test Manga",
            status = ExportUiStatus.COMPLETE,
            outputDirectory = tempDir.toString(),
            files = listOf(ExportJobFile(source.fileName.toString(), Files.size(source))),
        )
        val connected = KindleDeviceStatus.Connected(KindleDevice.Mtp("Kindle Paperwhite", "42", tools))

        try {
            coordinator.refresh()
            withTimeout(2_000) { detectionEntered.await() }
            coordinator.refresh()
            assertEquals(1, detectionCount.get(), "Repeated polls must share the in-flight detector command")

            coordinator.copy(job, connected)
            withTimeout(2_000) { copyEntered.await() }
            coordinator.refresh()
            assertEquals(1, detectionCount.get(), "Polling must stay paused while the copy command is active")
            assertEquals(1, maximumActiveCommands.get(), "Detection must be drained before the copy starts")

            releaseCopy.complete(Unit)
            withTimeout(2_000) { copyCompleted.await() }
            withTimeout(2_000) {
                while (detectionCount.get() < 2) {
                    coordinator.refresh()
                    delay(10)
                }
            }
            assertEquals(1, maximumActiveCommands.get(), "Only one MTP command may own the device at a time")
            assertTrue(detectionCount.get() >= 2, "Polling should resume after copy finishes")
        } finally {
            coordinator.close()
            scope.cancel()
        }
    }

    @Test
    fun retryWithUnavailableCachedStatusRedetectsBeforeCopying() = runBlocking {
        val toolsDirectory = tempDir.resolve("bin")
        Files.createDirectories(toolsDirectory)
        listOf("mtp-detect", "mtp-folders", "mtp-sendfile").forEach { tool ->
            Files.createFile(toolsDirectory.resolve(tool)).toFile().setExecutable(true)
        }
        val tools = MtpCliTools(
            toolsDirectory.resolve("mtp-detect"),
            toolsDirectory.resolve("mtp-folders"),
            toolsDirectory.resolve("mtp-sendfile"),
        )
        val source = tempDir.resolve("retry.azw3")
        Files.write(source, byteArrayOf(1))
        val commands = mutableListOf<String>()
        val runner = KindleCommandRunner { arguments ->
            val name = Path.of(arguments.first()).fileName.toString()
            commands += name
            when (name) {
                "mtp-detect" -> KindleCommandResult(0, mtpDeviceOutput)
                "mtp-folders" -> KindleCommandResult(0, mtpFoldersOutput)
                "mtp-sendfile" -> KindleCommandResult(0, "")
                else -> error("Unexpected command: $arguments")
            }
        }
        val detected = CompletableDeferred<KindleDeviceStatus>()
        val copied = CompletableDeferred<Unit>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val coordinator = KindleDeviceTransferCoordinator(
            scope = scope,
            detector = KindleDeviceDetector(
                platform = HostPlatform.OTHER,
                volumesDirectory = tempDir.resolve("Volumes"),
                toolsLocator = MtpCliToolsLocator(pathValue = "", additionalDirectories = listOf(toolsDirectory)),
                commandRunner = runner,
            ),
            copier = KindleCopier(runner, MtpDeviceHolderDetector(HostPlatform.OTHER, runner)),
            heldSessionFactory = { null },
            onDeviceStatus = { detected.complete(it) },
            onCopyState = { _, state -> if (state?.status == KindleCopyStatus.COMPLETE) copied.complete(Unit) },
        )
        val job = ExportJobUiState(
            id = "retry-job",
            mangaId = "manga-1",
            mangaTitle = "Test Manga",
            status = ExportUiStatus.COMPLETE,
            outputDirectory = tempDir.toString(),
            files = listOf(ExportJobFile(source.fileName.toString(), Files.size(source))),
        )

        try {
            coordinator.copy(job, KindleDeviceStatus.Unavailable("A previous MTP poll found the device busy."))
            withTimeout(2_000) { copied.await() }

            assertIs<KindleDeviceStatus.Connected>(withTimeout(2_000) { detected.await() })
            assertEquals(listOf("mtp-detect", "mtp-folders", "mtp-sendfile"), commands)
        } finally {
            coordinator.close()
            scope.cancel()
        }
    }

    private companion object {
        val mtpDeviceOutput = """
            Found 1 device(s):
            0: Amazon Kindle Paperwhite
            Device 0 (VID=1949 and PID=0004) is a Amazon Kindle Paperwhite
        """.trimIndent()

        val mtpFoldersOutput = """
            Folder ID: 0x0000002a Parent ID: 0x00000000 StorageID: 0x00010001 Name: "documents"
        """.trimIndent()
    }
}
