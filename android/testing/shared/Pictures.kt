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
