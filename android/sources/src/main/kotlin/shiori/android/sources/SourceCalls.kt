package shiori.android.sources

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Response
import okio.Buffer
import shiori.android.sources.ChapterSanitizer.sanitize
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError
import shiori.engine.SourcePage
import java.time.Instant
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import eu.kanade.tachiyomi.source.model.Page as SourceApiPage

/** Talks to one source at a time and turns its answers into Shiori's models. Callers run this under a timeout. */
internal class SourceCalls(private val records: MangaRecords) {
    private val manga = lru<String, SManga>(2_000)
    private val chapters = lru<String, SChapter>(10_000)
    private val updates = ConcurrentHashMap<String, Mutex>()

    /**
     * One at a time for one manga: extensions may refuse anything else ("getMangaUpdate must not be called concurrently
     * for same manga"), and the manga screen, the counts in Browse and downloads all ask on their own.
     */
    private suspend fun update(source: Source, mangaId: String, known: SManga, details: Boolean, chapters: Boolean): SMangaUpdate =
        updates.getOrPut(mangaId) { Mutex() }.withLock {
            source.getMangaUpdate(known.copy(), emptyList(), fetchDetails = details, fetchChapters = chapters)
        }

    fun page(source: Source, page: MangasPage): SourcePage<Manga> = SourcePage(
        page.mangas.distinctBy { it.url }.map { found ->
            val id = Ids.manga(Ids.MangaId(source.id, found.url))
            manga[id] = found
            found.toManga(source, id)
        },
        page.hasNextPage,
    )

    suspend fun details(source: Source, mangaId: String): Manga {
        val known = known(mangaId)
        val fresh = update(source, mangaId, known, details = true, chapters = false).manga
        return remember(mangaId, known, fresh).toManga(source, mangaId)
    }

    suspend fun chapters(source: Source, mangaId: String): List<Chapter> {
        val known = known(mangaId)
        val update = update(source, mangaId, known, details = known.title.isEmpty(), chapters = true)
        val current = remember(mangaId, known, update.manga)
        val found = update.chapters.distinctBy { it.url }
        found.forEach { chapter ->
            @Suppress("DEPRECATION")
            (source as? HttpSource)?.prepareNewChapter(chapter, current)
        }
        val plain = found.map { chapter ->
            val id = Ids.chapter(Ids.ChapterId(Ids.manga(mangaId), chapter.url))
            chapters[id] = chapter
            Chapter(
                id = id,
                mangaId = mangaId,
                // Via text: 10.1f is 10.1 to a reader, not 10.100000381.
                number = chapter.chapter_number.toString().toDouble(),
                name = chapter.name.sanitize(current.title).ifEmpty { chapter.name.trim() },
                scanlator = chapter.scanlator?.trim()?.ifEmpty { null },
                uploadDate = chapter.date_upload.takeIf { it > 0 }?.let(Instant::ofEpochMilli),
            )
        }
        val numbers = ChapterRecognition.parseChapterNumbers(current.title, plain)
        return plain.zip(numbers) { chapter, number ->
            chapter.copy(number = number.chapter?.let(ChapterRecognition::toDouble) ?: -1.0)
        }
    }

    suspend fun pages(source: Source, chapterId: String): List<Page> {
        val id = Ids.chapter(chapterId)
        // After a restart only the id is left. Some sources need more than the address, so list the chapters again.
        if (chapters[chapterId] == null) chapters(source, Ids.manga(id.manga))
        val chapter = chapters[chapterId] ?: SChapter.create().apply {
            url = id.url
            name = ""
        }
        val pages = source.getPageList(chapter)
        if (pages.isEmpty()) fail(EngineError.ExtensionFailed("The source returned no pages for this chapter."))
        return pages.mapIndexed { index, page ->
            Page(index, Ids.page(Ids.PageToken(id, index, page.url, page.imageUrl)))
        }
    }

    suspend fun image(source: Source, page: Page): ByteArray {
        val token = Ids.page(page.imageUrl)
        val http = source as? HttpSource ?: fail(EngineError.ExtensionFailed("This source has no page images."))
        val sourcePage = SourceApiPage(token.index, token.url, token.imageUrl)
        if (sourcePage.imageUrl.isNullOrEmpty()) sourcePage.imageUrl = http.getImageUrl(sourcePage)
        return http.getImage(sourcePage).use { it.limitedBytes(MAX_PAGE_BYTES) }
    }

    suspend fun cover(source: Source, url: String): ByteArray {
        val http = source as? HttpSource ?: fail(EngineError.ExtensionFailed("This source has no covers."))
        return http.client.newCall(GET(url, http.headers)).awaitSuccess().use { it.limitedBytes(MAX_COVER_BYTES) }
    }

    private fun known(mangaId: String): SManga {
        manga[mangaId]?.let { return it }
        val record = records.get(mangaId)
        return SManga.create().apply {
            url = Ids.manga(mangaId).url
            title = record?.title.orEmpty()
            record?.memo?.let { memo = it }
        }.also { manga[mangaId] = it }
    }

    /** Sources may leave out what they were told already, the title and address included. */
    private fun remember(mangaId: String, known: SManga, fresh: SManga): SManga {
        val merged = known.copy().also {
            it.title = fresh.titleOrNull()?.ifEmpty { null } ?: known.title
            it.author = fresh.author ?: known.author
            it.artist = fresh.artist ?: known.artist
            it.description = fresh.description ?: known.description
            it.thumbnail_url = fresh.thumbnail_url?.ifEmpty { null } ?: known.thumbnail_url
            if (fresh.memo.isNotEmpty()) it.memo = fresh.memo
        }
        manga[mangaId] = merged
        if (merged.title.isNotEmpty() || merged.memo.isNotEmpty()) {
            records.put(mangaId, MangaRecords.Record(merged.title, merged.memo))
        }
        return merged
    }

    private fun SManga.toManga(source: Source, id: String) = Manga(
        id = id,
        sourceId = source.id.toString(),
        title = titleOrNull().orEmpty(),
        author = author?.trim()?.ifEmpty { null } ?: artist?.trim()?.ifEmpty { null },
        description = description?.trim()?.ifEmpty { null },
        coverUrl = thumbnail_url?.ifEmpty { null },
        url = url,
    )

    /** The property throws until a source sets it, and 1.4 sources need not. */
    private fun SManga.titleOrNull(): String? = try {
        title
    } catch (_: UninitializedPropertyAccessException) {
        null
    }

    private fun Response.limitedBytes(limit: Long): ByteArray {
        val out = Buffer()
        val source = body.source()
        while (source.read(out, 64 * 1024) != -1L) {
            if (out.size > limit) fail(EngineError.ExtensionFailed("The image is too large."))
        }
        if (out.size == 0L) fail(EngineError.ExtensionFailed("The source returned an empty image."))
        return out.readByteArray()
    }

    private fun <K, V> lru(limit: Int): MutableMap<K, V> = Collections.synchronizedMap(
        object : LinkedHashMap<K, V>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<K, V>) = size > limit
        },
    )

    private companion object {
        const val MAX_PAGE_BYTES = 64L * 1024 * 1024
        const val MAX_COVER_BYTES = 16L * 1024 * 1024
    }
}
