package shiori.android.testing

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** A black PNG with one bit per pixel: huge pictures stay a few kilobytes. */
fun png(width: Int, height: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val data = DataOutputStream(out)
    data.write(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 13, 10, 26, 10))
    fun chunk(type: String, content: ByteArray) {
        data.writeInt(content.size)
        data.write(type.toByteArray())
        data.write(content)
        data.writeInt(CRC32().apply { update(type.toByteArray()); update(content) }.value.toInt())
    }
    val header = ByteArrayOutputStream()
    DataOutputStream(header).apply { writeInt(width); writeInt(height); write(byteArrayOf(1, 0, 0, 0, 0)) }
    chunk("IHDR", header.toByteArray())
    val pixels = ByteArrayOutputStream()
    DeflaterOutputStream(pixels, Deflater(9)).use { zip ->
        val row = ByteArray(1 + (width + 7) / 8)
        repeat(height) { zip.write(row) }
    }
    chunk("IDAT", pixels.toByteArray())
    chunk("IEND", ByteArray(0))
    return out.toByteArray()
}

/** The start of a progressive grey JPEG, enough to read its size. */
fun progressiveJpeg(width: Int, height: Int): ByteArray {
    val out = ByteArrayOutputStream()
    DataOutputStream(out).apply {
        writeShort(0xFFD8)
        writeShort(0xFFC2)
        writeShort(11)
        writeByte(8)
        writeShort(height)
        writeShort(width)
        write(byteArrayOf(1, 1, 0x11, 0))
        // Start of scan and an end.
        writeShort(0xFFDA)
        write(byteArrayOf(0, 8, 1, 1, 0, 0, 0, 0))
        writeShort(0xFFD9)
    }
    return out.toByteArray()
}

/** A lossless WebP of one colour: the same few bytes for every size. */
fun webp(width: Int, height: Int): ByteArray {
    // Width, height, alpha and version; no transform, no cache; five codes of one symbol each.
    val bits = (width - 1).toLong() or ((height - 1).toLong() shl 14)
    val data = ByteArray(16)
    data[0] = 0x2f
    for (i in 0 until 4) data[1 + i] = (bits shr (8 * i)).toByte()
    // After 3 zero bits: 1 0 0 0 five times, first bit lowest.
    var rest = 0L
    for (code in 0 until 5) rest = rest or (1L shl (3 + 4 * code))
    for (i in 0 until 4) data[5 + i] = (rest shr (8 * i)).toByte()
    fun le(value: Int) = ByteArray(4) { (value shr (8 * it)).toByte() }
    return "RIFF".toByteArray() + le(12 + data.size) + "WEBPVP8L".toByteArray() + le(data.size) + data
}
