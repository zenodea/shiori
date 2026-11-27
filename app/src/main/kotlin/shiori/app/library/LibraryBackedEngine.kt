package shiori.app.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.MangaSourceEngine
import shiori.core.Page
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Paths

/**
 * A source engine that prefers the copy on disk: saved chapters are read from the library
 * (so reading and exporting them works offline), everything else goes to [delegate].
 */
class LibraryBackedEngine(
    private val delegate: MangaSourceEngine,
    private val library: DownloadLibrary,
) : MangaSourceEngine by delegate {

    /** Local pages (imageUrl is a `file:` URI) when the chapter is saved, the source's pages otherwise. */
    override suspend fun pages(chapterId: String): List<Page> {
        val local = withContext(Dispatchers.IO) { library.localPages(chapterId) }
        return local ?: delegate.pages(chapterId)
    }

    override suspend fun fetchPageImage(page: Page): ByteArray {
        if (!page.imageUrl.startsWith("file:")) return delegate.fetchPageImage(page)
        return withContext(Dispatchers.IO) {
            val path = Paths.get(URI(page.imageUrl)).toAbsolutePath().normalize()
            if (!path.startsWith(library.root.toAbsolutePath().normalize())) {
                throw IOException("Refusing to read a file outside the library: $path")
            }
            Files.readAllBytes(path)
        }
    }

    /** Falls back to the saved manga when the source fails and the manga is in the library. */
    override suspend fun details(mangaId: String): Manga =
        try {
            delegate.details(mangaId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            library.savedManga(mangaId)?.manga ?: throw error
        }

    /** Falls back to the saved chapters when the source fails and the manga is in the library. */
    override suspend fun chapters(mangaId: String): List<Chapter> =
        try {
            delegate.chapters(mangaId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            library.savedManga(mangaId)?.chapters?.map { it.chapter }?.takeIf { it.isNotEmpty() } ?: throw error
        }
}
