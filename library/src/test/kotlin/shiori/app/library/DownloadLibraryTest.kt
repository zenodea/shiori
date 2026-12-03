package shiori.app.library

import kotlinx.coroutines.runBlocking
import shiori.core.Chapter
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.Locale
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadLibraryTest {
    @TempDir lateinit var root: Path

    private fun library(systemFileNames: Set<String> = emptySet()) =
        DownloadLibrary(root, systemFileNames).also { runBlocking { it.awaitLoaded() } }

    @Test fun `a committed chapter is visible, readable and survives a restart`() = runBlocking<Unit> {
        val library = library()
        library.save(manga(), chapter(1))
        library.saveCover(manga(), png)

        assertTrue(library.isSaved(manga(), chapter(1)))
        assertContentEquals(jpeg, library.readPage(manga(), chapter(1), 1))

        val reopened = library()
        val saved = reopened.state.value.manga.single()
        assertEquals("Harbor", saved.manga.title)
        assertEquals(2, saved.chapters.single().pageCount)
        assertTrue(reopened.hasCover(manga()))
        assertEquals(listOf("001.jpg", "002.jpg"), reopened.pageFiles("m1-c1")!!.map { it.name })
    }

    @Test fun `nothing is visible before commit and an aborted chapter leaves no files`() {
        val library = library()
        val writer = library.openChapterWriter(manga(), chapter(1))
        writer.writePage(0, jpeg)
        assertFalse(library.isSaved(manga(), chapter(1)))
        writer.abort()
        assertTrue(root.listDirectoryEntries().isEmpty())
    }

    @Test fun `an incomplete chapter is refused`() {
        val library = library()
        val writer = library.openChapterWriter(manga(), chapter(1))
        writer.writePage(0, jpeg)
        writer.writePage(2, jpeg)
        assertFailsWith<IOException> { writer.commit(3) }
        assertFalse(library.isSaved(manga(), chapter(1)))
    }

    @Test fun `temp folders left by a crash are removed on the next start`() {
        library().save(manga(), chapter(1))
        val leftover = Files.createDirectory(root.resolve("Harbor").resolve(".tmp-${UUID.randomUUID()}"))
        library()
        assertFalse(leftover.exists())
    }

    @Test fun `a library that owns its folder removes what a crash left unlisted`() {
        owned().save(manga(), chapter(1))
        // Killed between moving the chapter into place and listing it.
        val unlisted = Files.createDirectory(root.resolve("Harbor").resolve("0002 Chapter 2"))
        Files.write(unlisted.resolve("001.jpg"), jpeg)
        // The same for another manga's first chapter, and during a first chapter.
        Files.createDirectories(root.resolve("Market").resolve("0001 Chapter 1")).resolve("001.jpg").writeText("x")
        Files.createDirectories(root.resolve("Engine").resolve(".tmp-${UUID.randomUUID()}")).resolve("001.jpg").writeText("x")

        val reopened = owned()
        assertEquals(setOf("m1-c1"), reopened.savedChapterIds("m1"))
        assertFalse(unlisted.exists())
        assertEquals(listOf("Harbor"), root.listDirectoryEntries().map { it.name })
        assertEquals(2, reopened.pageFiles("m1-c1")!!.size)
    }

    @Test fun `unlisted folders stay when the folder is the user's or manga json is unreadable`() {
        val note = Files.createDirectories(root.resolve("Mine").resolve("notes")).resolve("a.txt").also { it.writeText("x") }
        library()
        assertTrue(note.exists())
        Files.createDirectories(root.resolve("Broken").resolve("0001 Chapter 1")).resolve("001.jpg").writeText("x")
        root.resolve("Broken").resolve("manga.json").writeText("{ not json")
        runBlocking { DownloadLibrary(root, ownsRoot = true).awaitLoaded() }
        assertTrue(root.resolve("Broken").resolve("0001 Chapter 1").resolve("001.jpg").exists())
    }

    private fun owned() = DownloadLibrary(root, ownsRoot = true).also { runBlocking { it.awaitLoaded() } }

    /** Stands in for a disk error or too many open files. */
    private fun <T> unreadable(path: Path, block: () -> T): T {
        val before = Files.getPosixFilePermissions(path)
        Files.setPosixFilePermissions(path, emptySet())
        try {
            return block()
        } finally {
            Files.setPosixFilePermissions(path, before)
        }
    }

    @Test fun `a chapter that could not be listed once is not forgotten or deleted`() {
        val library = owned()
        val folder = root.resolve("Harbor").resolve(library.save(manga(), chapter(1)).folderName)
        unreadable(folder) { assertNull(library.localPages(manga(), chapter(1))) }
        assertEquals(2, library.localPages(manga(), chapter(1))!!.size)

        val scanned = unreadable(folder) { owned() }
        assertEquals(setOf("m1-c1"), scanned.savedChapterIds("m1"))
        scanned.save(manga(), chapter(2))
        scanned.removeChapters(manga(), listOf("m1-c2"))
        assertEquals(2, owned().pageFiles("m1-c1")!!.size)
    }

    @Test fun `a chapter whose page could not be looked at is not forgotten`() {
        val library = owned()
        val page = root.resolve("Harbor").resolve(library.save(manga(), chapter(1)).folderName).resolve("001.jpg")
        // A link to itself exists but cannot be looked at.
        Files.delete(page)
        Files.createSymbolicLink(page, page.fileName)
        assertNull(library.pageFiles("m1-c1"))
        assertTrue(library.isSaved(manga(), chapter(1)))
    }

    @Test fun `a manga json that could not be read once loses no chapter`() {
        owned().save(manga(), chapter(1))
        val library = unreadable(root.resolve("Harbor").resolve("manga.json")) { owned() }
        assertTrue(library.state.value.manga.isEmpty())
        library.save(manga(), chapter(2))
        assertEquals(setOf("m1-c1", "m1-c2"), library.savedChapterIds("m1"))
        assertEquals(setOf("m1-c1", "m1-c2"), owned().savedChapterIds("m1"))

        // Still unreadable: another folder, and the first stays as it is.
        val json = root.resolve("Harbor").resolve("manga.json")
        unreadable(json) { owned().save(manga(), chapter(3)) }
        assertEquals(setOf("Harbor", "Harbor (2)"), root.listDirectoryEntries().map { it.name }.toSet())
        assertEquals(setOf("m1-c1", "m1-c2"), owned().savedChapterIds("m1"))
    }

    @Test fun `a manga json that is not understood deletes nothing and is not replaced`() {
        val saved = owned().save(manga(), chapter(1))
        val folder = root.resolve("Harbor")
        val json = folder.resolve("manga.json")
        val good = json.readText()
        val unlisted = Files.createDirectory(folder.resolve("0009 Other"))
        val documents = listOf(
            "{}",
            """{"version":2,"id":"m1","volumes":[{"folder":"${saved.folderName}"}]}""",
            good.replace("\"version\": 1", "\"version\": 2"),
            good.replace("\"folder\"", "\"directory\""),
            good.replace("\"chapters\": [", "\"chapters\": [ 7,"),
            """{"version":1,"id":"m1","chapters":{"a":1}}""",
            """{"version":1,"chapters":[]}""",
        )
        documents.forEach { text ->
            json.writeText(text)
            val library = owned()
            assertTrue(folder.resolve(saved.folderName).resolve("001.jpg").exists(), text)
            assertTrue(unlisted.exists(), text)
            library.save(manga(), chapter(2))
            assertTrue(folder.resolve(saved.folderName).resolve("001.jpg").exists(), text)
            if ("\"version\": 2" in text || "\"version\":2" in text) assertEquals(text, json.readText())
            root.resolve("Harbor (2)").toFile().deleteRecursively()
            folder.resolve("0002 Chapter 2").toFile().deleteRecursively()
        }
    }

    @Test fun `entries that are not understood stay in manga json`() {
        owned().save(manga(), chapter(1))
        val json = root.resolve("Harbor").resolve("manga.json")
        json.writeText(json.readText().replace("\"chapters\": [", "\"chapters\": [ {\"what\":\"this\"},"))
        val library = owned()
        library.save(manga(), chapter(2))
        assertTrue("\"this\"" in json.readText())
        library.removeChapters(manga(), listOf("m1-c1", "m1-c2"))
        assertTrue("\"this\"" in json.readText())
        assertEquals(1, Regex("\\{").findAll(json.readText().substringAfter("chapters")).count())
    }

    @Test fun `several folders without a manga json are not a crash's leftovers`() {
        listOf("0001 A", "0002 B").forEach { Files.createDirectories(root.resolve("Lost").resolve(it)).resolve("001.jpg").writeText("x") }
        owned()
        assertEquals(2, root.resolve("Lost").listDirectoryEntries().size)
    }

    @Test fun `a folder that is in the way of a new chapter is left alone`() {
        val library = library()
        library.save(manga(), chapter(1))
        val mine = Files.createDirectory(root.resolve("Harbor").resolve("0002 Chapter 2")).resolve("mine.txt").also { it.writeText("x") }
        assertEquals("0002 Chapter 2 (2)", library.save(manga(), chapter(2)).folderName)
        assertTrue(mine.exists())
        assertEquals("0002 Chapter 2 (2)", library.save(manga(), chapter(2)).folderName)
    }

    @Test fun `a manga folder that is a link is not cleaned`(@TempDir elsewhere: Path) {
        val precious = Files.createDirectories(elsewhere.resolve("photos")).resolve("a.jpg").also { it.writeText("x") }
        val temp = Files.createDirectory(elsewhere.resolve(".tmp-${UUID.randomUUID()}"))
        Files.createSymbolicLink(root.resolve("Harbor"), elsewhere)
        owned().save(manga(), chapter(1))
        library()
        assertTrue(precious.exists() && temp.exists())
        assertEquals(2, elsewhere.listDirectoryEntries().size)
    }

    @Test fun `only temp folders by Shiori's own name are removed`() {
        val mine = Files.createDirectories(root.resolve("Mine").resolve(".tmp-notes"))
        library()
        assertTrue(mine.exists())
    }

    @Test fun `image formats are known by their first bytes`() {
        assertEquals(listOf("jpg", "png", null, null), listOf(jpeg, png, "<html>".encodeToByteArray(), byteArrayOf()).map(::imageExtensionOrNull))
    }

    @Test fun `a chapter whose page was deleted outside the app is forgotten`() {
        val library = library()
        library.save(manga(), chapter(1))
        library.save(manga(), chapter(2))
        Files.delete(library.pageFiles("m1-c1")!!.first())
        assertNull(library.pageFiles("m1-c1"))
        assertEquals(setOf("m1-c2"), library.savedChapterIds("m1"))
    }

    @Test fun `the same id with another url is another manga`() {
        val library = library()
        library.save(manga(), chapter(1))
        val other = manga(url = "/other")
        assertFalse(library.isSaved(other, chapter(1)))
        library.save(other, chapter(1))
        assertEquals(setOf("Harbor", "Harbor (2)"), root.listDirectoryEntries().map { it.name }.toSet())
    }

    @Test fun `removing the last chapter removes the folder, system files included`() {
        val library = library(systemFileNames = setOf(".DS_Store"))
        library.save(manga(), chapter(1))
        root.resolve("Harbor").resolve(".DS_Store").writeText("x")
        library.removeChapters(manga(), listOf("m1-c1"))
        assertFalse(root.resolve("Harbor").exists())
    }

    @Test fun `files Shiori did not create are never deleted`() {
        val library = library()
        library.save(manga(), chapter(1))
        val note = root.resolve("Harbor").resolve("note.txt").also { it.writeText("mine") }
        library.removeManga(manga())
        assertTrue(note.exists())
        assertTrue(library.state.value.manga.isEmpty())
    }

    @Test fun `a removed manga cannot be brought back by a chapter still being written`() {
        val library = library()
        val writer = library.openChapterWriter(manga(), chapter(1))
        writer.writePage(0, jpeg)
        library.removeManga(manga())
        assertFailsWith<IOException> { writer.commit(1) }
    }

    @Test fun `metadata cannot point outside the manga folder`() {
        val outside = Files.createDirectory(root.resolve("outside")).also { it.resolve("001.jpg").writeText("x") }
        val folder = Files.createDirectory(root.resolve("evil"))
        folder.resolve("manga.json").writeText(
            """{"id":"e","sourceId":"s","title":"Evil","url":"/e","chapters":[{"id":"c","number":1,"name":"c","folder":"../outside","pages":1}]}""",
        )
        assertTrue(library().state.value.manga.isEmpty())
        assertTrue(outside.resolve("001.jpg").exists())
    }

    @Test fun `file names do not depend on the device language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
            val library = library()
            library.save(manga(), chapter(12))
            assertEquals("0012 Chapter 12", library.savedManga("m1")!!.chapters.single().folderName)
            assertEquals("001.jpg", library.pageFiles("m1-c12")!!.first().name)
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun `a title that starts with dots is listed again and can be removed`() {
        library().save(manga(title = "./.hidden"), chapter(1))
        val reopened = library()
        assertEquals("hidden", reopened.savedManga("m1")!!.folder.name)
        reopened.removeManga("m1")
        assertFalse(root.resolve("hidden").exists())
    }

    @Test fun `a folder named by an older rule keeps being used`() {
        val before = library()
        before.save(manga(title = "Harbor"), chapter(1))
        // What the old rule made of "Harbor. ." and of the chapter's name.
        val old = root.resolve("Harbor.")
        Files.move(root.resolve("Harbor"), old)
        val metadata = old.resolve("manga.json")
        val text = Files.readString(metadata)
        val folder = before.savedManga("m1")!!.chapters.single().folderName
        Files.move(old.resolve(folder), old.resolve("0001 .Old."))
        Files.writeString(metadata, text.replace("\"folder\": \"$folder\"", "\"folder\": \"0001 .Old.\""))

        val library = library()
        library.save(manga(title = "Harbor. ."), chapter(2))
        library.save(manga(title = "Harbor. ."), chapter(1))
        val saved = library().savedManga("m1")!!
        assertEquals(old, saved.folder)
        assertEquals(listOf("0001 .Old.", "0002 Chapter 2"), saved.chapters.map { it.folderName })
        assertEquals(listOf(old), Files.newDirectoryStream(root).use { it.toList() })
    }

    @Test fun `a cover that is refused is not stored`() {
        val library = DownloadLibrary(root, acceptsCover = { it.size < 10 }).also { runBlocking { it.awaitLoaded() } }
        library.save(manga(), chapter(1))
        library.saveCover(manga(), ByteArray(10))
        assertFalse(library.hasCover(manga()))
        library.saveCover(manga(), ByteArray(9))
        assertTrue(library.hasCover(manga()))
    }

    @Test fun `names are safe file names`() {
        assertEquals("a b c", sanitiseFileName("../a/b\\c"))
        assertEquals("Untitled", sanitiseFileName("..."))
        assertEquals("Untitled", sanitiseFileName(". / . ."))
        assertEquals("hidden", sanitiseFileName("./.hidden"))
        assertEquals("x", sanitiseFileName(". .x"))
        assertEquals("a.b", sanitiseFileName(" .\u3000.a.b. . "))
        assertEquals("0010.5 Extra", chapterFolderName(Chapter("c", "m", 10.5, "Extra")))
    }
}
