package shiori.android.sources

import kotlinx.serialization.json.Json
import shiori.engine.EngineError
import java.util.Base64

/**
 * Ids hold everything needed to ask the source again, so they stay valid after a restart, an update or a reinstall:
 * nothing has to be looked up in a database. They are opaque to callers and safe in file names apart from length.
 */
internal object Ids {
    data class MangaId(val sourceId: Long, val url: String)
    data class ChapterId(val manga: MangaId, val url: String)
    data class PageToken(val chapter: ChapterId, val index: Int, val url: String, val imageUrl: String?)

    fun manga(id: MangaId) = encode("m", id.sourceId.toString(), id.url)

    fun manga(text: String): MangaId = decode("m", text, 2).let { (source, url) ->
        MangaId(source!!.toLongOrNull() ?: unknown(), url ?: unknown())
    }

    fun chapter(id: ChapterId) = encode("c", id.manga.sourceId.toString(), id.manga.url, id.url)

    fun chapter(text: String): ChapterId = decode("c", text, 3).let { (source, manga, url) ->
        ChapterId(MangaId(source?.toLongOrNull() ?: unknown(), manga ?: unknown()), url ?: unknown())
    }

    fun page(token: PageToken) = encode(
        "p",
        token.chapter.manga.sourceId.toString(),
        token.chapter.manga.url,
        token.chapter.url,
        token.index.toString(),
        token.url,
        token.imageUrl,
    )

    fun page(text: String): PageToken {
        val p = decode("p", text, 6)
        return PageToken(
            ChapterId(MangaId(p[0]?.toLongOrNull() ?: unknown(), p[1] ?: unknown()), p[2] ?: unknown()),
            p[3]?.toIntOrNull() ?: unknown(),
            p[4] ?: unknown(),
            p[5],
        )
    }

    private fun encode(prefix: String, vararg parts: String?): String =
        prefix + "." + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(Json.encodeToString(parts.toList()).encodeToByteArray())

    private fun decode(prefix: String, text: String, count: Int): List<String?> {
        val parts = runCatching {
            require(text.startsWith("$prefix."))
            val json = Base64.getUrlDecoder().decode(text.substring(prefix.length + 1)).decodeToString()
            Json.decodeFromString<List<String?>>(json)
        }.getOrElse { unknown() }
        return if (parts.size == count) parts else unknown()
    }

    private fun unknown(): Nothing = fail(EngineError.Other("This manga or chapter is no longer known."))
}
