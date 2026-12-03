package shiori.app.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.DirectoryIteratorException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** One chapter saved on disk. [pageCount] and [sizeBytes] describe the saved files. */
data class SavedChapter(
    val chapter: Chapter,
    val pageCount: Int,
    val sizeBytes: Long,
    val folderName: String = "",
)

/** One manga folder in the library with its saved chapters, sorted by chapter number. */
data class SavedManga(
    val manga: Manga,
    val coverPath: Path?,
    val chapters: List<SavedChapter>,
    val sizeBytes: Long,
    val folder: Path,
)

/** [loaded] turns true after the first scan of the library folder has finished. */
data class LibraryState(
    val manga: List<SavedManga> = emptyList(),
    val loaded: Boolean = false,
)

/**
 * Chapters saved on disk under [root]:
 * `<root>/<manga title>/manga.json`, `cover.jpg`, and `<number> <chapter name>/001.jpg ...`.
 *
 * All methods are thread-safe. Methods that are not `suspend` touch the disk, so call the
 * mutating ones ([rescan], [removeChapters], [removeManga]) off the UI thread.
 * Lookups ([isSaved], [savedChapterIds], [savedManga], [pageCount], [folderFor]) only read memory.
 *
 * The engine's ids are not stable, so a saved manga is the same manga only when id, sourceId and
 * url all match, and a saved chapter only when its id and number match too. The overloads that
 * take a [Manga] (and [Chapter]) check that; the id-only ones answer for the stored record.
 * When two saved manga share an id, [state] and the id-only lookups show the first by title.
 */
class DownloadLibrary(
    val root: Path,
    /** Names of files the operating system leaves in folders; they go away with a removed manga. */
    private val systemFileNames: Set<String> = emptySet(),
    /**
     * True when nothing but Shiori writes to [root] (Android's private storage). Chapters are then
     * forced to disk before they are listed, so losing power cannot leave a listed chapter with
     * empty pages, and folders a crash left unlisted are deleted by [rescan].
     */
    private val ownsRoot: Boolean = false,
    /** Covers come from the source: what this refuses is not stored. */
    private val acceptsCover: (ByteArray) -> Boolean = { true },
) {
    private val lock = Any()
    private val activeTempDirs = ConcurrentHashMap.newKeySet<Path>()
    // Temp folder -> manga of every writer that may still commit; guarded by lock.
    private val openWriters = HashMap<Path, MangaKey>()
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    @Volatile private var index = Index()

    init {
        thread(isDaemon = true, name = "shiori-library-scan") { rescan() }
    }

    /** Suspends until the first scan has finished. */
    suspend fun awaitLoaded() {
        state.first { it.loaded }
    }

    /** Re-reads the library folder from disk. Blocking. Safe to call repeatedly from any thread. */
    fun rescan() {
        synchronized(lock) {
            val found = LinkedHashMap<MangaKey, SavedManga>()
            try {
                if (root.isDirectory()) {
                    Files.newDirectoryStream(root).use { stream ->
                        for (folder in stream) {
                            val scanned = runCatching { scanMangaFolder(folder) }.getOrNull() ?: continue
                            // Two folders claiming the same manga: keep the one with more chapters.
                            val key = scanned.manga.key()
                            val existing = found[key]
                            if (existing == null || existing.chapters.size < scanned.chapters.size) {
                                found[key] = scanned
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // An unreadable root is an empty library.
            }
            publish(found.values.toList())
        }
    }

    /** Id-only check against the stored record. Prefer the overload that takes the [Manga] and [Chapter]. */
    fun isSaved(mangaId: String, chapterId: String): Boolean = index.entry(mangaId, chapterId) != null

    /** True when this exact manga (id, sourceId, url) has this chapter (id, number) saved. */
    fun isSaved(manga: Manga, chapter: Chapter): Boolean = index.entry(manga, chapter) != null

    fun savedChapterIds(mangaId: String): Set<String> = index.byMangaId[mangaId].chapterIds()

    fun savedChapterIds(manga: Manga): Set<String> = index.byKey[manga.key()].chapterIds()

    fun savedManga(mangaId: String): SavedManga? = index.byMangaId[mangaId]

    /** The saved copy of this exact manga (id, sourceId, url), or null. */
    fun savedManga(manga: Manga): SavedManga? = index.byKey[manga.key()]

    /** Saved chapter looked up by chapter id alone. Ids can repeat across manga; the first match wins. */
    fun savedChapter(chapterId: String): SavedChapter? = index.byChapterId[chapterId]?.second

    /** Manga that owns a saved chapter, or null when the chapter is not saved. */
    fun mangaForChapter(chapterId: String): SavedManga? = index.byChapterId[chapterId]?.first

    /** Number of saved pages, or 0 when the chapter is not saved. */
    fun pageCount(mangaId: String, chapterId: String): Int = index.entry(mangaId, chapterId)?.second?.pageCount ?: 0

    fun pageCount(manga: Manga, chapter: Chapter): Int = index.entry(manga, chapter)?.second?.pageCount ?: 0

    fun folderFor(mangaId: String): Path? = index.byMangaId[mangaId]?.folder

    /** Reads one saved page. [index] is zero-based. Throws [IOException] when it is not on disk. */
    suspend fun readPage(mangaId: String, chapterId: String, index: Int): ByteArray = withContext(Dispatchers.IO) {
        readPageOf(this@DownloadLibrary.index.entry(mangaId, chapterId), chapterId, index)
    }

    /** Like the id-only [readPage], but only for this exact manga and chapter. */
    suspend fun readPage(manga: Manga, chapter: Chapter, index: Int): ByteArray = withContext(Dispatchers.IO) {
        readPageOf(this@DownloadLibrary.index.entry(manga, chapter), chapter.id, index)
    }

    /**
     * Saved page files in reading order, or null when the chapter is not saved. Reads the disk on
     * every call: a chapter whose folder or pages have gone missing is dropped from the library.
     */
    fun pageFiles(chapterId: String): List<Path>? =
        index.byChapterId[chapterId]?.let { (saved, chapter) -> validPageFiles(saved, chapter) }

    fun pageFiles(manga: Manga, chapter: Chapter): List<Path>? =
        index.entry(manga, chapter)?.let { (saved, entry) -> validPageFiles(saved, entry) }

    /** Saved pages as engine [Page]s whose imageUrl is a `file:` URI, or null when the chapter is not saved. */
    fun localPages(chapterId: String): List<Page>? = pageFiles(chapterId)?.asPages()

    fun localPages(manga: Manga, chapter: Chapter): List<Page>? = pageFiles(manga, chapter)?.asPages()

    /**
     * Call when a saved page file could not be read: drops the chapter that owns [file] from the
     * library when its pages really are gone, so later lookups treat it as not saved. Blocking.
     */
    internal fun pageFileMissing(file: Path) {
        val chapterDir = file.toAbsolutePath().normalize().parent ?: return
        val mangaDir = chapterDir.parent ?: return
        val saved = index.all.firstOrNull { it.folder.toAbsolutePath().normalize() == mangaDir } ?: return
        val chapter = saved.chapters.firstOrNull { it.folderName == chapterDir.name } ?: return
        validPageFiles(saved, chapter)
    }

    /** Deletes the given chapters. Removes the whole manga when none are left. Blocking. */
    fun removeChapters(mangaId: String, chapterIds: Collection<String>) {
        synchronized(lock) { index.byMangaId[mangaId]?.let { removeChaptersLocked(it, chapterIds) } }
    }

    /** Like the id-only [removeChapters], but only for this exact manga (id, sourceId, url). */
    fun removeChapters(manga: Manga, chapterIds: Collection<String>) {
        synchronized(lock) { index.byKey[manga.key()]?.let { removeChaptersLocked(it, chapterIds) } }
    }

    /**
     * Deletes every saved chapter, the cover and manga.json of a manga. Blocking.
     * A chapter of this manga that is still being written fails at commit instead of bringing the manga back.
     */
    fun removeManga(mangaId: String) {
        synchronized(lock) {
            val saved = index.byMangaId[mangaId]
            if (saved != null) {
                removeMangaLocked(saved.manga.key())
            } else {
                // Nothing saved under this id yet: still stop its first chapters from committing.
                openWriters.values.removeIf { it.id == mangaId }
            }
        }
    }

    /** Like the id-only [removeManga], but only for this exact manga (id, sourceId, url). */
    fun removeManga(manga: Manga) {
        synchronized(lock) { removeMangaLocked(manga.key()) }
    }

    /** True when a cover file exists for this manga. */
    fun hasCover(mangaId: String): Boolean = index.byMangaId[mangaId]?.coverPath != null

    fun hasCover(manga: Manga): Boolean = index.byKey[manga.key()]?.coverPath != null

    /** Writes `cover.jpg` for a manga that already has at least one saved chapter. Best effort, blocking. */
    fun saveCover(mangaId: String, bytes: ByteArray) {
        synchronized(lock) { index.byMangaId[mangaId]?.let { saveCoverLocked(it, bytes) } }
    }

    fun saveCover(manga: Manga, bytes: ByteArray) {
        synchronized(lock) { index.byKey[manga.key()]?.let { saveCoverLocked(it, bytes) } }
    }

    /**
     * Starts saving one chapter. Pages go to a hidden temp folder; nothing is visible in the
     * library until [ChapterWriter.commit]. Always finish with commit() or abort(). Blocking.
     */
    fun openChapterWriter(manga: Manga, chapter: Chapter): ChapterWriter {
        synchronized(lock) {
            val folder = resolveMangaFolder(manga)
            Files.createDirectories(folder)
            val temp = folder.resolve("$TEMP_PREFIX${UUID.randomUUID()}")
            Files.createDirectory(temp)
            activeTempDirs.add(temp)
            openWriters[temp] = manga.key()
            return ChapterWriter(manga, chapter, folder, temp)
        }
    }

    /** Writes the pages of one chapter and publishes them atomically. Thread-safe. */
    inner class ChapterWriter internal constructor(
        private val manga: Manga,
        private val chapter: Chapter,
        private val mangaFolder: Path,
        private val tempDir: Path,
    ) {
        private val written = ConcurrentHashMap<Int, Long>()

        /** Stores the original image bytes of page [index] (zero-based). Blocking. */
        fun writePage(index: Int, bytes: ByteArray) {
            require(index >= 0) { "index must not be negative" }
            val name = "%03d.%s".format(Locale.ROOT, index + 1, imageExtension(bytes))
            val file = tempDir.resolve(name)
            Files.write(file, bytes)
            if (ownsRoot) forceToDisk(file)
            written[index] = bytes.size.toLong()
        }

        /**
         * Moves the chapter into place and records it in manga.json. Blocking.
         * Throws [IOException] unless exactly pages `0 until expectedPages` were written, or when
         * the manga was removed from the library while this chapter was being written.
         */
        fun commit(expectedPages: Int): SavedChapter {
            synchronized(lock) {
                try {
                    if (openWriters.remove(tempDir) == null) {
                        throw IOException("${manga.title} was removed while ${chapter.name} was being saved")
                    }
                    val complete = expectedPages > 0 && written.size == expectedPages &&
                        (0 until expectedPages).all { written.containsKey(it) }
                    if (!complete) {
                        throw IOException("${chapter.name} is incomplete: ${written.size} of $expectedPages pages were downloaded")
                    }
                    val key = manga.key()
                    val current = index.byKey[key]?.takeIf { it.folder == mangaFolder }
                    val others = current?.chapters.orEmpty().filter { it.chapter.id != chapter.id }
                    val usedNames = others.mapTo(HashSet()) { it.folderName.lowercase() }
                    // The copy being replaced, if there is one. Whatever else has the name is not ours to delete.
                    val previous = listedFolder(mangaFolder, chapter.id)?.takeIf { it.lowercase() !in usedNames }
                    val folderName = previous ?: uniqueName(chapterFolderName(chapter)) {
                        it.lowercase() in usedNames || !Files.notExists(mangaFolder.resolve(it), LinkOption.NOFOLLOW_LINKS)
                    }
                    val target = mangaFolder.resolve(folderName)
                    if (previous != null) deleteRecursively(target)
                    try {
                        Files.move(tempDir, target, StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(tempDir, target)
                    }
                    if (ownsRoot) forceToDisk(mangaFolder)
                    val saved = SavedChapter(chapter, written.size, written.values.sum(), folderName)
                    val chapters = others + saved
                    val cover = mangaFolder.resolve(COVER_FILE).takeIf { it.isRegularFile() }
                    val updated = withChapters(
                        SavedManga(manga, cover, emptyList(), 0, mangaFolder),
                        chapters,
                    )
                    try {
                        writeMetadata(updated)
                    } catch (error: Exception) {
                        deleteRecursively(target)
                        throw error
                    }
                    publish(index.all.filterNot { it.manga.key() == key } + updated)
                    return saved
                } catch (error: Exception) {
                    cleanUp()
                    throw error
                } finally {
                    activeTempDirs.remove(tempDir)
                }
            }
        }

        /** Throws away everything written so far. Safe to call more than once. Blocking. */
        fun abort() {
            synchronized(lock) {
                cleanUp()
                openWriters.remove(tempDir)
                activeTempDirs.remove(tempDir)
            }
        }

        private fun cleanUp() {
            deleteRecursively(tempDir)
            // Drop the manga folder again when this download was the only thing in it.
            if (index.byKey[manga.key()]?.folder != mangaFolder) runCatching { Files.delete(mangaFolder) }
        }
    }

    // ---- internals (call with the lock held unless noted) ----

    private fun publish(manga: Collection<SavedManga>) {
        val sorted = manga.sortedWith(
            compareBy<SavedManga, String>(String.CASE_INSENSITIVE_ORDER) { it.manga.title }.thenBy { it.folder.toString() },
        )
        val next = Index(sorted)
        index = next
        _state.value = LibraryState(next.visible, loaded = true)
    }

    private fun readPageOf(entry: Pair<SavedManga, SavedChapter>?, chapterId: String, index: Int): ByteArray {
        val (saved, chapter) = entry ?: throw IOException("Chapter $chapterId is not saved")
        fun file(): Path {
            val files = validPageFiles(saved, chapter) ?: throw IOException("Chapter $chapterId is not saved")
            return files.getOrNull(index) ?: throw IOException("Page ${index + 1} of chapter $chapterId is not saved")
        }
        return try {
            Files.readAllBytes(file())
        } catch (_: java.nio.file.NoSuchFileException) {
            // Deleted between the listing and the read: the second listing drops the chapter.
            Files.readAllBytes(file())
        }
    }

    /**
     * Page files of a chapter when the folder still holds exactly the pages that were saved, else null. No lock needed.
     * Throws [IOException] when that cannot be said, such as when the process has too many files open.
     */
    private fun listValid(saved: SavedManga, chapter: SavedChapter): List<Path>? {
        val dir = chapterFolder(saved.folder, chapter.folderName) ?: return null
        return listPageFiles(dir)?.takeIf { it.isNotEmpty() && it.size == chapter.pageCount }
    }

    /**
     * Page files of a saved chapter, or null after dropping the chapter from the index and [state]
     * because its folder or some of its pages are gone. Also null, and nothing is dropped, when the disk
     * does not say. Takes the lock only on the failure path.
     */
    private fun validPageFiles(saved: SavedManga, chapter: SavedChapter): List<Path>? = try {
        existingPageFiles(saved, chapter)
    } catch (_: IOException) {
        null
    }

    private fun existingPageFiles(saved: SavedManga, chapter: SavedChapter): List<Path>? {
        listValid(saved, chapter)?.let { return it }
        synchronized(lock) {
            // Look again under the lock: a commit or a removal may have run meanwhile.
            val key = saved.manga.key()
            val current = index.byKey[key] ?: return null
            val now = index.chapters[key]?.get(chapter.chapter.id) ?: return null
            listValid(current, now)?.let { return it }
            val kept = current.chapters.filterNot { it.chapter.id == now.chapter.id }
            if (kept.isEmpty()) {
                publish(index.all.filterNot { it.manga.key() == key })
            } else {
                val updated = withChapters(current, kept)
                publish(index.all.map { if (it.manga.key() == key) updated else it })
            }
            return null
        }
    }

    private fun removeChaptersLocked(saved: SavedManga, chapterIds: Collection<String>) {
        val key = saved.manga.key()
        val ids = chapterIds.toSet()
        val (removed, kept) = saved.chapters.partition { it.chapter.id in ids }
        if (removed.isEmpty()) return
        removed.forEach { chapter -> chapterFolder(saved.folder, chapter.folderName)?.let(::deleteRecursively) }
        val removedIds = removed.mapTo(HashSet()) { it.chapter.id }
        if (kept.isEmpty()) {
            // Entries that could not be read keep their manga.json.
            val rest = runCatching { otherEntries(saved, removedIds) }.getOrNull()
            if (rest?.isEmpty() == true) deleteMangaFiles(saved) else runCatching { writeMetadata(saved.copy(chapters = kept), removedIds) }
            publish(index.all.filterNot { it.manga.key() == key })
        } else {
            val updated = withChapters(saved, kept)
            runCatching { writeMetadata(updated, removedIds) }
            publish(index.all.map { if (it.manga.key() == key) updated else it })
        }
    }

    private fun removeMangaLocked(key: MangaKey) {
        // Writers of this manga may no longer commit.
        openWriters.values.removeIf { it == key }
        val saved = index.byKey[key] ?: return
        val listed = runCatching { readDocument(saved.folder)?.entries() }.getOrNull().orEmpty().mapNotNull { (it as? JsonObject)?.string("folder") }
        (saved.chapters.map { it.folderName } + listed).distinct().forEach { name -> chapterFolder(saved.folder, name)?.let(::deleteRecursively) }
        deleteMangaFiles(saved)
        publish(index.all.filterNot { it.manga.key() == key })
    }

    private fun saveCoverLocked(saved: SavedManga, bytes: ByteArray) {
        if (bytes.isEmpty() || !acceptsCover(bytes)) return
        val key = saved.manga.key()
        val cover = saved.folder.resolve(COVER_FILE)
        val written = runCatching {
            val temp = saved.folder.resolve(".$COVER_FILE.tmp")
            Files.write(temp, bytes)
            moveReplacing(temp, cover)
        }.isSuccess
        if (!written) return
        val updated = withChapters(saved.copy(coverPath = cover), saved.chapters)
        publish(index.all.map { if (it.manga.key() == key) updated else it })
    }

    private fun withChapters(saved: SavedManga, chapters: List<SavedChapter>): SavedManga {
        val sorted = chapters.sortedWith(compareBy<SavedChapter> { it.chapter.number }.thenBy { it.chapter.name })
        val coverSize = saved.coverPath?.let { runCatching { Files.size(it) }.getOrNull() } ?: 0L
        return saved.copy(chapters = sorted, sizeBytes = sorted.sumOf { it.sizeBytes } + coverSize)
    }

    private fun resolveMangaFolder(manga: Manga): Path {
        val key = manga.key()
        index.byKey[key]?.let { return it.folder }
        // Its first chapter may still be downloading: reuse that folder.
        openWriters.entries.firstOrNull { it.value == key }?.let { return it.key.parent }
        val name = uniqueName(sanitiseFileName(manga.title)) { candidate ->
            val folder = root.resolve(candidate)
            // A folder is taken when its manga.json, or a download in progress, belongs to a different manga, or
            // when that cannot be said.
            (ownsRoot && Files.isSymbolicLink(folder)) ||
                openWriters.any { (temp, owner) -> owner != key && temp.parent == folder } ||
                runCatching { readDocument(folder)?.let { it.key() != key } ?: false }.getOrDefault(true)
        }
        val folder = root.resolve(name)
        // Not read at the last scan, such as when the process had too many files open: its chapters are still there.
        runCatching { scanMangaFolder(folder) }.getOrNull()?.takeIf { it.manga.key() == key }?.let { publish(index.all + it) }
        return folder
    }

    /**
     * manga.json of [folder], or null when there is none. Throws when there is one that cannot be read or that a newer
     * Shiori wrote: then nothing in the folder is understood, and nothing may be changed or deleted.
     */
    private fun readDocument(folder: Path): JsonObject? {
        val file = folder.resolve(METADATA_FILE)
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return null
        val document = try {
            json.parseToJsonElement(file.readText()).jsonObject
        } catch (error: IllegalArgumentException) {
            throw IOException("$file cannot be read", error)
        }
        if ((document.string("version") ?: "1") != "1") throw IOException("$file was written by a newer Shiori")
        return document
    }

    private fun JsonObject.key() = MangaKey(string("id") ?: "", string("sourceId") ?: "", string("url") ?: "")

    private fun JsonObject.entries(): List<JsonElement> = (this["chapters"] as? JsonArray).orEmpty()

    private fun listedFolder(mangaFolder: Path, chapterId: String): String? =
        readDocument(mangaFolder)?.entries().orEmpty().firstOrNull { (it as? JsonObject)?.string("id") == chapterId }
            ?.let { (it as JsonObject).string("folder") }?.takeIf { chapterFolder(mangaFolder, it) != null }

    /** Whether the chapter of this entry is certainly not there any more. */
    private fun isGone(mangaFolder: Path, entry: JsonElement): Boolean = try {
        val fields = entry as? JsonObject
        val dir = fields?.string("folder")?.let { chapterFolder(mangaFolder, it) }
        val stored = fields?.string("pages")?.toIntOrNull()
        if (dir == null || fields.string("id") == null) {
            false
        } else {
            listPageFiles(dir).let { it == null || it.isEmpty() || (stored != null && it.size != stored) }
        }
    } catch (_: IOException) {
        false
    }

    private fun scanMangaFolder(folder: Path): SavedManga? {
        if (!folder.isDirectory() || folder.name.startsWith(".")) return null
        val isLink = Files.isSymbolicLink(folder)
        if (isLink && ownsRoot) return null
        // Remove temp folders left behind by a crash; skip ones a download is writing right now.
        if (!isLink) {
            runCatching {
                Files.newDirectoryStream(folder, "$TEMP_PREFIX*").use { stream ->
                    stream.filter { it !in activeTempDirs && tempName.matches(it.name) }.forEach(::deleteRecursively)
                }
            }
        }
        val obj = readDocument(folder)
        if (ownsRoot) cleanUp(folder, obj)
        if (obj == null) return null
        val manga = Manga(
            id = obj.string("id") ?: return null,
            sourceId = obj.string("sourceId") ?: "",
            title = obj.string("title") ?: folder.name,
            author = obj.string("author"),
            description = obj.string("description"),
            coverUrl = obj.string("coverUrl"),
            url = obj.string("url") ?: "",
        )
        val chapters = obj.entries().mapNotNull { element ->
            runCatching {
                val entry = element.jsonObject
                val folderName = entry.string("folder") ?: return@runCatching null
                val storedPages = entry.string("pages")?.toIntOrNull()
                val chapterDir = chapterFolder(folder, folderName) ?: return@runCatching null
                val pages = try {
                    listPageFiles(chapterDir)?.size ?: 0
                } catch (error: IOException) {
                    // The disk does not say: what is listed counts until it does.
                    storedPages ?: throw error
                }
                // Pages added or deleted outside the app: the chapter is not saved any more.
                if (pages == 0 || (storedPages != null && storedPages != pages)) return@runCatching null
                SavedChapter(
                    chapter = Chapter(
                        id = entry.string("id") ?: return@runCatching null,
                        mangaId = manga.id,
                        number = entry.string("number")?.toDoubleOrNull() ?: -1.0,
                        name = entry.string("name") ?: folderName,
                        scanlator = entry.string("scanlator"),
                        pageCount = entry.string("pageCount")?.toIntOrNull(),
                        uploadDate = entry.string("uploadDate")?.toLongOrNull()?.let(Instant::ofEpochMilli),
                    ),
                    pageCount = pages,
                    sizeBytes = entry.string("sizeBytes")?.toLongOrNull() ?: 0L,
                    folderName = folderName,
                )
            }.getOrNull()
        }.distinctBy { it.chapter.id }
        if (chapters.isEmpty()) return null
        val cover = folder.resolve(COVER_FILE).takeIf { it.isRegularFile() }
        return withChapters(SavedManga(manga, cover, emptyList(), 0, folder), chapters)
    }

    /** Keeps what manga.json lists besides, unless it was removed or is certainly gone: it may only have been unreadable. */
    private fun writeMetadata(saved: SavedManga, removedIds: Set<String> = emptySet()) {
        val manga = saved.manga
        val kept = otherEntries(saved, removedIds)
        val document = buildJsonObject {
            put("version", JsonPrimitive(1))
            put("id", JsonPrimitive(manga.id))
            put("sourceId", JsonPrimitive(manga.sourceId))
            put("title", JsonPrimitive(manga.title))
            put("author", manga.author.toJson())
            put("description", manga.description.toJson())
            put("coverUrl", manga.coverUrl.toJson())
            put("url", JsonPrimitive(manga.url))
            put("chapters", buildJsonArray {
                saved.chapters.forEach { entry ->
                    val chapter = entry.chapter
                    add(buildJsonObject {
                        put("id", JsonPrimitive(chapter.id))
                        put("mangaId", JsonPrimitive(chapter.mangaId))
                        put("number", JsonPrimitive(chapter.number))
                        put("name", JsonPrimitive(chapter.name))
                        put("scanlator", chapter.scanlator.toJson())
                        put("pageCount", chapter.pageCount?.let { JsonPrimitive(it) } ?: JsonNull)
                        put("uploadDate", chapter.uploadDate?.let { JsonPrimitive(it.toEpochMilli()) } ?: JsonNull)
                        put("folder", JsonPrimitive(entry.folderName))
                        put("pages", JsonPrimitive(entry.pageCount))
                        put("sizeBytes", JsonPrimitive(entry.sizeBytes))
                    })
                }
                kept.forEach { add(it) }
            })
        }
        val temp = saved.folder.resolve(".$METADATA_FILE.tmp")
        temp.writeText(json.encodeToString(JsonElement.serializer(), document))
        if (ownsRoot) forceToDisk(temp)
        moveReplacing(temp, saved.folder.resolve(METADATA_FILE))
        if (ownsRoot) forceToDisk(saved.folder)
    }

    private fun otherEntries(saved: SavedManga, removedIds: Set<String>): List<JsonElement> {
        val written = saved.chapters.mapTo(HashSet(removedIds)) { it.chapter.id }
        return readDocument(saved.folder)?.entries().orEmpty()
            .filterNot { (it as? JsonObject)?.string("id") in written || isGone(saved.folder, it) }
    }

    /** Deletes what a crash left unlisted, when manga.json ([document]) is understood to the last entry. */
    private fun cleanUp(folder: Path, document: JsonObject?) {
        if (document == null) return cleanUpUnlisted(folder)
        if (document.string("version") != "1" || document.string("id") == null) return
        val entries = document["chapters"] as? JsonArray ?: return
        val listed = entries.map { element ->
            val entry = element as? JsonObject ?: return
            if (entry.string("id") == null) return
            entry.string("folder")?.takeIf { chapterFolder(folder, it) != null } ?: return
        }
        if (listed.isNotEmpty()) deleteUnlisted(folder, listed.toSet())
    }

    /** Without a manga.json, a crash during a first chapter's commit leaves one folder. More is something else. */
    private fun cleanUpUnlisted(folder: Path) {
        val folders = runCatching { Files.newDirectoryStream(folder).use { it.count { file -> file.isDirectory() && file !in activeTempDirs } } }
        if ((folders.getOrNull() ?: return) <= 1) deleteUnlisted(folder, emptySet())
    }

    /** Deletes the folders that are not [listed], then [folder] itself when it is empty. */
    private fun deleteUnlisted(folder: Path, listed: Set<String>) {
        runCatching {
            Files.newDirectoryStream(folder).use { stream ->
                stream.filter { it !in activeTempDirs && it.name !in listed && it.isDirectory() }.forEach(::deleteRecursively)
            }
            if (listed.isEmpty() && activeTempDirs.none { it.parent == folder }) {
                Files.deleteIfExists(folder.resolve(".$METADATA_FILE.tmp"))
                Files.deleteIfExists(folder.resolve(".$COVER_FILE.tmp"))
                Files.delete(folder)
            }
        }
    }

    /** Removes only the files Shiori created, then the folder when nothing else is in it. */
    private fun deleteMangaFiles(saved: SavedManga) {
        runCatching { Files.deleteIfExists(saved.folder.resolve(METADATA_FILE)) }
        runCatching { Files.deleteIfExists(saved.folder.resolve(COVER_FILE)) }
        if (ownsRoot) {
            runCatching { Files.deleteIfExists(saved.folder.resolve(".$METADATA_FILE.tmp")) }
            runCatching { Files.deleteIfExists(saved.folder.resolve(".$COVER_FILE.tmp")) }
        }
        systemFileNames.forEach { name -> runCatching { Files.deleteIfExists(saved.folder.resolve(name)) } }
        runCatching { Files.delete(saved.folder) }
    }

    /** Resolves a chapter folder and refuses names that would escape the manga folder. */
    private fun chapterFolder(mangaFolder: Path, folderName: String): Path? {
        if (folderName.isBlank()) return null
        val resolved = mangaFolder.resolve(folderName).normalize()
        return resolved.takeIf { it.parent == mangaFolder.normalize() }
    }

    private companion object {
        const val METADATA_FILE = "manga.json"
        const val COVER_FILE = "cover.jpg"
        const val TEMP_PREFIX = ".tmp-"
        val tempName = Regex("""\.tmp-[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}""")
        val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    }
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private fun String?.toJson(): JsonElement = if (this == null) JsonNull else JsonPrimitive(this)

/** What makes a saved manga the same manga: engine row ids alone are reused after its database is wiped. */
private data class MangaKey(val id: String, val sourceId: String, val url: String)

private fun Manga.key(): MangaKey = MangaKey(id, sourceId, url)

/** True when both are the same manga: id, sourceId and url all match. */
internal fun Manga.isSameMangaAs(other: Manga): Boolean = key() == other.key()

private fun SavedManga?.chapterIds(): Set<String> =
    this?.chapters?.mapTo(LinkedHashSet()) { it.chapter.id } ?: emptySet()

private fun List<Path>.asPages(): List<Page> = mapIndexed { index, file -> Page(index, file.toUri().toString()) }

/** Immutable snapshot of the library. [all] is sorted by title. */
private class Index(val all: List<SavedManga> = emptyList()) {
    val byKey: Map<MangaKey, SavedManga> = all.associateBy { it.manga.key() }
    /** One manga per id: what [LibraryState] and the id-only lookups see. */
    val visible: List<SavedManga> = all.distinctBy { it.manga.id }
    val byMangaId: Map<String, SavedManga> = visible.associateBy { it.manga.id }
    val chapters: Map<MangaKey, Map<String, SavedChapter>> =
        all.associate { saved -> saved.manga.key() to saved.chapters.associateBy { it.chapter.id } }
    val byChapterId: Map<String, Pair<SavedManga, SavedChapter>> = buildMap {
        (visible + all).forEach { saved -> saved.chapters.forEach { putIfAbsent(it.chapter.id, saved to it) } }
    }

    fun entry(mangaId: String, chapterId: String): Pair<SavedManga, SavedChapter>? {
        val saved = byMangaId[mangaId] ?: return null
        val chapter = chapters[saved.manga.key()]?.get(chapterId) ?: return null
        return saved to chapter
    }

    fun entry(manga: Manga, chapter: Chapter): Pair<SavedManga, SavedChapter>? {
        val key = manga.key()
        val saved = byKey[key] ?: return null
        val entry = chapters[key]?.get(chapter.id)?.takeIf { it.chapter.number == chapter.number } ?: return null
        return saved to entry
    }
}

private val pageFileName = Regex("""^(\d+)\.(jpg|jpeg|png|gif|webp|avif|heic|jxl)$""", RegexOption.IGNORE_CASE)

/**
 * Page images only (`<digits>.<image extension>`), ordered by their number; null when the folder does not exist.
 * Throws [IOException] when it cannot be listed, which says nothing about what is in it.
 */
private fun listPageFiles(chapterDir: Path): List<Path>? {
    if (Files.notExists(chapterDir, LinkOption.NOFOLLOW_LINKS) || Files.isRegularFile(chapterDir)) return null
    return try {
        Files.newDirectoryStream(chapterDir).use { stream ->
            stream.mapNotNull { file ->
                val match = pageFileName.matchEntire(file.name) ?: return@mapNotNull null
                if (!Files.readAttributes(file, BasicFileAttributes::class.java).isRegularFile) return@mapNotNull null
                match.groupValues[1].toBigInteger() to file
            }.sortedWith(compareBy({ it.first }, { it.second.name })).map { it.second }
        }
    } catch (error: DirectoryIteratorException) {
        throw error.cause ?: IOException(error)
    }
}

private fun moveReplacing(from: Path, to: Path) {
    try {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
    }
}

/** Best effort: some file systems cannot sync a folder. */
private fun forceToDisk(path: Path) {
    runCatching { FileChannel.open(path, StandardOpenOption.READ).use { it.force(true) } }
}

private fun deleteRecursively(path: Path) {
    runCatching {
        if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return
        Files.walk(path).use { walk ->
            walk.sorted(Comparator.reverseOrder()).forEach { runCatching { Files.deleteIfExists(it) } }
        }
    }
}

/** First of `base`, `base (2)`, `base (3)`... that [taken] does not reject. */
private fun uniqueName(base: String, taken: (String) -> Boolean): String {
    if (!taken(base)) return base
    var suffix = 2
    while (taken("$base ($suffix)")) suffix++
    return "$base ($suffix)"
}

/** A file or folder name that is valid on macOS and Linux (and harmless on Windows shares). */
fun sanitiseFileName(raw: String, maxLength: Int = 80): String {
    val cleaned = raw
        .map { if (it in "/\\:*?\"<>|" || it.isISOControl()) ' ' else it }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        // Together: "./.hidden" must not become a hidden folder, which the library would never list.
        .trimStart { it == '.' || it.isWhitespace() }
        .take(maxLength)
        // Cutting can split a surrogate pair; half a character is not a valid file name.
        .let { if (it.isNotEmpty() && it.last().isHighSurrogate()) it.dropLast(1) else it }
        .trimEnd { it == '.' || it.isWhitespace() }
    return cleaned.ifEmpty { "Untitled" }
}

/** `0012 Name` or `0012.5 Name`, so folders sort in reading order. */
internal fun chapterFolderName(chapter: Chapter): String {
    val number = chapter.number.takeIf { it.isFinite() && it >= 0 } ?: 0.0
    val whole = number.toLong()
    val fraction = number - whole
    val prefix = if (fraction < 1e-6) {
        "%04d".format(Locale.ROOT, whole)
    } else {
        "%04d".format(Locale.ROOT, whole) + "." + "%.3f".format(Locale.ROOT, fraction).substringAfter('.').trimEnd('0').ifEmpty { "0" }
    }
    val name = sanitiseFileName(chapter.name, maxLength = 70)
    return "$prefix $name"
}

/** Extension from the image's magic bytes; jpg when unknown. */
internal fun imageExtension(bytes: ByteArray): String = imageExtensionOrNull(bytes) ?: "jpg"

/** Extension from the image's magic bytes, or null when [bytes] do not start like an image. */
fun imageExtensionOrNull(bytes: ByteArray): String? {
    fun at(index: Int): Int = if (index < bytes.size) bytes[index].toInt() and 0xFF else -1
    fun ascii(offset: Int, text: String): Boolean = text.indices.all { at(offset + it) == text[it].code }
    return when {
        at(0) == 0x89 && ascii(1, "PNG") -> "png"
        ascii(0, "GIF8") -> "gif"
        ascii(0, "RIFF") && ascii(8, "WEBP") -> "webp"
        ascii(4, "ftypavif") || ascii(4, "ftypavis") -> "avif"
        ascii(4, "ftypheic") || ascii(4, "ftypheix") || ascii(4, "ftypmif1") -> "heic"
        at(0) == 0xFF && at(1) == 0x0A -> "jxl"
        at(0) == 0xFF && at(1) == 0xD8 -> "jpg"
        else -> null
    }
}
