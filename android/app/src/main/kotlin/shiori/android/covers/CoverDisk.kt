package shiori.android.covers

import java.io.File
import java.security.MessageDigest

/** Covers that were loaded before, so they cost no request again. A cache: the system may empty it at any time. */
class CoverDisk(private val directory: File, private val maxBytes: Long = 100L * 1024 * 1024) {
    private var written = 0L

    fun read(key: String): ByteArray? {
        val file = file(key)
        val age = System.currentTimeMillis() - file.lastModified()
        return try {
            if (!file.isFile || age > MAX_AGE_MS || file.length() > MAX_IMAGE_BYTES) null else file.readBytes()
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun write(key: String, bytes: ByteArray) {
        try {
            directory.mkdirs()
            val temp = File.createTempFile("cover", ".part", directory)
            temp.writeBytes(bytes)
            if (!temp.renameTo(file(key))) temp.delete()
            written += bytes.size
            // Counting all files is slow, so only now and then.
            if (written > maxBytes / 20) trim()
        } catch (_: Exception) {
            // Only a saving.
        }
    }

    private fun trim() {
        written = 0
        val files = directory.listFiles().orEmpty().sortedBy { it.lastModified() }
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes && !file.name.endsWith(".part")) break
            total -= file.length()
            file.delete()
        }
    }

    private fun file(key: String) =
        File(directory, MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) })

    private companion object {
        /** A site may put a new picture at an old address. */
        const val MAX_AGE_MS = 14L * 24 * 60 * 60 * 1000
    }
}
