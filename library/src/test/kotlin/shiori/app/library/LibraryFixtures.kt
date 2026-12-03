package shiori.app.library

import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.MangaSourceEngine
import shiori.core.Page
import java.io.IOException

internal val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
internal val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())

internal fun manga(id: String = "m1", title: String = "Harbor", url: String = "/$id", coverUrl: String? = null) =
    Manga(id = id, sourceId = "s", title = title, coverUrl = coverUrl, url = url)

internal fun chapter(number: Int, mangaId: String = "m1") =
    Chapter(id = "$mangaId-c$number", mangaId = mangaId, number = number.toDouble(), name = "Chapter $number")

internal fun DownloadLibrary.save(manga: Manga, chapter: Chapter, pages: Int = 2): SavedChapter {
    val writer = openChapterWriter(manga, chapter)
    repeat(pages) { writer.writePage(it, jpeg) }
    return writer.commit(pages)
}

/** Serves [pageCount] pages per chapter; chapters in [failing] fail on their last page. */
internal open class TestEngine(private val pageCount: Int = 3, val failing: MutableSet<String> = mutableSetOf()) : MangaSourceEngine {
    var online = true
    override suspend fun listSources() = emptyList<shiori.core.Source>()
    override suspend fun search(sourceId: String, query: String, page: Int) = emptyList<Manga>()
    override suspend fun popular(sourceId: String, page: Int) = emptyList<Manga>()
    override suspend fun details(mangaId: String): Manga = if (online) manga(mangaId) else throw IOException("offline")
    override suspend fun chapters(mangaId: String): List<Chapter> =
        if (online) listOf(chapter(1, mangaId), chapter(2, mangaId)) else throw IOException("offline")

    override suspend fun pages(chapterId: String): List<Page> =
        if (online) List(pageCount) { Page(it, "https://example.test/$chapterId/$it") } else throw IOException("offline")

    override suspend fun fetchPageImage(page: Page): ByteArray {
        val chapterId = page.imageUrl.substringAfter("test/").substringBefore('/')
        if (!online || (chapterId in failing && page.index == pageCount - 1)) throw IOException("no page")
        return jpeg
    }
}
