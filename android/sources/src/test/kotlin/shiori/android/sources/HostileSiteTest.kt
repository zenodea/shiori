package shiori.android.sources

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import shiori.core.Chapter
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** What a site can put into the lists of an honest extension. */
class HostileSiteTest {
    @get:Rule val folder = TemporaryFolder()

    private class Site(val chapters: List<SChapter> = emptyList(), val details: SManga? = null) : Source {
        override val id = 7L
        override val name = "Site"
        override val supportsLatest = false
        override suspend fun getMangaUpdate(manga: SManga, chapters: List<SChapter>, fetchDetails: Boolean, fetchChapters: Boolean) =
            SMangaUpdate(details ?: manga.apply { title = "T" }, this.chapters)
        override suspend fun getPopularManga(page: Int) = MangasPage(emptyList(), false)
        override suspend fun getLatestUpdates(page: Int) = getPopularManga(page)
        override suspend fun getSearchManga(page: Int, query: String, filters: FilterList) = getPopularManga(page)
        override suspend fun getPageList(chapter: SChapter) = emptyList<Page>()
    }

    private val calls by lazy { SourceCalls(MangaRecords(folder.root)) }
    private val id = Ids.manga(Ids.MangaId(7, "/m"))
    private fun manga(url: String?, title: String? = "T", cover: String? = null) = SManga.create().also {
        if (url != null) it.url = url
        if (title != null) it.title = title
        it.thumbnail_url = cover
    }
    private fun chapter(name: String?, url: String? = "/$name") = SChapter.create().also {
        if (name != null) it.name = name
        if (url != null) it.url = url
    }
    private fun numbers(vararg names: String) =
        ChapterRecognition.parseChapterNumbers("T", names.mapIndexed { i, n -> Chapter("$i", "m", -1.0, n) })
            .map { it.chapter?.let(ChapterRecognition::toDouble) }

    @Test
    fun `an absurd entry is left out or cut, and the others stay`() {
        val long = "x".repeat(600_000)
        val page = calls.page(
            Site(),
            MangasPage(
                listOf(
                    manga("/first"),
                    manga("/$long"),
                    manga("/" + "\u0001".repeat(4_000)), // six times as long once it is in an id
                    manga(null),
                    manga("/title", long),
                    manga("/lazy", cover = "data:image/png;base64,$long"),
                    manga("/cover", cover = "https://a.example/$long"),
                    manga("/last", cover = "https://a.example/c.jpg").also { it.author = long; it.description = long },
                ),
                true,
            ),
        )
        assertEquals(listOf("/first", "/title", "/lazy", "/cover", "/last"), page.results.map { it.url })
        assertTrue(page.hasNextPage)
        assertEquals(listOf(null, null, null, null, "https://a.example/c.jpg"), page.results.map { it.coverUrl })
        page.results.forEach {
            assertTrue(it.title.length <= 500 && it.url.length <= 4_096 && it.id.length <= 8_192)
            assertTrue((it.author?.length ?: 0) <= 500 && (it.description?.length ?: 0) <= 20_000)
        }
    }

    @Test
    fun `details are cut like lists`() = runBlocking {
        val long = "x".repeat(600_000)
        val site = Site(details = manga("/m", long, "data:image/png;base64,$long").also { it.author = long; it.description = long })
        val details = calls.details(site, id)
        assertEquals(500, details.title.length)
        assertEquals(500, details.author!!.length)
        assertNull(details.coverUrl)
        assertTrue(folder.root.walk().filter { it.isFile }.all { it.length() < 10_000 })
    }

    @Test
    fun `a cut never splits a character`() {
        val title = "a" + "😀".repeat(400)
        val found = calls.page(Site(), MangasPage(listOf(manga("/a", title)), false)).results.single().title
        assertTrue(found.length in 498..500 && title.startsWith(found) && !found.last().isHighSurrogate())
    }

    @Test
    fun `one bad chapter never fails the list`() = runBlocking {
        val chapters = listOf(
            chapter("Chapter 1"),
            chapter("9".repeat(400)),
            chapter(null),
            chapter("Chapter 4", url = null),
            chapter("Chapter 5", url = "/" + "x".repeat(600_000)),
            chapter("Chapter #"),
            chapter("Chapter 6 " + "x".repeat(600_000)).also { it.url = "/6" },
            chapter("Infinite").also { it.chapter_number = Float.POSITIVE_INFINITY },
            chapter("Not a number").also { it.chapter_number = Float.NaN },
            chapter("Chapter 2"),
        )
        val found = calls.chapters(Site(chapters), id)
        assertEquals(listOf("/Chapter 1", "/" + "9".repeat(400), "/null", "/Chapter #", "/6", "/Infinite", "/Not a number", "/Chapter 2").size, found.size)
        assertTrue(found.all { it.number.isFinite() && it.name.length <= 500 && it.id.length <= 16_384 })
        assertEquals(1.0, found.first().number, 0.0)
        assertEquals(2.0, found.last().number, 0.0)
    }

    @Test
    fun `numbers that are not finite or absurd are no numbers`() {
        assertEquals(listOf(null, null, 3.0), numbers("9".repeat(400), "Vol.${"9".repeat(400)}", "Chapter 3"))
        assertNull(numbers("9".repeat(400) + ".5 x").single())
    }

    @Test
    fun `a sign that looks like a placeholder does not mix up the names`() {
        assertEquals(listOf(1.0, 1.0, null), numbers("Chapter 1", "Chapter 1", "Chapter #"))
    }

    @Test
    fun `long names take no longer than short ones`() = runBlocking {
        val names = List(3) { i -> "1 ".repeat(16_000) + "x" + i }
        val direct = measureTime { numbers(*names.toTypedArray()) }
        assertTrue("took $direct", direct < 2.seconds)
        val listed = measureTime { calls.chapters(Site(List(1_000) { chapter("1 ".repeat(16_000) + "x$it", "/$it") }), id) }
        assertTrue("took $listed", listed < 5.seconds)
    }

    @Test
    fun `locks of manga nobody asks about are dropped`() = runBlocking {
        repeat(50) { calls.details(Site(), Ids.manga(Ids.MangaId(7, "/$it"))) }
        val field = SourceCalls::class.java.getDeclaredField("updates").apply { isAccessible = true }
        assertEquals(0, (field.get(calls) as Map<*, *>).size)
    }
}
