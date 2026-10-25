package shiori.app.fake

import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.MangaSourceEngine
import shiori.core.Page
import shiori.core.Source

class FakeMangaSourceEngine : MangaSourceEngine {
    private val sourceList = listOf(
        Source("mangadex", "MangaDex", "EN", "fake://icon/mangadex"),
        Source("mangafox", "MangaFox", "EN", "fake://icon/mangafox"),
        Source("weebcentral", "Weeb Central", "EN", "fake://icon/weebcentral"),
    )

    // Covers rotate through the demo illustrations so the browse grid shows a mix.
    private val mangaList = listOf(
        manga("lanterns", "mangadex", "Harbor of Paper Lanterns", "Aki Mori", "A quiet mapmaker follows glowing lanterns through a coastal town that appears only at low tide.", 42),
        manga("moonlit", "mangadex", "Moonlit Market", "Rin Hase", "A night market opens between worlds, one stall at a time.", 28),
        manga("blue-hour", "mangadex", "The Blue Hour Letters", "Nana Oda", "Two pen pals discover their letters are arriving ten years apart.", 16),
        manga("summer-archive", "mangadex", "Summer at the Archive", "Yui Kato", "A new archivist uncovers small stories hidden in the margins.", 35),
        manga("fox-spirit", "mangafox", "Foxfire Delivery Club", "Mika Sato", "Three fox spirits deliver impossible packages across the mountain roads.", 51),
        manga("starlight", "mangafox", "Starlight Bento", "Haru Tan", "A tiny lunch shop becomes a gathering place for night-shift workers.", 22),
        manga("paper-garden", "mangafox", "The Paper Garden", "Emi Furuya", "A botanical illustrator plants the drawings she cannot finish.", 19),
        manga("train-window", "mangafox", "Window Seat Stories", "K. Min", "Every commuter on the final train has a secret destination.", 31),
        manga("tea-clouds", "weebcentral", "Tea Above the Clouds", "Sora Nishida", "A mountain tea house serves travelers who have lost their way.", 24),
        manga("small-planets", "weebcentral", "Small Planets, Big Feelings", "Momo Arai", "A soft-hearted astronomer tries to catalogue the feelings of tiny planets.", 12),
        manga("lantern-maker", "weebcentral", "The Lantern Maker's Apprentice", "Ren Ito", "An apprentice learns to make lanterns bright enough to guide the lost.", 44),
        manga("spring-rain", "weebcentral", "After the Spring Rain", "Hina Watanabe", "Two neighbors restore a closed cinema one rainy afternoon at a time.", 20),
    ).mapIndexed { index, manga ->
        manga.copy(coverUrl = "fake://cover/${demoCoverNames[index % demoCoverNames.size]}/${manga.id}")
    }

    override suspend fun listSources(): List<Source> = sourceList

    override suspend fun search(sourceId: String, query: String, page: Int): List<Manga> =
        mangaList
            .filter { it.sourceId == sourceId && it.title.contains(query, ignoreCase = true) }
            .drop(page.coerceAtLeast(0) * PAGE_SIZE)
            .take(PAGE_SIZE)

    override suspend fun popular(sourceId: String, page: Int): List<Manga> =
        mangaList
            .filter { it.sourceId == sourceId }
            .drop(page.coerceAtLeast(0) * PAGE_SIZE)
            .take(PAGE_SIZE)

    override suspend fun details(mangaId: String): Manga =
        mangaList.firstOrNull { it.id == mangaId } ?: error("Fake manga not found: $mangaId")

    override suspend fun chapters(mangaId: String): List<Chapter> {
        val manga = details(mangaId)
        val regular = (1..40).map { number ->
            chapter(manga, number.toDouble(), "Chapter ${number.toString().padStart(2, '0')}", "Lantern Team")
        }
        val decimal = chapter(manga, 10.5, "Extra: Lanterns After Dark", "Lantern Team")
        val duplicateScanlator = chapter(manga, 10.0, "Chapter 10 (alternate scan)", "Moonlight Scans", suffix = "moonlight")
        return (regular + decimal + duplicateScanlator).sortedWith(compareBy<Chapter> { it.number }.thenBy { it.scanlator })
    }

    override suspend fun pages(chapterId: String): List<Page> =
        (0 until 24).map { index -> Page(index = index, imageUrl = "fake://$chapterId/page-$index") }

    override suspend fun fetchPageImage(page: Page): ByteArray =
        "fake image payload for ${page.imageUrl}".encodeToByteArray()

    fun sources(): List<Source> = sourceList

    fun sourceFor(id: String): Source? = sourceList.firstOrNull { it.id == id }

    fun extensionsForSource(sourceId: String): List<String> = listOf(sourceId)

    companion object {
        const val PAGE_SIZE = 3

        private fun manga(
            id: String,
            sourceId: String,
            title: String,
            author: String,
            description: String,
            chapterCount: Int,
        ) = Manga(
            id = id,
            sourceId = sourceId,
            title = title,
            author = author,
            description = description,
            coverUrl = "fake://cover/$id",
            url = "fake://manga/$id",
        )

        private fun chapter(
            manga: Manga,
            number: Double,
            name: String,
            scanlator: String,
            suffix: String = number.toString(),
        ) = Chapter(
            id = "${manga.id}-ch-$suffix-${scanlator.hashCode()}",
            mangaId = manga.id,
            number = number,
            name = name,
            scanlator = scanlator,
            pageCount = 18 + (number.toInt() % 14),
        )
    }
}
