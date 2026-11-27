package shiori.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import shiori.core.ExportRoute
import shiori.core.KindlePresets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal fun defaultOutputDirectory(): Path = Path.of(System.getProperty("user.home"), "Downloads", "Shiori")

internal fun defaultDownloadsDirectory(): Path = Path.of(System.getProperty("user.home"), "Documents", "Shiori")

internal data class WorkbenchSettings(
    val lastKindleModelId: String = KindlePresets.default.id,
    val lastRoute: ExportRoute = ExportRoute.SEND_TO_KINDLE,
    val chaptersPerFile: Int = 10,
    val outputDirectory: String = defaultOutputDirectory().toString(),
    val cropPageMargins: Boolean = true,
    val readerTwoPages: Boolean = false,
    val readerRightToLeft: Boolean = true,
    val readerOwnWindow: Boolean = false,
    val keepChaptersAfterExport: Boolean = true,
)

internal class WorkbenchSettingsStore(
    private val path: Path = settingsPath(),
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): WorkbenchSettings {
        if (!Files.isRegularFile(path)) return WorkbenchSettings()
        return runCatching {
            val fields = json.parseToJsonElement(Files.readString(path)).jsonObject
            WorkbenchSettings(
                lastKindleModelId = fields.string("lastKindleModelId")
                    ?.takeIf { modelId -> KindlePresets.all.any { it.id == modelId } }
                    ?: KindlePresets.default.id,
                lastRoute = fields.string("lastRoute")?.let { runCatching { ExportRoute.valueOf(it) }.getOrNull() }
                    ?: ExportRoute.SEND_TO_KINDLE,
                chaptersPerFile = fields.int("chaptersPerFile")?.coerceAtLeast(1) ?: 10,
                outputDirectory = fields.string("outputDirectory")?.takeIf(String::isNotBlank)
                    ?: defaultOutputDirectory().toString(),
                cropPageMargins = fields.bool("cropPageMargins") ?: true,
                readerTwoPages = fields.bool("readerTwoPages") ?: false,
                readerRightToLeft = fields.bool("readerRightToLeft") ?: true,
                readerOwnWindow = fields.bool("readerOwnWindow") ?: false,
                keepChaptersAfterExport = fields.bool("keepChaptersAfterExport") ?: true,
            )
        }.getOrDefault(WorkbenchSettings())
    }

    fun save(settings: WorkbenchSettings) {
        val content = buildJsonObject {
            put("lastKindleModelId", JsonPrimitive(settings.lastKindleModelId))
            put("lastRoute", JsonPrimitive(settings.lastRoute.name))
            put("chaptersPerFile", JsonPrimitive(settings.chaptersPerFile.coerceAtLeast(1)))
            put("outputDirectory", JsonPrimitive(settings.outputDirectory))
            put("cropPageMargins", JsonPrimitive(settings.cropPageMargins))
            put("readerTwoPages", JsonPrimitive(settings.readerTwoPages))
            put("readerRightToLeft", JsonPrimitive(settings.readerRightToLeft))
            put("readerOwnWindow", JsonPrimitive(settings.readerOwnWindow))
            put("keepChaptersAfterExport", JsonPrimitive(settings.keepChaptersAfterExport))
        }
        runCatching {
            Files.createDirectories(path.toAbsolutePath().parent)
            val temporary = Files.createTempFile(path.toAbsolutePath().parent, ".settings-", ".json")
            try {
                Files.writeString(temporary, json.encodeToString(JsonObject.serializer(), content))
                try {
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

    companion object {
        fun settingsPath(
            dataDirectoryOverride: String? = System.getenv("SHIORI_DATA_DIR"),
            osName: String = System.getProperty("os.name", ""),
            homeDirectory: String = System.getProperty("user.home"),
            xdgConfigHome: String? = System.getenv("XDG_CONFIG_HOME"),
        ): Path {
            dataDirectoryOverride?.takeIf(String::isNotBlank)?.let { override ->
                return Path.of(override).resolve("settings.json").toAbsolutePath().normalize()
            }
            val home = Path.of(homeDirectory)
            val os = osName.lowercase()
            val directory = if (os.contains("mac") || os.contains("darwin")) {
                home.resolve("Library").resolve("Application Support").resolve("Shiori")
            } else {
                (xdgConfigHome?.takeIf(String::isNotBlank)?.let(Path::of)?.takeIf(Path::isAbsolute) ?: home.resolve(".config"))
                    .resolve("shiori")
            }
            return directory.resolve("settings.json")
        }

    }
}
