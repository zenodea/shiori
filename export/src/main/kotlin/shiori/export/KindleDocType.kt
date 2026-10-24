package shiori.export

import java.io.RandomAccessFile
import java.nio.file.Path

/**
 * Marks a Calibre-made AZW3 as a Kindle personal document (EXTH 501 "PDOC" instead of "EBOK").
 *
 * A sideloaded "EBOK" with a non-Amazon ASIN makes the Kindle look its cover up in the Amazon store,
 * fail, and show a blank thumbnail; a personal document uses the cover embedded in the file.
 * The value is the same length, so the file is patched in place without moving any records.
 */
object KindleDocType {
    /** Returns true when at least one header was changed from EBOK to PDOC. */
    fun markAsPersonalDocument(azw3: Path): Boolean = RandomAccessFile(azw3.toFile(), "rw").use { file ->
        if (file.length() < PDB_HEADER_SIZE) return false
        file.seek(76)
        val recordCount = file.readUnsignedShort()
        fun recordOffset(index: Int): Long? {
            if (index !in 0 until recordCount) return null
            file.seek(PDB_HEADER_SIZE + index * 8L)
            return file.readInt().toLong() and 0xffffffffL
        }
        val headers = mutableListOf(0)
        var patched = false
        var position = 0
        while (position < headers.size) {
            val start = recordOffset(headers[position++]) ?: continue
            val result = patchHeader(file, start)
            patched = patched || result.patched
            // A joint MOBI6 + KF8 file has a second header at the KF8 boundary record.
            // EXTH 121 points at (or just before) it; headers without the MOBI magic are skipped.
            result.kf8Boundary?.let { boundary -> listOf(boundary, boundary + 1).filterNot(headers::contains).forEach(headers::add) }
        }
        patched
    }

    private class HeaderResult(val patched: Boolean, val kf8Boundary: Int?)

    private fun patchHeader(file: RandomAccessFile, recordStart: Long): HeaderResult {
        if (recordStart + 136 > file.length()) return HeaderResult(false, null)
        file.seek(recordStart + 16)
        if (file.readInt() != MOBI_MAGIC) return HeaderResult(false, null)
        val headerLength = file.readInt().toLong() and 0xffffffffL
        file.seek(recordStart + 128)
        if (file.readInt() and EXTH_FLAG == 0) return HeaderResult(false, null)
        val exthStart = recordStart + 16 + headerLength
        if (exthStart + 12 > file.length()) return HeaderResult(false, null)
        file.seek(exthStart)
        if (file.readInt() != EXTH_MAGIC) return HeaderResult(false, null)
        file.readInt() // EXTH length
        val count = file.readInt()
        var cursor = exthStart + 12
        var patched = false
        var boundary: Int? = null
        repeat(count) {
            file.seek(cursor)
            val type = file.readInt()
            val length = file.readInt().toLong() and 0xffffffffL
            if (length < 8 || cursor + length > file.length()) return HeaderResult(patched, boundary)
            if (type == CDE_TYPE && length == 12L) {
                val value = ByteArray(4).also(file::readFully)
                if (value.contentEquals(EBOK)) {
                    file.seek(cursor + 8)
                    file.write(PDOC)
                    patched = true
                }
            } else if (type == KF8_BOUNDARY && length == 12L) {
                boundary = file.readInt().takeIf { it > 0 }
            }
            cursor += length
        }
        return HeaderResult(patched, boundary)
    }

    private const val PDB_HEADER_SIZE = 78
    private const val MOBI_MAGIC = 0x4D4F4249 // "MOBI"
    private const val EXTH_MAGIC = 0x45585448 // "EXTH"
    private const val EXTH_FLAG = 0x40
    private const val CDE_TYPE = 501
    private const val KF8_BOUNDARY = 121
    private val EBOK = "EBOK".toByteArray(Charsets.US_ASCII)
    private val PDOC = "PDOC".toByteArray(Charsets.US_ASCII)
}
