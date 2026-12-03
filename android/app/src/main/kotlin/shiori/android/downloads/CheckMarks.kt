package shiori.android.downloads

import java.io.File
import java.security.MessageDigest

/**
 * Remembers which picture was being decoded when the process died. A picture that was there twice is not decoded again,
 * so a page that kills the app cannot do so on every start. Decoding is the only moment marked: the system may end the
 * process at any other time without it being anybody's fault.
 */
internal class CheckMarks(private val directory: File) {
    /** A full disk must not stop downloads, so a failed write is not an error. */
    fun begin(owner: String, picture: String) {
        runCatching {
            directory.mkdirs()
            val file = file(owner, picture)
            file.writeText((count(file) + 1).toString())
        }
    }

    fun end(owner: String, picture: String) {
        file(owner, picture).delete()
    }

    fun isBlocked(owner: String): Boolean = files(owner).any { count(it) >= MAX_DEATHS }

    fun clear(owner: String) = files(owner).forEach { it.delete() }

    private fun files(owner: String) = hash(owner).let { name -> directory.listFiles { file -> file.name.startsWith(name) }.orEmpty() }

    private fun file(owner: String, picture: String) = File(directory, "${hash(owner)}-$picture")

    private fun hash(owner: String) =
        MessageDigest.getInstance("SHA-256").digest(owner.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private fun count(file: File) = runCatching { file.readText().toInt() }.getOrDefault(0)

    private companion object {
        const val MAX_DEATHS = 2
    }
}
