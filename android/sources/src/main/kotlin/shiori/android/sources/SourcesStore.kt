package shiori.android.sources

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

@Serializable
internal data class RepositoryRecord(
    val indexUrl: String,
    val name: String,
    val signingKey: String? = null,
    val isLegacy: Boolean = false,
    val extensionListUrl: String? = null,
)

/** The user confirmed this signing certificate. [packageName] and the repository are what they were shown. */
@Serializable
internal data class TrustRecord(
    val fingerprint: String,
    val packageName: String,
    val extensionName: String,
    val repositoryIndexUrl: String,
    val repositoryName: String,
)

/** An installed file, pinned to its exact content and signer. */
@Serializable
internal data class InstallRecord(
    val packageName: String,
    val name: String,
    val language: String,
    val versionCode: Long,
    val versionName: String,
    val isNsfw: Boolean,
    val sha256: String,
    val fingerprint: String,
    val repositoryIndexUrl: String,
    val iconUrl: String? = null,
    /** Sources of an earlier install win when two extensions claim the same source id. */
    val installedAt: Long,
) {
    val fileName get() = "$packageName-${sha256.take(16)}.apk"
}

@Serializable
internal data class SourcesState(
    val repositories: List<RepositoryRecord> = emptyList(),
    val trust: List<TrustRecord> = emptyList(),
    val installs: Map<String, InstallRecord> = emptyMap(),
)

/** Repositories, trust and installs in one small file, replaced atomically. An unreadable file trusts nothing. */
internal class SourcesStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutable = MutableStateFlow(read())
    val state: StateFlow<SourcesState> get() = mutable

    @Synchronized
    fun update(change: (SourcesState) -> SourcesState) {
        val next = change(mutable.value)
        if (next == mutable.value) return
        file.parentFile?.mkdirs()
        val temporary = File(file.path + ".tmp")
        FileOutputStream(temporary).use {
            it.write(json.encodeToString(next).encodeToByteArray())
            it.fd.sync()
        }
        Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        mutable.value = next
    }

    private fun read(): SourcesState {
        if (!file.isFile) return SourcesState()
        return try {
            json.decodeFromString(file.readText())
        } catch (_: Exception) {
            file.renameTo(File(file.path + ".unreadable"))
            SourcesState()
        }
    }
}
