package shiori.android.catalog

import kotlinx.serialization.Serializable
import shiori.android.design.parts.CoverSource
import shiori.app.library.SavedManga
import shiori.core.Manga

/**
 * A manga as navigation carries it: enough to draw the title and cover before anything loads, and
 * to find the manga again after process death. It becomes part of the saved state, so it leaves
 * out the description.
 */
@Serializable
data class MangaRef(
    val id: String,
    val sourceId: String,
    val title: String,
    val url: String,
    val author: String? = null,
    val coverUrl: String? = null,
) {
    fun toManga(): Manga = Manga(id = id, sourceId = sourceId, title = title, author = author, coverUrl = coverUrl, url = url)
}

fun Manga.toRef(): MangaRef = MangaRef(
    id, sourceId, title.start(500), url, author?.start(200),
    coverUrl?.takeIf { it.length <= 2_000 && (it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)) },
)

private fun String.start(length: Int): String =
    if (this.length <= length) this else take(length).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it }

/** For [shiori.android.design.parts.Cover]: the saved cover when there is one. */
fun Manga.coverSource(saved: SavedManga? = null): CoverSource =
    CoverSource(title, file = saved?.coverPath?.toString(), remote = takeIf { !coverUrl.isNullOrBlank() })
