package shiori.android.fake

import shiori.app.library.SavedChapter
import shiori.app.library.SavedManga
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Source
import java.io.File

/** The invented manga of the mockups (design/mockups/android). Debug builds and tests only. */
object Demo {
    val sources = listOf(
        Source("hoshi", "Hoshi Scans", "en", extensionPackageName = "demo.hoshi"),
        Source("lantern", "Lantern Library", "en", extensionPackageName = "demo.lantern"),
        Source("kumo", "Kumo Reads", "en", extensionPackageName = "demo.kumo", supportsLatest = false),
    )

    private data class Entry(val manga: Manga, val total: Int, val saved: Int)

    private fun manga(id: String, sourceId: String, title: String, author: String, cover: String?) = Manga(
        id = "$sourceId:$id",
        sourceId = sourceId,
        title = title,
        author = author,
        description = "A quiet story about $author's harbor town, told one evening at a time.",
        coverUrl = cover?.let { "demo/$it.webp" },
        url = "/$id",
    )

    val harbor = manga("harbor", "hoshi", "Harbor of Paper Lanterns", "Aki Mori", "cover-harbor")
    val market = manga("market", "hoshi", "Moonlit Market", "Ren Sato", "cover-market")
    val engine = manga("engine", "hoshi", "Quiet Engine", "Nao Ishii", null)
    val starlings = manga("starlings", "lantern", "Salt and Starlings", "Emi Kudo", "cover-starlings")
    val letters = manga("letters", "kumo", "The Blue Hour Letters", "Yu Hayashi", "cover-letters")

    private val entries = listOf(
        Entry(harbor, 42, 30), Entry(market, 18, 18), Entry(engine, 12, 0), Entry(starlings, 26, 14), Entry(letters, 34, 22),
    )
    val manga: List<Manga> = entries.map { it.manga }

    private val names = listOf(
        "The Last Ferry", "Salt on the Rope", "A Borrowed Coat", "Tide Tables", "Letters in Wax", "Nine Small Boats",
        "The Lamp Seller", "Fog Bell", "What the Net Held", "Second Harbor", "Paper and Oil", "The Quiet Crew",
        "Lanterns Out", "Low Water", "Sato’s Knot", "The Ferryman’s Debt", "Night Market", "Stones for Luck",
        "Under the Pier", "Salt Wedding", "Storm Glass", "First Catch", "The Green Door", "An Empty Net",
    )

    fun chapterCount(manga: Manga): Int = entries.firstOrNull { it.manga.id == manga.id }?.total ?: 0

    /** Newest first, as sources list them. */
    fun chapters(manga: Manga): List<Chapter> = (chapterCount(manga) downTo 1).map { number ->
        Chapter(
            id = "${manga.id}:$number",
            mangaId = manga.id,
            number = number.toDouble(),
            name = names[(number + 36) % names.size],
        )
    }

    fun savedManga(root: File = File("/demo")): List<SavedManga> = entries.filter { it.saved > 0 }.map { entry ->
        val chapters = chapters(entry.manga).asReversed().take(entry.saved).map { SavedChapter(it, 23, 9_400_000, it.name) }
        SavedManga(entry.manga, null, chapters, chapters.sumOf { it.sizeBytes }, File(root, entry.manga.title).toPath())
    }.sortedBy { it.manga.title }
}
