package shiori.android.downloads

import android.util.AtomicFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import shiori.app.library.DownloadStatus
import shiori.core.Chapter
import shiori.core.Manga
import shiori.engine.EngineError
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * What is left to save, so it goes on after the process dies or the phone restarts. Finished and
 * cancelled entries are left out: the file is a to-do list, not a history.
 */
internal class QueueFile(file: File) {
    private val file = AtomicFile(file)

    /** Empty when there is no readable file. */
    fun read(): List<QueueEntry> =
        try {
            json.decodeFromString<List<StoredEntry>>(file.readFully().decodeToString()).map { it.toEntry() }
                .filter { it.pending.isNotEmpty() || (!it.isActive && it.failed.isNotEmpty()) }
                .distinctBy { it.id }
        } catch (_: IOException) {
            emptyList()
        } catch (_: SerializationException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }

    /** Replaces the file in one step; on failure the old one stays. */
    fun write(entries: List<StoredEntry>) {
        val stream = try {
            file.startWrite()
        } catch (_: IOException) {
            return
        }
        try {
            stream.write(json.encodeToString(entries).encodeToByteArray())
            file.finishWrite(stream)
        } catch (_: IOException) {
            file.failWrite(stream)
        }
    }

    private companion object {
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
    // Added later: a file without them is read too.
    val saved: List<String> = emptyList(),
    val checkUrl: String? = null,
    val checkUserAgent: String? = null,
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
        )
    }

private fun StoredEntry.toEntry() = QueueEntry(
    id, manga.toManga(), pending.map { it.toChapter() }, total, done, failed.map { it.toChapter() },
    if (isFailed) DownloadStatus.FAILED else DownloadStatus.QUEUED, error,
    saved = saved.toSet(),
    browserCheck = if (checkUrl != null && checkUserAgent != null) EngineError.CloudflareChallenge(checkUrl, checkUserAgent) else null,
)

private fun Manga.toStored() = StoredManga(id, sourceId, title, author, description, coverUrl, url)
private fun StoredManga.toManga() = Manga(id, sourceId, title, author, description, coverUrl, url)
private fun Chapter.toStored() = StoredChapter(id, mangaId, number.toString(), name, scanlator, pageCount, uploadDate?.toEpochMilli())
private fun StoredChapter.toChapter() =
    Chapter(id, mangaId, number.toDouble(), name, scanlator, pageCount, uploadDate?.let(Instant::ofEpochMilli))
