package shiori.export

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import shiori.core.KindleModel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

sealed interface CalibreStatus {
    data class Available(val version: String, val path: String) : CalibreStatus
    data class NotInstalled(val helpText: String) : CalibreStatus
}

class CalibreConversionException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

internal fun buildCalibreArguments(prefix: List<String>, epub: Path, azw3: Path, model: KindleModel): List<String> =
    prefix + listOf(
        epub.toAbsolutePath().toString(),
        azw3.toAbsolutePath().toString(),
        "--output-profile", CalibreProfiles.profileFor(model),
        "--no-inline-toc",
        "--margin-top", "0",
        "--margin-bottom", "0",
        "--margin-left", "0",
        "--margin-right", "0",
    )

/** Resolves Calibre and converts EPUB files to AZW3/KF8 for USB transfer. */
class CalibreConverter {
    private data class Command(val prefix: List<String>, val displayPath: String)

    fun isAvailable(): CalibreStatus {
        val command = findCommand() ?: return CalibreStatus.NotInstalled(
            "USB export requires Calibre's ebook-convert command. Install Calibre, then retry; Send to Kindle EPUB export does not require it.",
        )
        val version = runCatching { runVersion(command) }.getOrElse { "version unavailable" }
        return CalibreStatus.Available(version, command.displayPath)
    }

    suspend fun convert(
        epub: Path,
        azw3: Path,
        model: KindleModel,
        onOutput: (String) -> Unit = {},
    ): Path {
        val command = findCommand() ?: throw CalibreConversionException(
            "USB export requires Calibre's ebook-convert command. Install Calibre to create AZW3 files, or choose Send to Kindle for EPUB.",
        )
        if (!Files.isRegularFile(epub)) throw CalibreConversionException("EPUB input does not exist: $epub")
        Files.createDirectories(azw3.toAbsolutePath().parent)
        Files.deleteIfExists(azw3)
        val args = buildCalibreArguments(command.prefix, epub, azw3, model)
        var process: Process? = null
        try {
            return withContext(Dispatchers.IO) {
                val running = ProcessBuilder(args).redirectErrorStream(true).start()
                process = running
                val log = StringBuilder()
                running.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = reader.readLine() ?: break
                        log.appendLine(line)
                        onOutput(line)
                    }
                }
                val exitCode = running.waitFor()
                if (exitCode != 0 || !Files.isRegularFile(azw3)) {
                    throw CalibreConversionException(
                        "Calibre ebook-convert failed (exit $exitCode) for ${epub.fileName}. ${log.toString().trim().takeLast(2000)}",
                    )
                }
                // Without these the Kindle shows a blank cover and wraps each page in reflowable-book margins.
                KindleDocType.markAsPersonalDocument(azw3)
                KindleDocType.markAsFixedLayout(azw3, model.widthPx, model.heightPx)
                azw3
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            process?.destroyForcibly()
            Files.deleteIfExists(azw3)
            throw cancelled
        } catch (error: CalibreConversionException) {
            Files.deleteIfExists(azw3)
            throw error
        } catch (error: Exception) {
            process?.destroyForcibly()
            Files.deleteIfExists(azw3)
            throw CalibreConversionException("Could not run Calibre ebook-convert: ${error.message}", error)
        }
    }

    private fun findCommand(): Command? {
        val pathEntries = (System.getenv("PATH") ?: "").split(System.getProperty("path.separator"))
            .filter { it.isNotBlank() }
        val candidates = buildList {
            pathEntries.forEach { add(Paths.get(it, "ebook-convert")) }
            add(Paths.get("/Applications/calibre.app/Contents/MacOS/ebook-convert"))
            add(Paths.get("/usr/bin/ebook-convert"))
            add(Paths.get("/opt/calibre/ebook-convert"))
            add(Paths.get(System.getProperty("user.home"), ".local", "bin", "ebook-convert"))
        }
        candidates.distinct().firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }?.let {
            return Command(listOf(it.toAbsolutePath().toString()), it.toAbsolutePath().toString())
        }

        val flatpak = pathEntries.asSequence().map { Paths.get(it, "flatpak") }
            .firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) } ?: return null
        val flatpakCommand = listOf(flatpak.toAbsolutePath().toString(), "run", "--command=ebook-convert", FLATPAK_ID)
        val probe = runCatching { runProcess(flatpakCommand + "--version", timeoutSeconds = 8) }.getOrNull()
            ?: return null
        if (probe.first != 0) return null
        return Command(flatpakCommand, "${flatpak.toAbsolutePath()} run $FLATPAK_ID")
    }

    private fun runVersion(command: Command): String {
        val result = runProcess(command.prefix + "--version", timeoutSeconds = 8)
        if (result.first != 0) return "version unavailable"
        return result.second.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: "version unavailable"
    }

    private fun runProcess(args: List<String>, timeoutSeconds: Long): Pair<Int, String> {
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        val output = CompletableFuture.supplyAsync { process.inputStream.bufferedReader().use { it.readText() } }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            output.cancel(true)
            throw IllegalStateException("Timed out running ${args.first()}")
        }
        return process.exitValue() to output.get(2, TimeUnit.SECONDS)
    }

    companion object {
        private const val FLATPAK_ID = "com.calibre_ebook.calibre"
    }
}

/**
 * Calibre output-profile mapping by Kindle family/resolution: 600×800 -> kindle;
 * 758×1024 -> kindle_pw; 1072×1448 -> kindle_pw3 (or the specific Voyage/Oasis
 * profiles); 1264×1680 -> kindle_pw3 or kindle_oasis; Scribe resolutions ->
 * kindle_scribe; color, DX, and unrecognized profiles -> tablet.
 */
object CalibreProfiles {
    fun profileFor(model: KindleModel): String = when {
        model.family.contains("Colorsoft", ignoreCase = true) -> "tablet"
        model.family.contains("Scribe", ignoreCase = true) -> "kindle_scribe"
        model.family.contains("Voyage", ignoreCase = true) -> "kindle_voyage"
        model.family.contains("Oasis", ignoreCase = true) -> "kindle_oasis"
        model.family.contains("Paperwhite", ignoreCase = true) && model.widthPx <= 758 -> "kindle_pw"
        model.widthPx <= 600 -> "kindle"
        model.widthPx == 758 -> "kindle_pw"
        model.widthPx == 1072 -> "kindle_pw3"
        model.widthPx in 1200..1300 && model.heightPx in 1600..1700 -> "kindle_pw3"
        model.widthPx >= 1800 -> "kindle_scribe"
        else -> "tablet"
    }
}
