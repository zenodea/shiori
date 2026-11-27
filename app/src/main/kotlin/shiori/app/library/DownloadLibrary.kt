package shiori.app.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name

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

/** `~/Documents/Shiori` on both macOS and Linux. */
fun defaultLibraryDirectory(): Path =
    Paths.get(System.getProperty("user.home"), "Documents", "Shiori")

/**
 * Chapters saved on disk under [root]:
 * `<root>/<manga title>/manga.json`, `cover.jpg`, and `<number> <chapter name>/001.jpg ...`.
 *
 * All methods are thread-safe. Methods that are not `suspend` touch the disk, so call the
 * mutating ones ([rescan], [removeChapters], [removeManga]) off the UI thread.
 * Lookups ([isSaved], [savedChapterIds], [savedManga], [pageCount], [folderFor]) only read memory.
 */
class DownloadLibrary(val root: Path = defaultLibraryDirectory()) {
    private val lock = Any()
    private val activeTempDirs = ConcurrentHashMap.newKeySet<Path>()
    private val pageFileCache = ConcurrentHashMap<String, List<Path>>()
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()

    @Volatile private var byMangaId: Map<String, SavedManga> = emptyMap()
    @Volatile private var byChapterId: Map<String, Pair<SavedManga, SavedChapter>> = emptyMap()

    init {
        thread(isDaemon = true, name = "shiori-library-scan") { rescan() }
    }

    /** Suspends until the first scan has finished. */
    suspend fun awaitLoaded() {
        state.first { it.loaded }
    }

    /** Re-reads the library folder from disk. Blocking. */
    fun rescan() {
        synchronized(lock) {
            val found = LinkedHashMap<String, SavedManga>()
            try {
                if (root.isDirectory()) {
                    Files.newDirectoryStream(root).use { stream ->
                        for (folder in stream) {
                            val scanned = runCatching { scanMangaFolder(folder) }.getOrNull() ?: continue
                            // Two folders claiming the same manga: keep the one with more chapters.
                            val existing = found[scanned.manga.id]
                            if (existing == null || existing.chapters.size < scanned.chapters.size) {
                                found[scanned.manga.id] = scanned
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // An unreadable root is an empty library.
            }
            pageFileCache.clear()
            publish(found.values.toList())
        }
    }

    fun isSaved(mangaId: String, chapterId: String): Boolean =
        byChapterId[chapterId]?.first?.manga?.id == mangaId

    fun savedChapterIds(mangaId: String): Set<String> =
        byMangaId[mangaId]?.chapters?.mapTo(LinkedHashSet()) { it.chapter.id } ?: emptySet()

    fun savedManga(mangaId: String): SavedManga? = byMangaId[mangaId]

    /** Saved chapter looked up by chapter id alone (chapter ids are unique across manga). */
    fun savedChapter(chapterId: String): SavedChapter? = byChapterId[chapterId]?.second

    /** Manga that owns a saved chapter, or null when the chapter is not saved. */
    fun mangaForChapter(chapterId: String): SavedManga? = byChapterId[chapterId]?.first

    /** Number of saved pages, or 0 when the chapter is not saved. */
    fun pageCount(mangaId: String, chapterId: String): Int =
        byChapterId[chapterId]?.takeIf { it.first.manga.id == mangaId }?.second?.pageCount ?: 0

    fun folderFor(mangaId: String): Path? = byMangaId[mangaId]?.folder

    /** Reads one saved page. [index] is zero-based. Throws [IOException] when it is not on disk. */
    suspend fun readPage(mangaId: String, chapterId: String, index: Int): ByteArray = withContext(Dispatchers.IO) {
        if (!isSaved(mangaId, chapterId)) throw IOException("Chapter $chapterId is not saved")
        val files = pageFiles(chapterId) ?: throw IOException("Chapter $chapterId is not saved")
        val file = files.getOrNull(index) ?: throw IOException("Page ${index + 1} of chapter $chapterId is not saved")
        Files.readAllBytes(file)
    }

    /** Saved page files in reading order, or null when the chapter is not saved. Reads the disk once, then caches. */
    fun pageFiles(chapterId: String): List<Path>? {
        pageFileCache[chapterId]?.let { return it }
        val (manga, chapter) = byChapterId[chapterId] ?: return null
        val files = runCatching { listPageFiles(manga.folder.resolve(chapter.folderName)) }.getOrNull() ?: return null
        pageFileCache[chapterId] = files
        // A removal may have raced with the listing above.
        if (byChapterId[chapterId] == null) pageFileCache.remove(chapterId)
        return files
    }

    /** Saved pages as engine [Page]s whose imageUrl is a `file:` URI, or null when the chapter is not saved. */
    fun localPages(chapterId: String): List<Page>? =
        pageFiles(chapterId)?.takeIf { it.isNotEmpty() }
            ?.mapIndexed { index, file -> Page(index, file.toUri().toString()) }

    /** Deletes the given chapters. Removes the whole manga when none are left. Blocking. */
    fun removeChapters(mangaId: String, chapterIds: Collection<String>) {
        synchronized(lock) {
            val saved = byMangaId[mangaId] ?: return
            val ids = chapterIds.toSet()
            val (removed, kept) = saved.chapters.partition { it.chapter.id in ids }
            if (removed.isEmpty()) return
            removed.forEach { chapter ->
                pageFileCache.remove(chapter.chapter.id)
                chapterFolder(saved.folder, chapter.folderName)?.let(::deleteRecursively)
            }
            if (kept.isEmpty()) {
                deleteMangaFiles(saved)
                publish(byMangaId.values.filterNot { it.manga.id == mangaId })
            } else {
                val updated = withChapters(saved, kept)
                runCatching { writeMetadata(updated) }
                publish(byMangaId.values.map { if (it.manga.id == mangaId) updated else it })
            }
        }
    }

    /** Deletes every saved chapter, the cover and manga.json of a manga. Blocking. */
    fun removeManga(mangaId: String) {
        synchronized(lock) {
            val saved = byMangaId[mangaId] ?: return
            saved.chapters.forEach { chapter ->
                pageFileCache.remove(chapter.chapter.id)
                chapterFolder(saved.folder, chapter.folderName)?.let(::deleteRecursively)
            }
            deleteMangaFiles(saved)
            publish(byMangaId.values.filterNot { it.manga.id == mangaId })
        }
    }

    /** True when a cover file exists for this manga. */
    fun hasCover(mangaId: String): Boolean = byMangaId[mangaId]?.coverPath != null

    /** Writes `cover.jpg` for a manga that already has at least one saved chapter. Best effort, blocking. */
    fun saveCover(mangaId: String, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        synchronized(lock) {
            val saved = byMangaId[mangaId] ?: return
            val cover = saved.folder.resolve(COVER_FILE)
            val written = runCatching {
                val temp = saved.folder.resolve(".$COVER_FILE.tmp")
                Files.write(temp, bytes)
                moveReplacing(temp, cover)
            }.isSuccess
            if (!written) return
            val updated = withChapters(saved.copy(coverPath = cover), saved.chapters)
            publish(byMangaId.values.map { if (it.manga.id == mangaId) updated else it })
        }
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
            val name = "%03d.%s".format(index + 1, imageExtension(bytes))
            Files.write(tempDir.resolve(name), bytes)
            written[index] = bytes.size.toLong()
        }

        /** Moves the chapter into place and records it in manga.json. Blocking. */
        fun commit(): SavedChapter {
            synchronized(lock) {
                try {
                    if (written.isEmpty()) throw IOException("No pages were downloaded for ${chapter.name}")
                    val current = byMangaId[manga.id]?.takeIf { it.folder == mangaFolder }
                    val previous = current?.chapters?.firstOrNull { it.chapter.id == chapter.id }
                    val usedNames = current?.chapters.orEmpty()
                        .filter { it.chapter.id != chapter.id }
                        .mapTo(HashSet()) { it.folderName.lowercase() }
                    val folderName = previous?.folderName?.takeIf { it.isNotEmpty() }
                        ?: uniqueName(chapterFolderName(chapter)) { it.lowercase() in usedNames }
                    val target = mangaFolder.resolve(folderName)
                    // Anything already at the target is an unlisted leftover or the copy being replaced.
                    if (Files.exists(target)) deleteRecursively(target)
                    pageFileCache.remove(chapter.id)
                    try {
                        Files.move(tempDir, target, StandardCopyOption.ATOMIC_MOVE)
                    } catch (_: AtomicMoveNotSupportedException) {
                        Files.move(tempDir, target)
                    }
                    val saved = SavedChapter(chapter, written.size, written.values.sum(), folderName)
                    val chapters = current?.chapters.orEmpty().filter { it.chapter.id != chapter.id } + saved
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
                    publish(byMangaId.values.filterNot { it.manga.id == manga.id } + updated)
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
                activeTempDirs.remove(tempDir)
            }
        }

        private fun cleanUp() {
            deleteRecursively(tempDir)
            // Drop the manga folder again when this download was the only thing in it.
            if (byMangaId[manga.id]?.folder != mangaFolder) runCatching { Files.delete(mangaFolder) }
        }
    }

    // ---- internals (call with the lock held unless noted) ----

    private fun publish(manga: Collection<SavedManga>) {
        val sorted = manga.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.manga.title })
        byMangaId = sorted.associateBy { it.manga.id }
        byChapterId = buildMap {
            sorted.forEach { saved -> saved.chapters.forEach { put(it.chapter.id, saved to it) } }
        }
        _state.value = LibraryState(sorted, loaded = true)
    }

    private fun withChapters(saved: SavedManga, chapters: List<SavedChapter>): SavedManga {
        val sorted = chapters.sortedWith(compareBy<SavedChapter> { it.chapter.number }.thenBy { it.chapter.name })
        val coverSize = saved.coverPath?.let { runCatching { Files.size(it) }.getOrNull() } ?: 0L
        return saved.copy(chapters = sorted, sizeBytes = sorted.sumOf { it.sizeBytes } + coverSize)
    }

    private fun resolveMangaFolder(manga: Manga): Path {
        byMangaId[manga.id]?.let { return it.folder }
        val name = uniqueName(sanitiseFileName(manga.title)) { candidate ->
            val metadata = root.resolve(candidate).resolve(METADATA_FILE)
            // A folder is taken only when its manga.json belongs to a different manga.
            metadata.isRegularFile() && runCatching {
                json.parseToJsonElement(Files.readString(metadata)).jsonObject.string("id")
            }.getOrNull() != manga.id
        }
        return root.resolve(name)
    }

    private fun scanMangaFolder(folder: Path): SavedManga? {
        if (!folder.isDirectory() || folder.name.startsWith(".")) return null
        // Remove temp folders left behind by a crash; skip ones a download is writing right now.
        runCatching {
            Files.newDirectoryStream(folder, "$TEMP_PREFIX*").use { stream ->
                stream.filter { it !in activeTempDirs }.forEach(::deleteRecursively)
            }
        }
        val metadata = folder.resolve(METADATA_FILE)
        if (!metadata.isRegularFile()) return null
        val obj = json.parseToJsonElement(Files.readString(metadata)).jsonObject
        val manga = Manga(
            id = obj.string("id") ?: return null,
            sourceId = obj.string("sourceId") ?: "",
            title = obj.string("title") ?: folder.name,
            author = obj.string("author"),
            description = obj.string("description"),
            coverUrl = obj.string("coverUrl"),
            url = obj.string("url") ?: "",
        )
        val chapters = (obj["chapters"] as? kotlinx.serialization.json.JsonArray).orEmpty().mapNotNull { element ->
            runCatching {
                val entry = element.jsonObject
                val folderName = entry.string("folder") ?: return@runCatching null
                val chapterDir = chapterFolder(folder, folderName)?.takeIf { it.isDirectory() } ?: return@runCatching null
                val pages = listPageFiles(chapterDir).size
                if (pages == 0) return@runCatching null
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

    private fun writeMetadata(saved: SavedManga) {
        val manga = saved.manga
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
            })
        }
        val temp = saved.folder.resolve(".$METADATA_FILE.tmp")
        Files.writeString(temp, json.encodeToString(JsonElement.serializer(), document))
        moveReplacing(temp, saved.folder.resolve(METADATA_FILE))
    }

    /** Removes only the files Shiori created, then the folder when nothing else is in it. */
    private fun deleteMangaFiles(saved: SavedManga) {
        runCatching { Files.deleteIfExists(saved.folder.resolve(METADATA_FILE)) }
        runCatching { Files.deleteIfExists(saved.folder.resolve(COVER_FILE)) }
        runCatching { Files.deleteIfExists(saved.folder.resolve(".DS_Store")) }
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
        val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    }
}

private fun JsonObject.string(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

private fun String?.toJson(): JsonElement = if (this == null) JsonNull else JsonPrimitive(this)

private fun listPageFiles(chapterDir: Path): List<Path> =
    Files.newDirectoryStream(chapterDir).use { stream ->
        stream.filter { !it.name.startsWith(".") && it.isRegularFile() }.sortedBy { it.name }
    }

private fun moveReplacing(from: Path, to: Path) {
    try {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
    }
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
internal fun sanitiseFileName(raw: String, maxLength: Int = 80): String {
    val cleaned = raw
        .map { if (it in "/\\:*?\"<>|" || it.isISOControl()) ' ' else it }
        .joinToString("")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimStart('.')
        .take(maxLength)
        .trim()
        .trimEnd('.')
        .trim()
    return cleaned.ifEmpty { "Untitled" }
}

/** `0012 Name` or `0012.5 Name`, so folders sort in reading order. */
internal fun chapterFolderName(chapter: Chapter): String {
    val number = chapter.number.takeIf { it.isFinite() && it >= 0 } ?: 0.0
    val whole = number.toLong()
    val fraction = number - whole
    val prefix = if (fraction < 1e-6) {
        "%04d".format(whole)
    } else {
        "%04d".format(whole) + "." + "%.3f".format(java.util.Locale.ROOT, fraction).substringAfter('.').trimEnd('0').ifEmpty { "0" }
    }
    val name = sanitiseFileName(chapter.name, maxLength = 70)
    return "$prefix $name"
}

/** Extension from the image's magic bytes; jpg when unknown. */
internal fun imageExtension(bytes: ByteArray): String {
    fun at(index: Int): Int = if (index < bytes.size) bytes[index].toInt() and 0xFF else -1
    fun ascii(offset: Int, text: String): Boolean = text.indices.all { at(offset + it) == text[it].code }
    return when {
        at(0) == 0x89 && ascii(1, "PNG") -> "png"
        ascii(0, "GIF8") -> "gif"
        ascii(0, "RIFF") && ascii(8, "WEBP") -> "webp"
        ascii(4, "ftypavif") || ascii(4, "ftypavis") -> "avif"
        ascii(4, "ftypheic") || ascii(4, "ftypheix") || ascii(4, "ftypmif1") -> "heic"
        at(0) == 0xFF && at(1) == 0x0A -> "jxl"
        else -> "jpg"
    }
}
