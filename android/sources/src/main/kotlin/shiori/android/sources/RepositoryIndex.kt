// The index formats are Mihon's (Apache-2.0); see android/sourceapi/NOTICE.md.
package shiori.android.sources

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okio.Buffer
import okio.GzipSource
import okio.buffer
import shiori.engine.EngineError
import shiori.engine.EngineException

/** How adult an extension's sites are, as its repository or its manifest says. */
enum class ContentWarning { SAFE, MIXED, NSFW }

/** One extension a repository offers. */
internal data class CatalogEntry(
    val packageName: String,
    val name: String,
    val apkUrl: String,
    val iconUrl: String?,
    val libVersion: String,
    val versionCode: Long,
    val versionName: String,
    val language: String,
    val contentWarning: ContentWarning,
)

/** What a repository says about itself. [signingKey] is null when it names no usable SHA-256 fingerprint. */
internal data class RepositoryInfo(
    val indexUrl: String,
    val name: String,
    val signingKey: String?,
    val isLegacy: Boolean,
    val extensionListUrl: String? = null,
)

/** Reads every index format current repositories use: index.pb, index.json, repo.json and index.min.json. */
internal object RepositoryIndex {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }
    private val fingerprint = Regex("[0-9a-f]{64}")
    private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    sealed interface Document {
        /** `index.min.json`: a bare list whose description is in the `repo.json` next to it. */
        data object LegacyList : Document

        /** `repo.json`; [indexV2] points to the current format when the repository has moved on. */
        data class LegacyRepository(val info: (indexUrl: String) -> RepositoryInfo, val indexV2: String?) : Document

        data class Store(val info: (indexUrl: String) -> RepositoryInfo) : Document
    }

    fun parse(raw: ByteArray): Document = reading {
        val bytes = unzipped(raw)
        when (bytes.firstOrNull { !it.isBlank() }) {
            '['.code.toByte() -> Document.LegacyList
            '{'.code.toByte() -> {
                val text = jsonText(bytes)
                val legacy = runCatching { json.decodeFromString<LegacyRepositoryDto>(text) }.getOrNull()
                if (legacy != null) {
                    Document.LegacyRepository(
                        { RepositoryInfo(it, name(legacy.meta.name, it), fingerprintOrNull(legacy.meta.signingKeyFingerprint), true) },
                        legacy.indexV2,
                    )
                } else {
                    store(json.decodeFromString<StoreDto>(text))
                }
            }
            null -> fail(EngineError.Other("The repository is empty."))
            else -> store(ProtoBuf.decodeFromByteArray<StoreDto>(counted(bytes, isSeparateList = false)))
        }
    }

    /** The extensions in a current-format index, or in the separate list it points to. */
    fun extensions(raw: ByteArray, isSeparateList: Boolean): List<CatalogEntry> = reading {
        val bytes = unzipped(raw)
        val isJson = bytes.firstOrNull { !it.isBlank() } == '{'.code.toByte()
        val list = when {
            isSeparateList && isJson -> json.decodeFromString<ExtensionListDto>(jsonText(bytes))
            isSeparateList -> ProtoBuf.decodeFromByteArray<ExtensionListDto>(counted(bytes, isSeparateList = true))
            isJson -> json.decodeFromString<StoreDto>(jsonText(bytes)).extensionList
            else -> ProtoBuf.decodeFromByteArray<StoreDto>(counted(bytes, isSeparateList = false)).extensionList
        }
        val extensions = list?.extensions.orEmpty()
        if (extensions.size > MAX_ENTRIES) tooLarge()
        extensions.mapNotNull { it.toEntry() }
    }

    /** The extensions in an `index.min.json`; [baseUrl] is the directory it is in. */
    fun legacyExtensions(raw: ByteArray, baseUrl: String): List<CatalogEntry> = reading {
        val extensions = json.decodeFromString<List<LegacyExtensionDto>>(jsonText(unzipped(raw)))
        if (extensions.size > MAX_ENTRIES) tooLarge()
        extensions.mapNotNull { it.toEntry(baseUrl) }
    }

    fun fingerprintOrNull(text: String?): String? = text?.trim()?.lowercase()?.replace(":", "")?.takeIf(fingerprint::matches)

    fun isPackageName(text: String) = text.length <= 200 && packageName.matches(text)

    private fun store(dto: StoreDto) = Document.Store {
        RepositoryInfo(it, name(dto.name, it), fingerprintOrNull(dto.signingKey), false, dto.extensionListUrl?.ifBlank { null })
    }

    private fun ExtensionDto.toEntry(): CatalogEntry? {
        if (!isPackageName(packageName)) return null
        val languages = sources.map { it.language }.distinct()
        return CatalogEntry(
            packageName, cleanName(name).ifEmpty { packageName }, resources.apkUrl, iconUrl(resources.iconUrl),
            cleanName(extensionLib, MAX_WORD), versionCode, cleanName(versionName, MAX_WORD),
            languages.singleOrNull()?.let { cleanName(it, MAX_WORD) } ?: "all",
            when (contentWarning) {
                WarningDto.MIXED -> ContentWarning.MIXED
                WarningDto.NSFW -> ContentWarning.NSFW
                else -> ContentWarning.SAFE
            },
        )
    }

    private fun LegacyExtensionDto.toEntry(baseUrl: String): CatalogEntry? {
        // The file name becomes part of an address, so it must not be able to leave the apk directory.
        if (!isPackageName(pkg) || '/' in apk || '\\' in apk || '?' in apk || '#' in apk || '%' in apk) return null
        return CatalogEntry(
            pkg, cleanName(name.substringAfter("Tachiyomi: ")).ifEmpty { pkg }, "$baseUrl/apk/$apk", iconUrl("$baseUrl/icon/$pkg.png"),
            cleanName(version.substringBeforeLast('.'), MAX_WORD), code, cleanName(version, MAX_WORD), cleanName(lang, MAX_WORD),
            if (nsfw == 1) ContentWarning.NSFW else ContentWarning.SAFE,
        )
    }

    private fun name(text: String, indexUrl: String) =
        cleanName(text).ifEmpty { indexUrl.toHttpUrlOrNull()?.host?.let(::cleanName).orEmpty().ifEmpty { "Unnamed" } }

    private fun iconUrl(text: String) = text.takeIf { it.isNotBlank() && it.length <= HttpsFetcher.MAX_URL }

    private fun unzipped(raw: ByteArray): ByteArray {
        if (raw.size > MAX_INDEX_BYTES) tooLarge()
        val isGzip = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        if (!isGzip) return raw
        val out = Buffer()
        GzipSource(Buffer().write(raw)).buffer().use { source ->
            while (source.read(out, 64 * 1024) != -1L) {
                if (out.size > MAX_INDEX_BYTES) tooLarge()
            }
        }
        return out.readByteArray()
    }

    /** Every object becomes one in memory, and takes a brace. */
    private fun jsonText(bytes: ByteArray): String {
        if (bytes.count { it == '{'.code.toByte() } > MAX_OBJECTS) tooLarge()
        return bytes.decodeToString()
    }

    /** Counts the extensions and sources without reading them: two bytes can be a source, which is far more in memory. */
    private fun counted(bytes: ByteArray, isSeparateList: Boolean): ByteArray {
        var objects = 0
        fun count() {
            if (++objects > MAX_OBJECTS) tooLarge()
        }
        fun list(start: Int, end: Int) = forEachMessage(bytes, start, end) { field, from, to ->
            if (field == 1) {
                count()
                forEachMessage(bytes, from, to) { inner, _, _ -> if (inner == 8) count() }
            }
        }
        if (isSeparateList) {
            list(0, bytes.size)
        } else {
            forEachMessage(bytes, 0, bytes.size) { field, from, to -> if (field == 101) list(from, to) }
        }
        return bytes
    }

    /** Calls [block] for the content of every text, byte string and message between [start] and [end]. */
    private fun forEachMessage(bytes: ByteArray, start: Int, end: Int, block: (field: Int, from: Int, to: Int) -> Unit) {
        var at = start
        fun varint(): Long {
            var value = 0L
            for (shift in 0..63 step 7) {
                require(at < end)
                val byte = bytes[at++].toInt()
                value = value or ((byte and 0x7f).toLong() shl shift)
                if (byte >= 0) return value
            }
            throw IllegalArgumentException("Not a number")
        }
        while (at < end) {
            val tag = varint().toInt()
            when (tag and 7) {
                0 -> varint()
                1 -> at += 8
                2 -> {
                    val size = varint()
                    require(size in 0..(end - at).toLong())
                    val from = at
                    at += size.toInt()
                    block(tag ushr 3, from, at)
                }
                5 -> at += 4
                else -> throw IllegalArgumentException("Not protobuf")
            }
        }
    }

    private fun tooLarge(): Nothing = fail(EngineError.Other("The repository is too large."))

    private fun Byte.isBlank() = this in byteArrayOf(0x20, 0x0a, 0x0d, 0x09)

    internal inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: EngineException) {
        throw e
    } catch (e: VirtualMachineError) { // Out of memory, or nested too deeply.
        fail(EngineError.Other("The repository is too large."), e)
    } catch (e: Exception) {
        fail(EngineError.Other("This is not a repository this app can read."), e)
    }

    // Keiyoushi on 2026-12-03: 0.9 MB as protobuf, 1.8 MB as JSON, 1,727 extensions, 2,835 sources, 6,292 braces.
    const val MAX_INDEX_BYTES = 8L * 1024 * 1024
    private const val MAX_ENTRIES = 10_000
    private const val MAX_OBJECTS = 50_000

    /** For a version or a language. */
    const val MAX_WORD = 30

    @Serializable
    private class StoreDto(
        @ProtoNumber(1) val name: String,
        @ProtoNumber(3) val signingKey: String? = null,
        @ProtoNumber(101) val extensionList: ExtensionListDto? = null,
        @ProtoNumber(102) val extensionListUrl: String? = null,
    )

    @Serializable
    private class ExtensionListDto(@ProtoNumber(1) val extensions: List<ExtensionDto> = emptyList())

    @Serializable
    private class ExtensionDto(
        @ProtoNumber(1) val name: String,
        @ProtoNumber(2) val packageName: String,
        @ProtoNumber(3) val resources: ResourcesDto,
        @ProtoNumber(4) val extensionLib: String,
        @ProtoNumber(5) val versionCode: Long,
        @ProtoNumber(6) val versionName: String,
        @ProtoNumber(7) val contentWarning: WarningDto = WarningDto.UNSPECIFIED,
        @ProtoNumber(8) val sources: List<SourceDto> = emptyList(),
    )

    @Serializable
    private class ResourcesDto(@ProtoNumber(1) val apkUrl: String, @ProtoNumber(2) val iconUrl: String = "")

    @Serializable
    private class SourceDto(@ProtoNumber(3) val language: String = "")

    @Serializable
    private enum class WarningDto {
        @ProtoNumber(0) @JsonNames("CONTENT_WARNING_UNSPECIFIED") UNSPECIFIED,
        @ProtoNumber(1) @JsonNames("CONTENT_WARNING_SAFE") SAFE,
        @ProtoNumber(2) @JsonNames("CONTENT_WARNING_MIXED") MIXED,
        @ProtoNumber(3) @JsonNames("CONTENT_WARNING_NSFW") NSFW,
    }

    @Serializable
    private class LegacyRepositoryDto(@SerialName("index_v2") val indexV2: String? = null, val meta: LegacyMetaDto)

    @Serializable
    private class LegacyMetaDto(val name: String, val signingKeyFingerprint: String? = null)

    @Serializable
    private class LegacyExtensionDto(
        val name: String,
        val pkg: String,
        val apk: String,
        val lang: String,
        val code: Long,
        val version: String,
        val nsfw: Int = 0,
    )
}
