package shiori.android.sources.live

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import shiori.android.sources.createSourcesFacade
import shiori.core.Source
import shiori.engine.EngineException
import shiori.engine.ExtensionNotTrustedException
import shiori.engine.ExtensionSigner
import shiori.engine.SourcesFacade
import shiori.engine.TrustCheck
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

/** The whole way from an empty app to a page image. Lives in the app so that the minified build is what runs. */
object LiveFlow {
    @JvmStatic
    fun run(
        context: Context,
        repository: String,
        packageName: String,
        language: String,
        query: String,
        log: (String) -> Unit,
    ) = runBlocking { withTimeout(8.minutes) { flow(createSourcesFacade(context), repository, packageName, language, query, savedIds(context), File(context.filesDir, "extensions"), log) } }

    /** In a new process, with nothing but the ids an earlier [run] wrote down. */
    @JvmStatic
    fun runAfterRestart(context: Context, log: (String) -> Unit) = runBlocking {
        withTimeout(3.minutes) {
            val (mangaId, chapterId) = savedIds(context).readLines()
            val sources = createSourcesFacade(context)
            check(sources.chapters(mangaId).any { it.id == chapterId }) { "chapter id changed" }
            val page = sources.pages(chapterId).last()
            log("after restart: last page ${page.index}, ${sources.fetchPageImage(page).size} bytes")
        }
    }

    /** In a new process, after an earlier [run]: the app's state turns out to be damaged. */
    @JvmStatic
    fun runWithDamagedState(context: Context, packageName: String, log: (String) -> Unit) = runBlocking {
        withTimeout(3.minutes) {
            File(context.filesDir, "sources/sources.json").writeText("{ damaged")
            val sources = createSourcesFacade(context)
            check(sources.listSources().isEmpty()) { "something loaded although no trust is known" }
            val found = sources.listExtensions().single()
            check(found.packageName == packageName && found.isInstalled) { "the extension was lost: $found" }
            log("damaged state: ${found.loadError}")
            val refusal = try {
                sources.retryExtension(packageName)
                error("loaded without trust")
            } catch (e: ExtensionNotTrustedException) {
                e.check as TrustCheck.NeedsConfirmation
            }
            sources.trust(refusal.signer)
            log("confirmed again: ${sources.listSources().size} sources")
            check(sources.listSources().isNotEmpty()) { "did not come back" }
        }
    }

    private fun savedIds(context: Context) = File(context.filesDir, "live-ids")

    private suspend fun flow(
        sources: SourcesFacade,
        repository: String,
        packageName: String,
        language: String,
        query: String,
        ids: File,
        extensions: File,
        log: (String) -> Unit,
    ) {
        check(sources.listSources().isEmpty() && sources.listRepositories().isEmpty()) { "needs a freshly installed app" }
        val added = sources.addRepository(repository)
        check(sources.listRepositories().any { it.indexUrl == added.indexUrl }) { "repository not listed" }
        log("repository added: legacy=${added.isLegacy}")
        val all = sources.refreshExtensions()
        val filtered = sources.listExtensions(language)
        check(filtered.size in 1 until all.size) { "language filter: ${filtered.size} of ${all.size}" }
        log("extensions: ${all.size}, for $language: ${filtered.size}, nsfw: ${all.count { it.isNsfw }}")

        val check = sources.check(packageName)
        check(check is TrustCheck.NeedsConfirmation) { "expected NeedsConfirmation, got $check" }
        try {
            sources.installExtension(packageName)
            error("installed without trust")
        } catch (e: ExtensionNotTrustedException) {
            check(e.check is TrustCheck.NeedsConfirmation) { "refused with ${e.check}" }
        }
        check(sources.listSources().isEmpty()) { "something loaded without trust" }
        log("refused without trust: ${check.signer.fingerprint}")

        sources.trust(check.signer)
        sources.installExtension(packageName)
        val installed = sources.listSources()
        check(sources.listExtensions().single { it.packageName == packageName }.let { it.isInstalled && it.loadError == null })
        log("installed: ${installed.size} sources")

        val source = installed.first { it.lang == language }
        val preferences = sources.sourcePreferences(source.id)
        log("preferences: ${preferences.size}")
        browse(sources, source, query, ids, log)

        check(!sources.restartNeeded.value) { "a restart is asked for although nothing was stopped" }
        revokeWhileBusy(sources, source, check.signer, log)
        check(sources.restartNeeded.value) { "the code ran, so only a restart ends it" }
        check(sources.listSources().isEmpty()) { "sources stayed after trust was revoked" }
        sources.trust(check.signer)
        check(sources.listSources().size == installed.size) { "sources did not come back with trust" }
        sources.updateExtension(packageName)
        check(sources.listSources().map(Source::id) == installed.map(Source::id)) { "source ids changed on reinstall" }
        log("revoke, trust and reinstall ok")

        val file = extensions.listFiles()!!.single { it.name.endsWith(".apk") }
        check(!file.canWrite()) { "the extension file is writable" }
        val original = file.readBytes()
        file.setWritable(true)
        file.writeBytes(original.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() })
        try {
            sources.retryExtension(packageName)
            error("an altered file was loaded")
        } catch (e: ExtensionNotTrustedException) {
            check(e.check is TrustCheck.Rejected) { "refused with ${e.check}" }
        }
        check(sources.listSources().isEmpty()) { "an altered extension still has sources" }
        check(sources.listExtensions().single { it.packageName == packageName }.loadError != null)
        sources.uninstallExtension(packageName)
        check(!file.exists()) { "uninstall left the file" }
        sources.installExtension(packageName)
        check(sources.listSources().size == installed.size)
        log("altered file refused, uninstall and install ok")
    }

    /** Requests that are waiting for the site end as soon as trust is revoked. */
    private suspend fun revokeWhileBusy(sources: SourcesFacade, source: Source, signer: ExtensionSigner, log: (String) -> Unit) =
        coroutineScope {
            val requests = List(12) { page -> async { runCatching { sources.popularPage(source.id, page + 2) }.exceptionOrNull() } }
            delay(50.milliseconds)
            val took = measureTime {
                sources.revoke(signer)
                requests.awaitAll()
            }
            val errors = requests.awaitAll().filterNotNull()
            check(took < 3.seconds) { "stopping took $took" }
            check(errors.isNotEmpty() && errors.all { it is EngineException }) { "ended with $errors" }
            log("revoked while busy: ${errors.size} requests ended within $took")
        }

    private suspend fun browse(sources: SourcesFacade, source: Source, query: String, ids: File, log: (String) -> Unit) {
        val found = sources.searchPage(source.id, query, 1)
        val popular = sources.popularPage(source.id, 1)
        check(found.results.isNotEmpty() && popular.results.isNotEmpty())
        log("search: ${found.results.size}, popular: ${popular.results.size}, more: ${popular.hasNextPage}")
        if (source.supportsLatest) {
            val latest = sources.latestPage(source.id, 1)
            check(latest.results.isNotEmpty())
            log("latest: ${latest.results.size}")
        }
        val cover = sources.fetchCover(popular.results.first { it.coverUrl != null })
        log("cover: ${cover.size} bytes")
        check(sources.popularPage(source.id, 1).results.map { it.id } == popular.results.map { it.id }) { "ids changed" }
        for (manga in found.results + popular.results) {
            val details = sources.details(manga.id)
            check(details.id == manga.id && details.title.isNotBlank())
            for (chapter in sources.chapters(manga.id).take(3)) {
                // Some entries only link to another site, which the extension reports as an error.
                val pages = runCatching { sources.pages(chapter.id) }.getOrNull() ?: continue
                val image = sources.fetchPageImage(pages.first())
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(image, 0, image.size, size)
                check(size.outWidth > 0) { "not an image" }
                ids.writeText(manga.id + "\n" + chapter.id)
                log("details, chapters, ${pages.size} pages, image ${image.size} bytes ${size.outWidth}x${size.outHeight}")
                return
            }
        }
        error("no chapter with pages found")
    }
}
