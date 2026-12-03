package shiori.android.sources

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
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

/** The user confirmed this signing certificate; one record for each. The rest is what they were shown. */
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
    /** Rebuilt from the file itself after the state was lost; nothing is known about its repository. */
    val recovered: Boolean = false,
) {
    val fileName get() = "$packageName-${sha256.take(16)}.apk"
}

@Serializable
internal data class SourcesState(
    val repositories: List<RepositoryRecord> = emptyList(),
    val trust: List<TrustRecord> = emptyList(),
    val installs: Map<String, InstallRecord> = emptyMap(),
    /** The key each package was last installed or confirmed with; outlives uninstalling and revoking. See Trust.kt. */
    val signers: Map<String, String> = emptyMap(),
)

/**
 * Repositories, trust and installs in one small file, replaced atomically. Content that makes no sense is set aside and
 * trusts nothing; a file that cannot be read is left alone, and then nothing can be changed.
 */
internal class SourcesStore(private val file: File, private val write: (File, ByteArray) -> Unit = ::writeThrough) {
    private val json = Json { ignoreUnknownKeys = true }

    /** The file is there but could not be read. It may be fine the next time, so it is never replaced. */
    var isUnreadable = false
        private set

    /** There was no usable file, so installed extensions may exist that this does not know. */
    var isFresh = false
        private set

    private val mutable = MutableStateFlow(read())
    val state: StateFlow<SourcesState> get() = mutable

    /** @throws IOException when it cannot be saved; then nothing has changed. */
    @Synchronized
    fun update(change: (SourcesState) -> SourcesState) {
        if (isUnreadable) throw IOException("The state could not be read")
        val next = change(mutable.value)
        if (next == mutable.value) return
        file.parentFile?.mkdirs()
        val temporary = File(file.path + ".tmp")
        try {
            write(temporary, json.encodeToString(next).encodeToByteArray())
            Files.move(temporary.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (e: IOException) {
            temporary.delete()
            throw e
        }
        mutable.value = next
    }

    private fun read(): SourcesState {
        if (!file.exists()) {
            isFresh = true
            return SourcesState()
        }
        return try {
            json.decodeFromString<SourcesState>(file.readText()).withCleanNames().withKnownSigners()
        } catch (_: IOException) {
            isUnreadable = true
            SourcesState()
        } catch (_: IllegalArgumentException) { // Includes SerializationException.
            try {
                Files.move(file.toPath(), File(file.path + ".unreadable").toPath(), REPLACE_EXISTING)
                isFresh = true
            } catch (_: IOException) {
                isUnreadable = true
            }
            SourcesState()
        }
    }

    /** Earlier versions kept names as they came. */
    private fun SourcesState.withCleanNames() = copy(
        repositories = repositories.map { it.copy(name = cleanName(it.name)) },
        trust = trust.map { it.copy(extensionName = cleanName(it.extensionName), repositoryName = cleanName(it.repositoryName)) },
        installs = installs.mapValues { (_, it) -> it.copy(name = cleanName(it.name), versionName = cleanName(it.versionName)) },
    )

    private companion object {
        fun writeThrough(file: File, bytes: ByteArray) = FileOutputStream(file).use {
            it.write(bytes)
            it.fd.sync()
        }
    }
}
