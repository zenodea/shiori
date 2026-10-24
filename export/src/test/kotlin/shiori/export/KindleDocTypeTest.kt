package shiori.export

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KindleDocTypeTest {
    /** A minimal one-record PDB whose record 0 holds a MOBI header and an EXTH block. */
    private fun azw3(cdeType: String?): ByteArray {
        val record = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).apply {
                write(ByteArray(16))
                writeBytes("MOBI")
                writeInt(MOBI_HEADER_LENGTH)
                write(ByteArray(128 - 24))
                writeInt(0x50) // EXTH flag plus an unrelated bit
                write(ByteArray(16 + MOBI_HEADER_LENGTH - 132))
                val records = buildList {
                    add(100 to "Author".toByteArray())
                    if (cdeType != null) add(501 to cdeType.toByteArray())
                    add(503 to "Title".toByteArray())
                }
                writeBytes("EXTH")
                writeInt(12 + records.sumOf { 8 + it.second.size })
                writeInt(records.size)
                records.forEach { (type, value) -> writeInt(type); writeInt(8 + value.size); write(value) }
                write(ByteArray(64))
            }
        }.toByteArray()
        return ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).apply {
                write(ByteArray(76))
                writeShort(2)
                writeInt(96)
                writeInt(0)
                writeInt(96 + record.size)
                writeInt(1)
                write(ByteArray(2))
                write(record)
                write(TRAILING_RECORD)
            }
        }.toByteArray()
    }

    private fun withFile(bytes: ByteArray, block: (Path) -> Unit) {
        val file = Files.createTempFile("shiori-doctype", ".azw3")
        try { Files.write(file, bytes); block(file) } finally { Files.deleteIfExists(file) }
    }

    @Test
    fun `EBOK becomes PDOC in place without changing the file size`() = withFile(azw3("EBOK")) { file ->
        val before = Files.readAllBytes(file)
        assertTrue(KindleDocType.markAsPersonalDocument(file))
        val after = Files.readAllBytes(file)
        assertEquals(before.size, after.size)
        val at = String(before, Charsets.ISO_8859_1).indexOf("EBOK")
        assertContentEquals("PDOC".toByteArray(), after.copyOfRange(at, at + 4))
        assertTrue(before.indices.filter { before[it] != after[it] }.all { it in at until at + 4 }, "only the cdetype bytes change")
    }

    @Test
    fun `files without an EBOK cdetype are left untouched`() {
        for (type in listOf("PDOC", null)) withFile(azw3(type)) { file ->
            val before = Files.readAllBytes(file)
            assertFalse(KindleDocType.markAsPersonalDocument(file))
            assertContentEquals(before, Files.readAllBytes(file))
        }
    }

    @Test
    fun `non-MOBI files are ignored`() = withFile(ByteArray(200) { 7 }) { file ->
        assertFalse(KindleDocType.markAsPersonalDocument(file))
    }

    @Test
    fun `fixed-layout flags are added and later records keep their bytes`() = withFile(azw3("EBOK")) { file ->
        assertTrue(KindleDocType.markAsFixedLayout(file, 1072, 1448))
        val bytes = Files.readAllBytes(file)
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.contains("1072x1448"))
        val record1 = java.nio.ByteBuffer.wrap(bytes).getInt(86)
        assertContentEquals(TRAILING_RECORD, bytes.copyOfRange(record1, record1 + TRAILING_RECORD.size), "record offsets follow the grown record 0")
        assertTrue(text.contains("Title"), "existing EXTH records are kept")
        assertFalse(KindleDocType.markAsFixedLayout(file, 1072, 1448), "running twice adds nothing")
    }

    @Test
    fun `optional real Calibre file is patched`() {
        val path = System.getenv("SHIORI_DOCTYPE_FILE")?.let(Path::of) ?: return
        KindleDocType.markAsPersonalDocument(path)
        assertTrue(KindleDocType.markAsFixedLayout(path, 1072, 1448), "expected a KF8 AZW3 without fixed-layout flags at $path")
    }

    private companion object {
        const val MOBI_HEADER_LENGTH = 232
        val TRAILING_RECORD = "page data that must not move".toByteArray()
    }
}
