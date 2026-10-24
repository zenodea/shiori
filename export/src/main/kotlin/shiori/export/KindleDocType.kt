package shiori.export

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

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


    /**
     * Adds the Kindle fixed-layout EXTH flags that Calibre does not write (122 fixed-layout, 123 book-type,
     * 124 orientation-lock, 126 original-resolution, 127 zero-gutter, 128 zero-margin, 132 region magnification),
     * so the Kindle shows each page edge to edge instead of inside its reflowable-book margins.
     * Record 0 grows, so the record offsets after it are shifted and the file is rewritten through a temp copy.
     * Joint MOBI6 + KF8 files (EXTH 121) are left alone. Returns true when the flags were added.
     */
    fun markAsFixedLayout(azw3: Path, width: Int, height: Int): Boolean {
        val (header, record0, record0End) = RandomAccessFile(azw3.toFile(), "r").use { file ->
            if (file.length() < PDB_HEADER_SIZE + 16) return false
            file.seek(76)
            val count = file.readUnsignedShort()
            if (count < 2) return false
            val headerBytes = ByteArray(PDB_HEADER_SIZE + count * 8).also { file.seek(0); file.readFully(it) }
            val buffer = ByteBuffer.wrap(headerBytes)
            val start = buffer.getInt(PDB_HEADER_SIZE).toLong() and 0xffffffffL
            val end = buffer.getInt(PDB_HEADER_SIZE + 8).toLong() and 0xffffffffL
            if (end <= start || end > file.length()) return false
            Triple(headerBytes, ByteArray((end - start).toInt()).also { file.seek(start); file.readFully(it) }, end)
        }
        val record = ByteBuffer.wrap(record0)
        if (record0.size < 136 || record.getInt(16) != MOBI_MAGIC || record.getInt(128) and EXTH_FLAG == 0) return false
        val exthStart = 16 + record.getInt(20)
        if (exthStart + 12 > record0.size || record.getInt(exthStart) != EXTH_MAGIC) return false
        val exthLength = record.getInt(exthStart + 4)
        val existing = mutableListOf<Pair<Int, ByteArray>>()
        var cursor = exthStart + 12
        repeat(record.getInt(exthStart + 8)) {
            val type = record.getInt(cursor)
            val length = record.getInt(cursor + 4)
            if (length < 8 || cursor + length > record0.size) return false
            existing += type to record0.copyOfRange(cursor + 8, cursor + length)
            cursor += length
        }
        val types = existing.map { it.first }.toSet()
        if (KF8_BOUNDARY in types) return false
        val additions = listOf(
            FIXED_LAYOUT to "true",
            BOOK_TYPE to "comic",
            ORIENTATION_LOCK to "portrait",
            ORIGINAL_RESOLUTION to "${width}x$height",
            ZERO_GUTTER to "true",
            ZERO_MARGIN to "true",
            REGION_MAGNIFICATION to "false",
        )
            .filter { it.first !in types }
            .map { it.first to it.second.toByteArray(Charsets.US_ASCII) }
        if (additions.isEmpty()) return false

        val body = ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).apply { (existing + additions).forEach { (type, value) -> writeInt(type); writeInt(8 + value.size); write(value) } }
        }.toByteArray()
        val newLength = 12 + body.size
        val padding = (4 - newLength % 4) % 4
        val newExth = ByteBuffer.allocate(newLength + padding).apply {
            putInt(EXTH_MAGIC); putInt(newLength + padding); putInt(existing.size + additions.size); put(body)
        }.array()
        val oldExthTotal = exthLength + (4 - exthLength % 4) % 4
        if (exthStart + oldExthTotal > record0.size) return false
        val delta = newExth.size - oldExthTotal
        val newRecord = record0.copyOfRange(0, exthStart) + newExth + record0.copyOfRange(exthStart + oldExthTotal, record0.size)
        val newRecordBuffer = ByteBuffer.wrap(newRecord)
        val fullNameOffset = newRecordBuffer.getInt(FULL_NAME_OFFSET)
        if (fullNameOffset >= exthStart) newRecordBuffer.putInt(FULL_NAME_OFFSET, fullNameOffset + delta)

        val headerBuffer = ByteBuffer.wrap(header)
        val count = (header.size - PDB_HEADER_SIZE) / 8
        for (index in 1 until count) {
            val at = PDB_HEADER_SIZE + index * 8
            headerBuffer.putInt(at, headerBuffer.getInt(at) + delta)
        }
        val record0Start = ByteBuffer.wrap(header).getInt(PDB_HEADER_SIZE).toLong()
        val temp = Files.createTempFile(azw3.toAbsolutePath().parent, ".shiori-", ".azw3")
        try {
            FileChannel.open(azw3, StandardOpenOption.READ).use { input ->
                FileChannel.open(temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { output ->
                    output.write(ByteBuffer.wrap(header))
                    var gapPosition = header.size.toLong()
                    while (gapPosition < record0Start) gapPosition += input.transferTo(gapPosition, record0Start - gapPosition, output)
                    output.write(ByteBuffer.wrap(newRecord))
                    var position = record0End
                    val size = input.size()
                    while (position < size) position += input.transferTo(position, size - position, output)
                }
            }
            Files.move(temp, azw3, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temp)
        }
        return true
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
    private const val FIXED_LAYOUT = 122
    private const val BOOK_TYPE = 123
    private const val ORIENTATION_LOCK = 124
    private const val ORIGINAL_RESOLUTION = 126
    private const val ZERO_GUTTER = 127
    private const val ZERO_MARGIN = 128
    private const val REGION_MAGNIFICATION = 132
    private const val FULL_NAME_OFFSET = 84
    private val EBOK = "EBOK".toByteArray(Charsets.US_ASCII)
    private val PDOC = "PDOC".toByteArray(Charsets.US_ASCII)
}
