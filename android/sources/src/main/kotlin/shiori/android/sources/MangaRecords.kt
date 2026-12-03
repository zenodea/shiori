package shiori.android.sources

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.security.MessageDigest

/**
 * The title and the source's own notes for opened manga, which some extensions need back after a restart and an id
 * cannot hold. Bounded, private to the app, and not a reading history: no chapter, page or time is kept.
 */
internal class MangaRecords(private val directory: File) {
    @Serializable
    data class Record(val title: String, val memo: JsonObject = JsonObject(emptyMap()))

    fun get(mangaId: String): Record? = runCatching {
        Json.decodeFromString<Record>(file(mangaId).readText())
    }.getOrNull()

    /** Losing a record only costs a title, so a failed write is not an error. */
    fun put(mangaId: String, record: Record) {
        runCatching {
            if (get(mangaId) == record) return
            directory.mkdirs()
            file(mangaId).writeText(Json.encodeToString(record))
            directory.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(LIMIT).forEach { it.delete() }
        }
    }

    private fun file(mangaId: String) = File(
        directory,
        MessageDigest.getInstance("SHA-256").digest(mangaId.encodeToByteArray()).joinToString("") { "%02x".format(it) },
    )

    private companion object {
        const val LIMIT = 500
    }
}
