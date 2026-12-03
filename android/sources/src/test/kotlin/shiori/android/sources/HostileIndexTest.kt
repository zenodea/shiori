package shiori.android.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import shiori.engine.EngineException

/** What a repository can write into its files before anybody trusts it. */
class HostileIndexTest {
    private val trick = "Keiyoushi\n\nhttps://raw.example/index.json\u2028Signature\t \u202e\u2066\u200b9add 655a\u0000" + "\n".repeat(60) + "x".repeat(5_000)

    private fun extension(name: String, sources: ByteArray = ByteArray(0), version: String = trick) = proto {
        text(1, name); text(2, "eu.example.one"); message(3) { text(1, "https://e.example/one.apk") }
        text(4, "1.6"); number(5, 1); text(6, version)
        out.write(sources)
    }

    private fun assertClean(name: String) {
        assertTrue("${name.length} long", name.length <= 101)
        assertTrue(name, name.none { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() || it == '\u2028' })
        assertTrue(name, "  " !in name && name == name.trim() && name.isNotEmpty())
    }

    @Test
    fun `names cannot spread over a dialog or turn its text around, in every format`() {
        val store = proto { text(1, trick); message(101) { bytes(1, extension(trick)) } }
        assertClean((RepositoryIndex.parse(store) as RepositoryIndex.Document.Store).info("https://e.example/i").name)
        val entry = RepositoryIndex.extensions(store, isSeparateList = false).single()
        assertClean(entry.name)
        assertClean(entry.versionName)

        val text = trick.replace("\n", "\\n").replace("\t", "\\t").replace("\u0000", "\\u0000")
        val json = """{"name":"$text","extensionList":{"extensions":[{"name":"$text","packageName":"eu.example.one","resources":
            {"apkUrl":"https://e.example/a"},"extensionLib":"$text","versionCode":1,"versionName":"$text","sources":[{"language":"$text"}]}]}}"""
            .encodeToByteArray()
        assertClean((RepositoryIndex.parse(json) as RepositoryIndex.Document.Store).info("https://e.example/i").name)
        RepositoryIndex.extensions(json, isSeparateList = false).single().let {
            listOf(it.name, it.versionName, it.libVersion, it.language).forEach(::assertClean)
        }

        val repository = RepositoryIndex.parse("""{"meta":{"name":"$text"}}""".encodeToByteArray())
        assertClean((repository as RepositoryIndex.Document.LegacyRepository).info("https://e.example/repo.json").name)
        val legacy = """[{"name":"$text","pkg":"eu.example.one","apk":"a.apk","lang":"$text","code":1,"version":"$text"}]"""
        RepositoryIndex.legacyExtensions(legacy.encodeToByteArray(), "https://e.example").single().let {
            listOf(it.name, it.versionName, it.libVersion, it.language).forEach(::assertClean)
        }
    }

    @Test
    fun `a name that shows nothing gives way to the package and the host`() {
        val empty = "\u200b\u202e\u3164 \n"
        val store = proto { text(1, empty); message(101) { bytes(1, extension(empty)) } }
        assertEquals("e.example", (RepositoryIndex.parse(store) as RepositoryIndex.Document.Store).info("https://e.example/i").name)
        assertEquals("eu.example.one", RepositoryIndex.extensions(store, isSeparateList = false).single().name)
    }

    @Test
    fun `a small file with millions of entries is refused before they become objects`() {
        val sources = ByteArray(7 * 1024 * 1024).also { for (i in it.indices step 2) it[i] = (8 shl 3 or 2).toByte() }
        val protobuf = gzipped { out -> out.write(proto { text(1, "S"); message(101) { bytes(1, extension("x", sources)) } }) }
        assertTrue("${protobuf.size} bytes", protobuf.size < 100_000)
        assertThrows(EngineException::class.java) { RepositoryIndex.extensions(protobuf, isSeparateList = false) }

        val one = proto { bytes(1, extension("x", version = "1")) }
        val many = gzipped { out -> repeat(10_001) { out.write(one) } }
        assertThrows(EngineException::class.java) { RepositoryIndex.extensions(many, isSeparateList = true) }
        val legacy = List(10_001) { """{"name":"x","pkg":"a.b","apk":"a","lang":"en","code":1,"version":"1.4.1"}""" }.toString()
        assertThrows(EngineException::class.java) { RepositoryIndex.legacyExtensions(legacy.encodeToByteArray(), "https://e.example") }

        val json = gzipped { out ->
            out.writeUtf8("""{"name":"S","extensionList":{"extensions":[{"name":"a","packageName":"a.b","resources":{"apkUrl":"u"},
                "extensionLib":"1.6","versionCode":1,"versionName":"1","sources":[{}""")
            repeat(1_000_000) { out.writeUtf8(",{}") }
            out.writeUtf8("]}]}}")
        }
        assertThrows(EngineException::class.java) { RepositoryIndex.extensions(json, isSeparateList = false) }
        assertThrows(EngineException::class.java) { RepositoryIndex.parse(json) }
    }

    @Test
    fun `16 million entries are refused`() { // The review's file: more than 1 GB once read.
        val sources = ByteArray(31 * 1024 * 1024).also { for (i in it.indices step 2) it[i] = (8 shl 3 or 2).toByte() }
        val bomb = gzipped { out -> out.write(proto { text(1, "S"); message(101) { bytes(1, extension("x", sources)) } }) }
        assertThrows(EngineException::class.java) { RepositoryIndex.extensions(bomb, isSeparateList = false) }
    }

    @Test
    fun `running out of memory or of stack while reading is a typed error`() {
        listOf(OutOfMemoryError("pretend"), StackOverflowError()).forEach { error ->
            assertThrows(EngineException::class.java) { RepositoryIndex.reading<Unit> { throw error } }
        }
    }

    @Test
    fun `an index several times the size of the largest known one still loads`() {
        // Keiyoushi on 2026-12-03: 1,727 extensions, 2,835 sources, 0.9 MB as protobuf and 1.8 MB as JSON.
        val source = proto { number(1, Long.MAX_VALUE); text(2, "n".repeat(30)); text(3, "en"); text(4, "https://" + "s".repeat(40)) }
        val one = proto {
            text(1, "n".repeat(30)); text(2, "eu.example.one")
            message(3) { text(1, "https://" + "a".repeat(140)); text(2, "https://" + "i".repeat(140)); text(3, "j".repeat(140)) }
            text(4, "1.6"); number(5, 106001); text(6, "1.6.1"); repeat(2) { bytes(8, source) }
        }
        val list = gzipped { out -> repeat(8_000) { out.write(proto { bytes(1, one) }) } }
        assertEquals(8_000, RepositoryIndex.extensions(list, isSeparateList = true).size)
    }
}
