// The index formats are Mihon's (Apache-2.0); see android/sourceapi/NOTICE.md.
package shiori.android.sources

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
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
                val text = bytes.decodeToString()
                val legacy = runCatching { json.decodeFromString<LegacyRepositoryDto>(text) }.getOrNull()
                if (legacy != null) {
                    Document.LegacyRepository(
                        { RepositoryInfo(it, legacy.meta.name, fingerprintOrNull(legacy.meta.signingKeyFingerprint), true) },
                        legacy.indexV2,
                    )
                } else {
                    store(json.decodeFromString<StoreDto>(text))
                }
            }
            null -> fail(EngineError.Other("The repository is empty."))
            else -> store(ProtoBuf.decodeFromByteArray<StoreDto>(bytes))
        }
    }

    /** The extensions in a current-format index, or in the separate list it points to. */
    fun extensions(raw: ByteArray, isSeparateList: Boolean): List<CatalogEntry> = reading {
        val bytes = unzipped(raw)
        val isJson = bytes.firstOrNull { !it.isBlank() } == '{'.code.toByte()
        val list = when {
            isSeparateList && isJson -> json.decodeFromString<ExtensionListDto>(bytes.decodeToString())
            isSeparateList -> ProtoBuf.decodeFromByteArray<ExtensionListDto>(bytes)
            isJson -> json.decodeFromString<StoreDto>(bytes.decodeToString()).extensionList
            else -> ProtoBuf.decodeFromByteArray<StoreDto>(bytes).extensionList
        }
        list?.extensions.orEmpty().mapNotNull { it.toEntry() }
    }

    /** The extensions in an `index.min.json`; [baseUrl] is the directory it is in. */
    fun legacyExtensions(raw: ByteArray, baseUrl: String): List<CatalogEntry> = reading {
        json.decodeFromString<List<LegacyExtensionDto>>(unzipped(raw).decodeToString()).mapNotNull { it.toEntry(baseUrl) }
    }

    fun fingerprintOrNull(text: String?): String? = text?.trim()?.lowercase()?.replace(":", "")?.takeIf(fingerprint::matches)

    fun isPackageName(text: String) = text.length <= 200 && packageName.matches(text)

    private fun store(dto: StoreDto) = Document.Store {
        RepositoryInfo(it, dto.name, fingerprintOrNull(dto.signingKey), false, dto.extensionListUrl?.ifBlank { null })
    }

    private fun ExtensionDto.toEntry(): CatalogEntry? {
        if (!isPackageName(packageName)) return null
        val languages = sources.map { it.language }.distinct()
        return CatalogEntry(
            packageName, name, resources.apkUrl, resources.iconUrl.ifBlank { null }, extensionLib, versionCode,
            versionName, languages.singleOrNull() ?: "all",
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
            pkg, name.substringAfter("Tachiyomi: "), "$baseUrl/apk/$apk", "$baseUrl/icon/$pkg.png",
            version.substringBeforeLast('.'), code, version, lang,
            if (nsfw == 1) ContentWarning.NSFW else ContentWarning.SAFE,
        )
    }

    private fun unzipped(raw: ByteArray): ByteArray {
        val isGzip = raw.size > 2 && raw[0] == 0x1f.toByte() && raw[1] == 0x8b.toByte()
        if (!isGzip) return raw
        val out = Buffer()
        GzipSource(Buffer().write(raw)).buffer().use { source ->
            while (source.read(out, 64 * 1024) != -1L) {
                if (out.size > MAX_INDEX_BYTES) fail(EngineError.Other("The repository is too large."))
            }
        }
        return out.readByteArray()
    }

    private fun Byte.isBlank() = this in byteArrayOf(0x20, 0x0a, 0x0d, 0x09)

    private inline fun <T> reading(block: () -> T): T = try {
        block()
    } catch (e: EngineException) {
        throw e
    } catch (e: Exception) {
        fail(EngineError.Other("This is not a repository this app can read."), e)
    }

    const val MAX_INDEX_BYTES = 32L * 1024 * 1024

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
