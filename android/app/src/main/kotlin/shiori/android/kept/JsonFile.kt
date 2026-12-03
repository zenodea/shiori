package shiori.android.kept

import android.util.AtomicFile
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException

/** One small file that is read once and then replaced as a whole. Blocking. */
internal class JsonFile<T>(private val path: File, private val serializer: KSerializer<T>, private val empty: T) {
    private val file = AtomicFile(path)

    /** A file that cannot be read is kept aside, because [write] replaces it. */
    fun read(): T = try {
        json.decodeFromString(serializer, file.readFully().decodeToString())
    } catch (_: FileNotFoundException) {
        empty
    } catch (_: IOException) {
        keepAside()
    } catch (_: IllegalArgumentException) { // SerializationException is one.
        keepAside()
    }

    private fun keepAside(): T {
        path.renameTo(File("$path.bad"))
        return empty
    }

    fun write(content: T) {
        var stream: FileOutputStream? = null
        try {
            stream = file.startWrite()
            stream.write(json.encodeToString(serializer, content).encodeToByteArray())
            file.finishWrite(stream)
        } catch (_: IOException) {
            // The next change writes everything again.
            file.failWrite(stream)
        }
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
