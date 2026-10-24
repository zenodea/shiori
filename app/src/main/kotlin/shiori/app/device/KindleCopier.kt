package shiori.app.device

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE

/** Progress for the current AZW3 file; mass-storage copies also report byte progress. */
data class KindleCopyProgress(
    val completedFiles: Int,
    val totalFiles: Int,
    val currentFileName: String,
    val fileProgress: Double?,
    val bytesCopied: Long? = null,
    val totalBytes: Long? = null,
)

class KindleCopyException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/** Copies only explicitly supplied AZW3 exports to a detected Kindle. */
class KindleCopier(
    private val commandRunner: KindleCommandRunner = ProcessKindleCommandRunner(),
    private val holderDetector: MtpDeviceHolderDetector = MtpDeviceHolderDetector(commandRunner = commandRunner),
) {
    suspend fun copy(
        device: KindleDevice,
        files: List<Path>,
        onProgress: (KindleCopyProgress) -> Unit = {},
    ) {
        validateFiles(files)
        when (device) {
            is KindleDevice.MassStorage -> copyToMassStorage(device, files, onProgress)
            is KindleDevice.Mtp -> copyToMtp(device, files, onProgress)
            is KindleDevice.MtpHeld -> device.session.send(files, onProgress)
        }
    }

    private suspend fun copyToMassStorage(
        device: KindleDevice.MassStorage,
        files: List<Path>,
        onProgress: (KindleCopyProgress) -> Unit,
    ) {
        if (!Files.isDirectory(device.documentsDirectory)) {
            throw KindleCopyException("The Kindle documents folder is no longer available. Reconnect the Kindle and retry.")
        }
        val context = currentCoroutineContext()
        files.forEachIndexed { index, file ->
            context.ensureActive()
            val size = Files.size(file)
            val destination = device.documentsDirectory.resolve(file.fileName.toString())
            onProgress(KindleCopyProgress(index, files.size, file.fileName.toString(), 0.0, 0, size))
            var destinationCreated = false
            try {
                withContext(Dispatchers.IO) {
                    Files.newInputStream(file).use { input ->
                        Files.newOutputStream(destination, CREATE_NEW, WRITE).use { output ->
                            destinationCreated = true
                            val buffer = ByteArray(COPY_BUFFER_SIZE)
                            var copied = 0L
                            while (true) {
                                context.ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                copied += read
                                onProgress(
                                    KindleCopyProgress(
                                        index,
                                        files.size,
                                        file.fileName.toString(),
                                        if (size == 0L) 1.0 else copied.toDouble() / size,
                                        copied,
                                        size,
                                    ),
                                )
                            }
                            output.flush()
                        }
                    }
                }
                onProgress(KindleCopyProgress(index + 1, files.size, file.fileName.toString(), 1.0, size, size))
            } catch (cancelled: CancellationException) {
                if (destinationCreated) runCatching { Files.deleteIfExists(destination) }
                throw cancelled
            } catch (exists: FileAlreadyExistsException) {
                throw KindleCopyException(
                    "A file named ${file.fileName} already exists in the Kindle documents folder. Rename the export or remove that specific duplicate, then retry.",
                    exists,
                )
            } catch (error: Exception) {
                if (destinationCreated) runCatching { Files.deleteIfExists(destination) }
                throw KindleCopyException("Could not copy ${file.fileName} to the Kindle: ${error.message ?: "file copy failed"}", error)
            }
        }
    }

    private suspend fun copyToMtp(
        device: KindleDevice.Mtp,
        files: List<Path>,
        onProgress: (KindleCopyProgress) -> Unit,
    ) {
        files.forEachIndexed { index, file ->
            currentCoroutineContext().ensureActive()
            val name = file.fileName.toString()
            onProgress(KindleCopyProgress(index, files.size, name, 0.0))
            var currentProgress = 0.0
            val result = try {
                commandRunner.run(buildMtpSendFileArguments(device.tools, file, device.documentsFolderId)) { line ->
                    PERCENT_REGEX.find(line)?.groupValues?.get(1)?.toDoubleOrNull()?.let { percent ->
                        currentProgress = (percent / 100.0).coerceIn(currentProgress, 1.0)
                        onProgress(KindleCopyProgress(index, files.size, name, currentProgress))
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = if (isDeviceBusy(error.message.orEmpty())) deviceBusyMessage(holderDetector.findHolder(device.name))
                else "Could not copy $name to the Kindle over USB: ${error.message ?: "MTP transfer failed"}"
                throw KindleCopyException(message, error)
            }
            if (result.exitCode != 0) {
                val message = if (isDeviceBusy(result.output)) deviceBusyMessage(holderDetector.findHolder(device.name))
                else "Could not copy $name to the Kindle over USB. ${result.output.trim().takeLast(MAX_ERROR_OUTPUT).ifBlank { "MTP transfer failed." }}"
                throw KindleCopyException(message)
            }
            onProgress(KindleCopyProgress(index + 1, files.size, name, 1.0))
        }
    }

    private fun validateFiles(files: List<Path>) {
        if (files.isEmpty()) throw KindleCopyException("Choose at least one finished AZW3 export to copy.")
        val names = HashSet<String>()
        for (file in files) {
            if (!file.fileName.toString().endsWith(".azw3", ignoreCase = true)) {
                throw KindleCopyException("Only finished AZW3 exports can be copied to Kindle over USB: ${file.fileName}")
            }
            if (!Files.isRegularFile(file)) throw KindleCopyException("The exported file does not exist: $file")
            if (!names.add(file.fileName.toString().lowercase())) {
                throw KindleCopyException("The selected exports contain duplicate file names: ${file.fileName}")
            }
        }
    }

    private companion object {
        const val COPY_BUFFER_SIZE = 64 * 1024
        const val MAX_ERROR_OUTPUT = 1000
        val PERCENT_REGEX = Regex("(?:progress\\s*[:=]?\\s*)?(\\d{1,3})%", RegexOption.IGNORE_CASE)
    }
}
