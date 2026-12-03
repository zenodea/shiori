package shiori.android.downloads

import android.util.AtomicFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import shiori.app.library.DownloadStatus
import shiori.core.Chapter
import shiori.core.Manga
import shiori.engine.EngineError
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant

/**
 * What is left to save, so it goes on after the process dies or the phone restarts. Finished and
 * cancelled entries are left out: the file is a to-do list, not a history.
 */
internal class QueueFile(private val path: File) {
    private val file = AtomicFile(path)

    /** What can be read. A file with anything else in it is kept aside, because [write] replaces it. */
    fun read(): List<QueueEntry> {
        val stored = try {
            (json.parseToJsonElement(file.readFully().decodeToString()) as? JsonArray)?.map { element ->
                try {
                    json.decodeFromJsonElement<StoredEntry>(element).toEntry()
                } catch (_: IllegalArgumentException) { // SerializationException is one.
                    null
                }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (stored == null || null in stored) keepAside()
        return stored.orEmpty().filterNotNull()
            .filter { it.pending.isNotEmpty() || (!it.isActive && it.failed.isNotEmpty()) }
            .distinctBy { it.id }
    }

    private fun keepAside() {
        path.renameTo(File("$path.bad"))
    }

    /** Writes whatever [entries] gives, again when that failed: what was cancelled must not come back in the next process. */
    suspend fun keep(entries: Flow<List<StoredEntry>>) = entries.distinctUntilChanged().collectLatest { latest ->
        while (!write(latest)) delay(WRITE_AGAIN_MS)
    }

    /** Replaces the file in one step; on failure the old one stays, and this is false. */
    fun write(entries: List<StoredEntry>): Boolean {
        var stream: FileOutputStream? = null
        return try {
            stream = file.startWrite()
            stream.write(json.encodeToString(entries).encodeToByteArray())
            stream.flush()
            stream.fd.sync()
            file.finishWrite(stream)
            true
        } catch (_: IOException) {
            file.failWrite(stream)
            false
        }
    }

    private companion object {
        const val WRITE_AGAIN_MS = 30_000L
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
internal data class StoredEntry(
    val id: String,
    val manga: StoredManga,
    val pending: List<StoredChapter>,
    val failed: List<StoredChapter>,
    val total: Int,
    val done: Int,
    /** Set when the entry failed and waits for a retry. */
    val isFailed: Boolean,
    val error: String?,
    // Fields added later need a default, so older files stay readable.
    val saved: List<String> = emptyList(),
    val checkUrl: String? = null,
    val checkUserAgent: String? = null,
    val spaceNeeded: Long = 0,
    val coverRefused: Boolean = false,
)

@Serializable
internal data class StoredManga(
    val id: String,
    val sourceId: String,
    val title: String,
    val author: String?,
    val description: String?,
    val coverUrl: String?,
    val url: String,
)

@Serializable
internal data class StoredChapter(
    val id: String,
    val mangaId: String,
    /** As text: sources may use NaN, which JSON has no number for. */
    val number: String,
    val name: String,
    val scanlator: String?,
    val pageCount: Int?,
    val uploadDate: Long?,
)

internal fun List<QueueEntry>.toStored(): List<StoredEntry> =
    filter { it.isActive || it.status == DownloadStatus.FAILED }.map { entry ->
        StoredEntry(
            entry.id, entry.manga.toStored(), entry.pending.map { it.toStored() }, entry.failed.map { it.toStored() },
            entry.total, entry.done, entry.status == DownloadStatus.FAILED, entry.error,
            entry.saved.toList(), entry.browserCheck?.url, entry.browserCheck?.userAgent,
            entry.spaceNeeded, entry.coverRefused,
        )
    }

private fun StoredEntry.toEntry() = QueueEntry(
    id, manga.toManga(), pending.map { it.toChapter() }, total, done, failed.map { it.toChapter() },
    if (isFailed) DownloadStatus.FAILED else DownloadStatus.QUEUED, error,
    saved = saved.toSet(),
    browserCheck = if (checkUrl != null && checkUserAgent != null) EngineError.CloudflareChallenge(checkUrl, checkUserAgent) else null,
    spaceNeeded = spaceNeeded, coverRefused = coverRefused,
)

private fun Manga.toStored() = StoredManga(id, sourceId, title, author, description, coverUrl, url)
private fun StoredManga.toManga() = Manga(id, sourceId, title, author, description, coverUrl, url)
private fun Chapter.toStored() = StoredChapter(id, mangaId, number.toString(), name, scanlator, pageCount, uploadDate?.toEpochMilli())
private fun StoredChapter.toChapter() =
    Chapter(id, mangaId, number.toDouble(), name, scanlator, pageCount, uploadDate?.let(Instant::ofEpochMilli))
