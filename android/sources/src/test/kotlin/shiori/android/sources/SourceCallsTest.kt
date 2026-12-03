package shiori.android.sources

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.ConcurrentHashMap

class SourceCallsTest {
    @get:Rule val folder = TemporaryFolder()

    /** Refuses what MangaDex refuses: a second update of a manga while one is running. */
    private class Strict : Source {
        val running = ConcurrentHashMap.newKeySet<String>()
        @Volatile var most = 0
        override val id = 7L
        override val name = "Strict"
        override val supportsLatest = false
        override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean): SMangaUpdate {
            check(running.add(manga.url)) { "getMangaUpdate must not be called concurrently for same manga" }
            synchronized(this) { most = maxOf(most, running.size) }
            try {
                delay(50)
            } finally {
                running.remove(manga.url)
            }
            return SMangaUpdate(manga.apply { title = "T" }, emptyList())
        }

        override suspend fun getPopularManga(page: Int) = MangasPage(emptyList(), false)
        override suspend fun getLatestUpdates(page: Int) = getPopularManga(page)
        override suspend fun getSearchManga(page: Int, query: String, filters: FilterList) = getPopularManga(page)
        override suspend fun getPageList(chapter: SChapter) = emptyList<Page>()
    }

    private val source = Strict()
    private val calls by lazy { SourceCalls(MangaRecords(folder.root)) }
    private fun manga(url: String) = Ids.manga(Ids.MangaId(7, url))

    @Test fun `one manga is asked about once at a time, several at the same time`() = runBlocking(Dispatchers.IO) {
        val all = listOf("/a", "/b", "/c").flatMap { url ->
            listOf(async { calls.details(source, manga(url)) }, async { calls.chapters(source, manga(url)) }, async { calls.chapters(source, manga(url)) })
        }
        assertEquals(9, all.awaitAll().size)
        assertTrue("${source.most} at once", source.most > 1)
    }

    @Test fun `a cancelled request does not block the next one`() = runBlocking(Dispatchers.IO) {
        val first = launch { calls.details(source, manga("/a")) }
        delay(20)
        first.cancelAndJoin()
        assertEquals("T", calls.details(source, manga("/a")).title)
    }
}
