package shiori.app.device

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicReference

/** Absolute executable paths for the libmtp command-line tools. */
data class MtpCliTools(
    val detect: Path,
    val folders: Path,
    val sendFile: Path,
)

class MtpCliToolsLocator(
    pathValue: String = System.getenv("PATH").orEmpty(),
    additionalDirectories: List<Path> = DEFAULT_TOOL_DIRECTORIES,
) {
    private val searchDirectories = buildList {
        pathValue.split(System.getProperty("path.separator")).filter(String::isNotBlank).forEach { add(Path.of(it)) }
        addAll(additionalDirectories)
    }.distinct()

    fun locate(): MtpCliTools? {
        val detect = findExecutable("mtp-detect") ?: return null
        val folders = findExecutable("mtp-folders") ?: return null
        val sendFile = findExecutable("mtp-sendfile") ?: return null
        return MtpCliTools(detect, folders, sendFile)
    }

    fun helpText(): String =
        "MTP Kindle transfer needs the libmtp command-line tools (mtp-detect, mtp-folders, and mtp-sendfile). " +
            "Install libmtp (for example, run `brew install libmtp` on macOS), then restart Shiori."

    private fun findExecutable(name: String): Path? = searchDirectories.asSequence()
        .map { it.resolve(name) }
        .firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }

    companion object {
        private val DEFAULT_TOOL_DIRECTORIES = listOf(
            Path.of("/opt/homebrew/bin"),
            Path.of("/usr/local/bin"),
            Path.of("/usr/bin"),
            Path.of("/opt/local/bin"),
        )
    }
}

/** Injectable command boundary so device detection and transfers can be tested without USB hardware. */
fun interface KindleCommandRunner {
    suspend fun run(arguments: List<String>): KindleCommandResult

    suspend fun run(
        arguments: List<String>,
        timeoutMillis: Long? = null,
        onOutput: (String) -> Unit = {},
    ): KindleCommandResult {
        val result = run(arguments)
        result.output.lineSequence().forEach(onOutput)
        return result
    }
}

data class KindleCommandResult(val exitCode: Int, val output: String)

class ProcessKindleCommandRunner : KindleCommandRunner {
    override suspend fun run(arguments: List<String>): KindleCommandResult = run(arguments, null, {})

    override suspend fun run(
        arguments: List<String>,
        timeoutMillis: Long?,
        onOutput: (String) -> Unit,
    ): KindleCommandResult = withContext(Dispatchers.IO) {
        require(arguments.isNotEmpty()) { "Command must not be empty" }
        val process = ProcessBuilder(arguments).redirectErrorStream(true).start()
        val lines = LinkedBlockingQueue<String>()
        val readerFailure = AtomicReference<Throwable?>(null)
        val readerDone = AtomicReference(false)
        val reader = Thread({
            try {
                BufferedReader(InputStreamReader(process.inputStream)).use { input ->
                    while (true) {
                        val line = input.readLine() ?: break
                        lines.put(line)
                    }
                }
            } catch (error: Throwable) {
                readerFailure.set(error)
            } finally {
                readerDone.set(true)
            }
        }, "kindle-command-output").apply {
            isDaemon = true
            start()
        }
        val context = currentCoroutineContext()
        val startedAt = System.nanoTime()
        val output = StringBuilder()

        try {
            while (true) {
                context.ensureActive()
                drainOutput(lines, output, onOutput)
                if (process.waitFor(100, TimeUnit.MILLISECONDS)) break
                if (timeoutMillis != null && (System.nanoTime() - startedAt) / 1_000_000 >= timeoutMillis) {
                    throw TimeoutException("Command timed out after ${timeoutMillis} ms: ${arguments.first()}")
                }
            }
            while (!readerDone.get() || lines.isNotEmpty()) {
                context.ensureActive()
                drainOutput(lines, output, onOutput)
                if (!readerDone.get()) Thread.sleep(5)
            }
            readerFailure.get()?.let { throw it }
            KindleCommandResult(process.exitValue(), output.toString())
        } catch (error: Throwable) {
            process.destroyForcibly()
            runCatching { process.inputStream.close() }
            reader.interrupt()
            throw error
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    private fun drainOutput(
        lines: LinkedBlockingQueue<String>,
        output: StringBuilder,
        onOutput: (String) -> Unit,
    ) {
        while (true) {
            val line = lines.poll() ?: break
            if (output.isNotEmpty()) output.appendLine()
            output.append(line)
            if (output.length > MAX_CAPTURED_OUTPUT) output.delete(0, output.length - MAX_CAPTURED_OUTPUT)
            onOutput(line)
        }
    }

    private companion object {
        const val MAX_CAPTURED_OUTPUT = 16_000
    }
}

internal fun buildMtpSendFileArguments(tools: MtpCliTools, file: Path, folderId: String): List<String> = listOf(
    tools.sendFile.toAbsolutePath().toString(),
    file.toAbsolutePath().toString(),
    folderIdForSendFile(folderId),
)
