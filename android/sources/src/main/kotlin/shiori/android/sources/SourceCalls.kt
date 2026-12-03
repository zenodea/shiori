package shiori.android.sources

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Call
import okhttp3.ResponseBody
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
    private val updates = ConcurrentHashMap<String, Turn>()

    private class Turn(val mutex: Mutex = Mutex(), var users: Int = 0)

    /**
     * One at a time for one manga: extensions may refuse anything else ("getMangaUpdate must not be called concurrently
     * for same manga"), and the manga screen, the counts in Browse and downloads all ask on their own.
     */
    private suspend fun update(source: Source, mangaId: String, known: SManga, details: Boolean, chapters: Boolean): SMangaUpdate {
        val turn = updates.compute(mangaId) { _, turn -> (turn ?: Turn()).also { it.users++ } }!!
        try {
            return turn.mutex.withLock {
                source.getMangaUpdate(known.copy(), emptyList(), fetchDetails = details, fetchChapters = chapters)
            }
        } finally {
            updates.compute(mangaId) { _, current -> current.takeIf { --turn.users > 0 } }
        }
    }

    /** Entries that cannot be used are left out, so that one of them does not cost the whole list. */
    fun page(source: Source, page: MangasPage): SourcePage<Manga> = SourcePage(
        page.mangas.mapNotNull { entry -> unlessUnset { entry.url }?.let { it to entry } }
            .distinctBy { (url, _) -> url }
            .mapNotNull { (url, entry) ->
                val id = Ids.manga(Ids.MangaId(source.id, url))
                if (id.length > MAX_MANGA_ID) return@mapNotNull null
                val found = entry.bounded(url)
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
        val plain = update.chapters.mapNotNull { chapter -> unlessUnset { chapter.url }?.let { it to chapter } }
            .distinctBy { (url, _) -> url }
            .mapNotNull { (url, chapter) -> chapter(source, mangaId, current, url, chapter) }
        val numbers = ChapterRecognition.parseChapterNumbers(current.title, plain)
        return plain.zip(numbers) { chapter, number ->
            chapter.copy(number = number.chapter?.let(ChapterRecognition::toDouble) ?: -1.0)
        }
    }

    /** Null when it cannot be used: one bad chapter must not cost the others. */
    private fun chapter(source: Source, mangaId: String, manga: SManga, url: String, found: SChapter): Chapter? {
        val id = Ids.chapter(Ids.ChapterId(Ids.manga(mangaId), url))
        if (id.length > MAX_CHAPTER_ID) return null
        found.name = unlessUnset { found.name }.orEmpty().cut(MAX_TEXT)
        try {
            @Suppress("DEPRECATION")
            (source as? HttpSource)?.prepareNewChapter(found, manga)
        } catch (_: Exception) {
            // It only adds to what the site said.
        }
        val name = found.name.cut(MAX_TEXT)
        chapters[id] = found
        return Chapter(
            id = id,
            mangaId = mangaId,
            // Via text: 10.1f is 10.1 to a reader, not 10.100000381.
            number = found.chapter_number.takeIf { it.isFinite() }?.toString()?.toDouble() ?: -1.0,
            name = name.sanitize(manga.title).ifEmpty { name.trim() },
            scanlator = found.scanlator?.cut(MAX_TEXT)?.trim()?.ifEmpty { null },
            uploadDate = found.date_upload.takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        )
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
        return http.getImage(sourcePage).use { it.body.limitedBytes(MAX_PAGE_BYTES) }
    }

    suspend fun cover(source: Source, url: String): ByteArray {
        val http = source as? HttpSource ?: fail(EngineError.ExtensionFailed("This source has no covers."))
        return http.client.newCall(GET(url, http.headers)).limitedBytes(MAX_COVER_BYTES)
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
    private fun remember(mangaId: String, known: SManga, answer: SManga): SManga {
        val fresh = answer.bounded(known.url)
        val merged = known.copy().also {
            it.title = fresh.title.ifEmpty { known.title }
            it.author = fresh.author ?: known.author
            it.artist = fresh.artist ?: known.artist
            it.description = fresh.description ?: known.description
            it.thumbnail_url = fresh.thumbnail_url ?: known.thumbnail_url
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
        title = title,
        author = author?.trim()?.ifEmpty { null } ?: artist?.trim()?.ifEmpty { null },
        description = description?.trim()?.ifEmpty { null },
        coverUrl = thumbnail_url,
        url = url,
    )

    /** A copy in which every text the app shows or keeps has a sensible length. Sites choose them. */
    private fun SManga.bounded(address: String): SManga {
        val from = this
        return SManga.create().apply {
            url = address
            title = unlessUnset { from.title }.orEmpty().cut(MAX_TEXT)
            artist = from.artist?.cut(MAX_TEXT)
            author = from.author?.cut(MAX_TEXT)
            description = from.description?.cut(MAX_DESCRIPTION)
            genre = from.genre?.cut(MAX_DESCRIPTION)
            status = from.status
            // Lazy-loading sites give a whole picture as data: here, which cannot be fetched anyway.
            thumbnail_url = from.thumbnail_url?.takeIf {
                it.length <= MAX_COVER_URL && (it.startsWith("http:", true) || it.startsWith("https:", true))
            }
            update_strategy = from.update_strategy
            initialized = from.initialized
            memo = from.memo
        }
    }

    /** Addresses, titles and names throw until a source sets them, and it need not. */
    private inline fun unlessUnset(read: () -> String): String? = try {
        read()
    } catch (_: RuntimeException) {
        null
    }

    private fun <K, V> lru(limit: Int): MutableMap<K, V> = Collections.synchronizedMap(
        object : LinkedHashMap<K, V>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<K, V>) = size > limit
        },
    )

    private companion object {
        // Ids are kept in the saved state of every screen, which Android limits to about 1 MB in all.
        const val MAX_MANGA_ID = 8_192
        const val MAX_CHAPTER_ID = 16_384
        const val MAX_COVER_URL = 4_096
        const val MAX_TEXT = 500
        const val MAX_DESCRIPTION = 20_000
    }
}

// An app may have no more than 192 MB of memory, and several images are fetched at a time.
internal const val MAX_PAGE_BYTES = 24L * 1024 * 1024
internal const val MAX_COVER_BYTES = 8L * 1024 * 1024

/** Also cancels the call while the body is read, where [awaitSuccess] no longer does. As in HttpSource.getImage. */
@OptIn(InternalCoroutinesApi::class)
internal suspend fun Call.limitedBytes(limit: Long): ByteArray {
    val handle = currentCoroutineContext().job.invokeOnCompletion(onCancelling = true) { if (it != null) cancel() }
    try {
        return awaitSuccess().use { it.body.limitedBytes(limit) }
    } finally {
        handle.dispose()
    }
}

internal fun ResponseBody.limitedBytes(limit: Long): ByteArray {
    if (contentLength() > limit) imageTooLarge()
    val source = source()
    val bytes = try {
        val out = Buffer()
        while (source.read(out, 64 * 1024) != -1L) if (out.size > limit) imageTooLarge()
        out.readByteArray()
    } catch (e: OutOfMemoryError) {
        imageTooLarge(e)
    }
    if (bytes.isEmpty()) fail(EngineError.ExtensionFailed("The source returned an empty image."))
    return bytes
}

private fun imageTooLarge(cause: Throwable? = null): Nothing =
    fail(EngineError.ExtensionFailed("The image is too large."), cause)
