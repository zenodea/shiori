package shiori.android.sources

import java.io.File

/**
 * Remembers which extension was starting when the process died. After two such starts in a row it is left alone until
 * the user retries or updates it, so an extension that kills the app cannot do so on every launch.
 */
internal class LoadAttempts(private val directory: File) {
    fun begin(packageName: String) {
        directory.mkdirs()
        File(directory, packageName).writeText((count(packageName) + 1).toString())
    }

    fun clear(packageName: String) {
        File(directory, packageName).delete()
    }

    fun isBlocked(packageName: String) = count(packageName) >= 2

    private fun count(packageName: String) =
        runCatching { File(directory, packageName).readText().toInt() }.getOrDefault(0)
}
