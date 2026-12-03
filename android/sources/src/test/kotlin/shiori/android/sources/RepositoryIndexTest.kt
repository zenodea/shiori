package shiori.android.sources

import okio.Buffer
import okio.buffer
import okio.gzip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import shiori.engine.EngineException

class RepositoryIndexTest {
    private val key = "ab".repeat(32)

    private val storeJson = """
        {"name":"Example","badgeLabel":"EX","signingKey":"$key","contact":{"website":"https://e.example"},"future":1,
         "extensionList":{"extensions":[
          {"name":"One","packageName":"eu.example.one","resources":{"apkUrl":"https://e.example/one.apk",
           "iconUrl":"https://e.example/one.png","jarUrl":"https://e.example/one.jar"},"extensionLib":"1.6",
           "versionCode":"106001","versionName":"1.6.1","contentWarning":"CONTENT_WARNING_NSFW",
           "sources":[{"id":"9124545289113350724","name":"One","language":"en","homeUrl":""}]},
          {"name":"Two","packageName":"eu.example.two","resources":{"apkUrl":"https://e.example/two.apk","iconUrl":""},
           "extensionLib":"1.4","versionCode":14,"versionName":"1.4.14","contentWarning":"CONTENT_WARNING_LATER",
           "sources":[{"id":1,"name":"a","language":"en"},{"id":2,"name":"b","language":"ja"}]},
          {"name":"Bad","packageName":"../../evil","resources":{"apkUrl":"https://e.example/x.apk"},
           "extensionLib":"1.6","versionCode":1,"versionName":"1.6.1","sources":[]}]}}
    """.trimIndent().encodeToByteArray()

    @Test
    fun `current JSON index`() {
        val info = (RepositoryIndex.parse(storeJson) as RepositoryIndex.Document.Store).info("https://e.example/index.json")
        assertEquals(RepositoryInfo("https://e.example/index.json", "Example", key, false), info)
        val (one, two) = RepositoryIndex.extensions(storeJson, isSeparateList = false).also { assertEquals(2, it.size) }
        assertEquals("eu.example.one", one.packageName)
        assertEquals("https://e.example/one.apk", one.apkUrl)
        assertEquals(106001L, one.versionCode)
        assertEquals("en", one.language)
        assertEquals(ContentWarning.NSFW, one.contentWarning)
        assertEquals("all", two.language)
        assertNull(two.iconUrl)
        assertEquals(ContentWarning.SAFE, two.contentWarning) // an unknown warning must not break the whole list
    }

    @Test
    fun `current protobuf index, plain and gzipped`() {
        val extension = proto {
            text(1, "One"); text(2, "eu.example.one")
            message(3) { text(1, "https://e.example/one.apk"); text(2, "https://e.example/one.png"); text(3, "jar") }
            text(4, "1.6"); number(5, 106001); text(6, "1.6.1"); number(7, 2)
            message(8) { number(1, 5); text(2, "One"); text(3, "en"); text(4, "https://one.example") }
        }
        val store = proto {
            text(1, "Example"); text(2, "EX"); text(3, key.uppercase()); message(4) { text(1, "https://e.example") }
            message(101) { bytes(1, extension) }
        }
        val gzipped = Buffer().also { out -> (out as okio.Sink).gzip().buffer().use { it.write(store) } }.readByteArray()
        listOf(store, gzipped).forEach { raw ->
            val info = (RepositoryIndex.parse(raw) as RepositoryIndex.Document.Store).info("https://e.example/index.pb")
            assertEquals(key, info.signingKey)
            val one = RepositoryIndex.extensions(raw, isSeparateList = false).single()
            assertEquals("1.6", one.libVersion)
            assertEquals(ContentWarning.MIXED, one.contentWarning)
        }
        val separate = proto { bytes(1, extension) }
        assertEquals("One", RepositoryIndex.extensions(separate, isSeparateList = true).single().name)
    }

    @Test
    fun `legacy repository files`() {
        val repo = """{"meta":{"name":"Old","shortName":null,"website":"https://o.example","signingKeyFingerprint":"$key"}}"""
        val document = RepositoryIndex.parse(repo.encodeToByteArray()) as RepositoryIndex.Document.LegacyRepository
        assertNull(document.indexV2)
        assertTrue(document.info("https://o.example/repo.json").isLegacy)
        val moved = """{"index_v2":"https://o.example/index.pb",${repo.drop(1)}"""
        val newer = RepositoryIndex.parse(moved.encodeToByteArray()) as RepositoryIndex.Document.LegacyRepository
        assertEquals("https://o.example/index.pb", newer.indexV2)

        val list = """[{"name":"Tachiyomi: One","pkg":"eu.example.one","apk":"one-v1.4.2.apk","lang":"en","code":2,
            "version":"1.4.2","nsfw":1,"sources":[{"name":"One","lang":"en","id":"1","baseUrl":"https://x.example"}]},
            {"name":"Evil","pkg":"eu.example.evil","apk":"../../evil.apk","lang":"en","code":2,"version":"1.4.2","nsfw":0}]"""
        assertEquals(RepositoryIndex.Document.LegacyList, RepositoryIndex.parse(list.encodeToByteArray()))
        val one = RepositoryIndex.legacyExtensions(list.encodeToByteArray(), "https://o.example").single()
        assertEquals("One", one.name)
        assertEquals("https://o.example/apk/one-v1.4.2.apk", one.apkUrl)
        assertEquals("1.4", one.libVersion)
        assertEquals(ContentWarning.NSFW, one.contentWarning)
    }

    @Test
    fun `an unusable fingerprint is no fingerprint`() {
        assertNull(RepositoryIndex.fingerprintOrNull("NOFINGERPRINT-1"))
        assertNull(RepositoryIndex.fingerprintOrNull(null))
        assertEquals(key, RepositoryIndex.fingerprintOrNull(key.uppercase().chunked(2).joinToString(":")))
    }

    @Test
    fun `anything else is refused with a typed error`() {
        val bombed = Buffer().also { out ->
            (out as okio.Sink).gzip().buffer().use { gzip -> repeat(40) { gzip.write(ByteArray(1024 * 1024)) } }
        }.readByteArray()
        listOf(ByteArray(0), "<html>".encodeToByteArray(), "{}".encodeToByteArray(), byteArrayOf(0x1f, 0x8b.toByte(), 1), bombed)
            .forEach { assertThrows(EngineException::class.java) { RepositoryIndex.parse(it) } }
        assertThrows(EngineException::class.java) { RepositoryIndex.legacyExtensions("[1]".encodeToByteArray(), "https://x.example") }
    }

    private class Proto {
        val out = Buffer()
        fun varint(value: Long) {
            var rest = value
            while (rest and 0x7f.inv().toLong() != 0L) {
                out.writeByte((rest.toInt() and 0x7f) or 0x80)
                rest = rest ushr 7
            }
            out.writeByte(rest.toInt())
        }
        fun number(field: Int, value: Long) { varint(field.toLong() shl 3); varint(value) }
        fun bytes(field: Int, value: ByteArray) { varint((field.toLong() shl 3) or 2); varint(value.size.toLong()); out.write(value) }
        fun text(field: Int, value: String) = bytes(field, value.encodeToByteArray())
        fun message(field: Int, build: Proto.() -> Unit) = bytes(field, proto(build))
    }

    private companion object {
        fun proto(build: Proto.() -> Unit): ByteArray = Proto().apply(build).out.readByteArray()
    }
}
