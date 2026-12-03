package shiori.app.library

import kotlinx.coroutines.runBlocking
import shiori.core.Chapter
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import kotlin.io.path.exists
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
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
        val leftover = Files.createDirectory(root.resolve("Harbor").resolve(".tmp-crashed"))
        library()
        assertFalse(leftover.exists())
    }

    @Test fun `a library that owns its folder removes what a crash left unlisted`() {
        fun owned() = DownloadLibrary(root, ownsRoot = true).also { runBlocking { it.awaitLoaded() } }
        owned().save(manga(), chapter(1))
        // Killed between moving the chapter into place and listing it.
        val unlisted = Files.createDirectory(root.resolve("Harbor").resolve("0002 Chapter 2"))
        Files.write(unlisted.resolve("001.jpg"), jpeg)
        // The same for another manga's first chapter, and during a first chapter.
        Files.createDirectories(root.resolve("Market").resolve("0001 Chapter 1")).resolve("001.jpg").writeText("x")
        Files.createDirectories(root.resolve("Engine").resolve(".tmp-crashed")).resolve("001.jpg").writeText("x")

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

    @Test fun `names are safe file names`() {
        assertEquals("a b c", sanitiseFileName("../a/b\\c"))
        assertEquals("Untitled", sanitiseFileName("..."))
        assertEquals("0010.5 Extra", chapterFolderName(Chapter("c", "m", 10.5, "Extra")))
    }
}
