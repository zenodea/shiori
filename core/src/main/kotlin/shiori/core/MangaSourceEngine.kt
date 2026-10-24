package shiori.core

interface MangaSourceEngine {
    suspend fun listSources(): List<Source>
    suspend fun search(sourceId: String, query: String, page: Int): List<Manga>
    suspend fun popular(sourceId: String, page: Int): List<Manga>
    suspend fun details(mangaId: String): Manga
    suspend fun chapters(mangaId: String): List<Chapter>
    suspend fun pages(chapterId: String): List<Page>
    suspend fun fetchPageImage(page: Page): ByteArray
}
