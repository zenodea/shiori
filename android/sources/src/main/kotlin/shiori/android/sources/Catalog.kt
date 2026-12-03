package shiori.android.sources

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import shiori.engine.EngineError
import shiori.engine.EngineException
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** The user's repositories and the extensions they offer. Lists are kept on disk so that they show offline. */
internal class Catalog(
    private val store: SourcesStore,
    private val fetcher: HttpsFetcher,
    private val directory: File,
) {
    private val lists = ConcurrentHashMap<String, List<CatalogEntry>>()

    /** An extension and the repository that offers it. */
    data class Offer(val entry: CatalogEntry, val repository: RepositoryRecord)

    suspend fun add(address: String): RepositoryRecord {
        val info = describe(address)
        val record = RepositoryRecord(info.indexUrl, info.name, info.signingKey, info.isLegacy, info.extensionListUrl)
        fetch(record) // A repository whose list cannot be read is not added.
        store.update { state ->
            // Adding it again keeps its place and refreshes what it says about itself.
            val others = state.repositories.filter { it.indexUrl != record.indexUrl }
            val index = state.repositories.indexOfFirst { it.indexUrl == record.indexUrl }.takeIf { it >= 0 } ?: others.size
            state.copy(repositories = others.toMutableList().apply { add(index, record) })
        }
        return record
    }

    fun remove(indexUrl: String) {
        if (store.state.value.repositories.none { it.indexUrl == indexUrl }) {
            fail(EngineError.Other("This repository is not registered."))
        }
        store.update { state -> state.copy(repositories = state.repositories.filter { it.indexUrl != indexUrl }) }
        lists.remove(indexUrl)
        cacheFile(indexUrl).delete()
    }

    /** Every offer. One repository that cannot be read does not hide the others; if none can, its error is thrown. */
    suspend fun offers(refresh: Boolean = false): List<Offer> = coroutineScope {
        val results = store.state.value.repositories.map { repository ->
            async {
                try {
                    Result.success(list(repository, refresh).map { Offer(it, repository) })
                } catch (e: EngineException) {
                    // A failed refresh still shows what was known.
                    val known = if (refresh) runCatching { list(repository, refresh = false) }.getOrNull() else null
                    if (known != null) Result.success(known.map { Offer(it, repository) }) else Result.failure(e)
                }
            }
        }.awaitAll()
        if (results.isNotEmpty() && results.all { it.isFailure }) results.first().getOrThrow()
        results.flatMap { it.getOrDefault(emptyList()) }
    }

    private suspend fun list(repository: RepositoryRecord, refresh: Boolean): List<CatalogEntry> {
        if (refresh) return fetch(repository)
        lists[repository.indexUrl]?.let { return it }
        val cached = cacheFile(repository.indexUrl)
        val entries = if (cached.isFile) runCatching { parse(repository, cached.readBytes()) }.getOrNull() else null
        return entries?.also { lists[repository.indexUrl] = it } ?: fetch(repository)
    }

    private suspend fun fetch(repository: RepositoryRecord): List<CatalogEntry> {
        val url = when {
            repository.extensionListUrl != null -> repository.extensionListUrl
            repository.isLegacy -> legacyBase(repository.indexUrl) + "/index.min.json"
            else -> repository.indexUrl
        }
        val bytes = fetcher.bytes(url, RepositoryIndex.MAX_INDEX_BYTES)
        val entries = parse(repository, bytes)
        keep(cacheFile(repository.indexUrl), bytes)
        lists[repository.indexUrl] = entries
        return entries
    }

    /** Only for showing the list offline, so a full disk is not an error. */
    private fun keep(file: File, bytes: ByteArray) {
        val temporary = File(file.path + ".tmp")
        try {
            directory.mkdirs()
            temporary.writeBytes(bytes)
            temporary.renameTo(file)
        } catch (_: IOException) {
            temporary.delete()
        }
    }

    private fun parse(repository: RepositoryRecord, bytes: ByteArray) = if (repository.isLegacy) {
        RepositoryIndex.legacyExtensions(bytes, legacyBase(repository.indexUrl))
    } else {
        RepositoryIndex.extensions(bytes, isSeparateList = repository.extensionListUrl != null)
    }

    private suspend fun describe(address: String, hops: Int = 0): RepositoryInfo {
        if (hops > 3) fail(EngineError.Other("The repository points to itself."))
        // As it is asked for: the trust dialog shows this, and the text may hold line breaks or a fragment of any kind.
        val url = HttpsFetcher.httpsUrl(address).newBuilder().fragment(null).build().toString()
        return when (val document = RepositoryIndex.parse(fetcher.bytes(url, RepositoryIndex.MAX_INDEX_BYTES))) {
            RepositoryIndex.Document.LegacyList -> {
                if (!url.endsWith("/index.min.json")) fail(EngineError.Other("This is not a repository address."))
                describe(url.removeSuffix("index.min.json") + "repo.json", hops + 1)
            }
            is RepositoryIndex.Document.LegacyRepository -> when {
                !document.indexV2.isNullOrBlank() -> describe(document.indexV2, hops + 1)
                url.endsWith("/repo.json") -> document.info(url)
                else -> fail(EngineError.Other("This is not a repository address."))
            }
            is RepositoryIndex.Document.Store -> document.info(url)
        }
    }

    private fun legacyBase(indexUrl: String) = indexUrl.removeSuffix("/repo.json")

    private fun cacheFile(indexUrl: String): File {
        val name = MessageDigest.getInstance("SHA-256").digest(indexUrl.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(directory, name)
    }
}
