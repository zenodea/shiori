package shiori.android.downloadcheck

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import shiori.android.ShioriApplication
import shiori.android.di.AppContainer
import shiori.android.di.RealContainer
import shiori.android.fake.Demo
import shiori.android.fake.FakeSources
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.engine.EngineError
import shiori.engine.EngineException
import shiori.engine.SourcesFacade
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Duration

/**
 * Real downloads over a local test server, for scripts/android-downloads-check.sh. Debug builds only,
 * and only when files/download-check names the server.
 */
object DownloadCheck {
    fun container(context: Context): AppContainer? {
        val server = File(context.filesDir, "download-check").takeIf { it.isFile }?.readText()?.trim() ?: return null
        return RealContainer(context, ServerSources(server))
    }
}

private class ServerSources(private val server: String, private val demo: SourcesFacade = FakeSources()) : SourcesFacade by demo {
    override suspend fun pages(chapterId: String): List<Page> =
        List(get("pages?$chapterId").decodeToString().trim().toInt()) { Page(it, "page?$chapterId/$it") }

    override suspend fun fetchPageImage(page: Page): ByteArray = get(page.imageUrl)
    override suspend fun fetchCover(manga: Manga): ByteArray = get("page?cover/0")

    private suspend fun get(path: String): ByteArray = runInterruptible(Dispatchers.IO) {
        val connection = URL("$server/$path").openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 20_000
        try {
            when (connection.responseCode) {
                200 -> connection.inputStream.use { it.readBytes() }
                429 -> throw EngineException(
                    EngineError.RateLimited,
                    retryAfter = connection.getHeaderField("Retry-After")?.toLongOrNull()?.let(Duration::ofSeconds),
                )
                else -> throw EngineException(EngineError.Other("The source answered ${connection.responseCode}."))
            }
        } catch (error: IOException) {
            throw EngineException(EngineError.NetworkUnavailable, error)
        } finally {
            connection.disconnect()
        }
    }
}

/** `am broadcast` with one of the actions below; the answer is the broadcast's result. */
class DownloadCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as ShioriApplication).container
        val downloads = container.downloads
        val manga = Demo.manga.firstOrNull { it.id.endsWith(":" + intent.getStringExtra("manga")) } ?: Demo.harbor
        val chapters = intent.getIntExtra("from", 1)..intent.getIntExtra("to", 1)
        val ids = chapters.map { "${manga.id}:$it" }
        runBlocking {
            when (intent.action) {
                "enqueue" -> downloads.enqueue(
                    if (intent.hasExtra("source")) manga.copy(sourceId = intent.getStringExtra("source")!!) else manga,
                    chapters.map { Chapter("${manga.id}:$it", manga.id, it.toDouble(), "Chapter $it") },
                )
                "cancelchapters" -> downloads.cancelChapters(manga, ids)
                "cancel" -> downloads.items.value.forEach { downloads.cancel(it.id) }
                "retry" -> downloads.items.value.forEach { downloads.retry(it.id) }
                "clear" -> downloads.dismissFinished()
                "remove" -> Demo.manga.forEach { downloads.removeManga(it) }
                "wifi" -> container.settings.update { it.copy(downloadOnWifiOnly = intent.getBooleanExtra("only", true)) }
                else -> Unit
            }
            downloads.library.first { it.loaded }
        }
        val items = downloads.items.value.joinToString("; ") {
            "${it.manga.title}: ${it.status} ${it.chaptersDone}/${it.chapterTotal} ${it.currentChapterPercent}% wait=${it.waitingFor} error=${it.error}"
        }
        val saved = downloads.library.value.manga.joinToString("; ") { saved -> "${saved.manga.title}=${saved.chapters.map { it.chapter.number.toInt() }}" }
        resultData = "ITEMS [$items] SAVED [$saved]"
    }
}
