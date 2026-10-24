package shiori.engine

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import shiori.core.Chapter
import shiori.core.Manga
import shiori.core.Page
import shiori.core.Source
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** A supported fetch mode exposed by Suwayomi's FetchSourceManga mutation. */
internal enum class FetchSourceMangaType { SEARCH, POPULAR, LATEST }

/** Patch action sent to updateExtension. */
internal enum class ExtensionAction { INSTALL, UPDATE, UNINSTALL }

/** GraphQL HTTP adapter for Suwayomi v2.4.2366. */
internal class SuwayomiGraphQlClient(
    private val serverUrl: HttpUrl,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(2, TimeUnit.MINUTES)
        .build(),
    private val json: Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    },
) {
    private val extensionCatalogMutex = Mutex()
    private var extensionCatalog: List<ExtensionDto>? = null
    private val sourcePreferenceMutex = Mutex()
    private val initializedCoverPreferenceSources = mutableSetOf<String>()

    suspend fun listRepositories(): List<ExtensionRepository> {
        val repositories = mutableListOf<RepositoryDto>()
        var after: String? = null
        do {
            val result = execute<RepositoriesData>(
                LIST_REPOSITORIES,
                variables("first" to JsonPrimitive(PAGE_SIZE), "after" to nullableString(after)),
            ).extensionStores
            repositories += result.nodes
            after = result.pageInfo.endCursor.takeIf { result.pageInfo.hasNextPage }
        } while (after != null)
        return repositories.map { ExtensionRepository(it.indexUrl, it.name, it.isLegacy) }
    }

    suspend fun addRepository(indexUrl: String): ExtensionRepository {
        val result = execute<AddRepositoryData>(
            ADD_REPOSITORY,
            variables("indexUrl" to JsonPrimitive(indexUrl)),
        ).addExtensionStore.extensionStore
        extensionCatalogMutex.withLock { extensionCatalog = null }
        return ExtensionRepository(result.indexUrl, result.name, result.isLegacy)
    }

    suspend fun removeRepository(indexUrl: String) {
        execute<RemoveRepositoryData>(
            REMOVE_REPOSITORY,
            variables("indexUrl" to JsonPrimitive(indexUrl)),
        ).removeExtensionStore.extensionStore
            ?: throw EngineException(EngineError.Other("Suwayomi did not find repository $indexUrl"))
        extensionCatalogMutex.withLock { extensionCatalog = null }
    }

    suspend fun listExtensions(language: String?, forceRefresh: Boolean = false): List<SourceExtension> {
        val entries = extensionCatalogMutex.withLock {
            if (forceRefresh || extensionCatalog == null) {
                extensionCatalog = execute<ExtensionsData>(REFRESH_EXTENSIONS, emptyJsonObject())
                    .fetchExtensions.extensions
            }
            extensionCatalog.orEmpty()
        }
        return entries.asSequence()
            .filter { language.isNullOrBlank() || it.lang.equals("all", ignoreCase = true) || it.lang.equals(language, ignoreCase = true) }
            .map {
                SourceExtension(
                    packageName = it.pkgName,
                    name = it.name,
                    language = it.lang,
                    versionName = it.versionName,
                    isInstalled = it.isInstalled,
                    hasUpdate = it.hasUpdate,
                    isObsolete = it.isObsolete,
                    repositoryIndexUrl = it.storeIndexUrl,
                )
            }
            .toList()
    }

    suspend fun setExtension(packageName: String, action: ExtensionAction) {
        val patch = buildJsonObject {
            when (action) {
                ExtensionAction.INSTALL -> put("install", true)
                ExtensionAction.UPDATE -> put("update", true)
                ExtensionAction.UNINSTALL -> put("uninstall", true)
            }
        }
        val result = execute<UpdateExtensionData>(
            UPDATE_EXTENSION,
            variables("id" to JsonPrimitive(packageName), "patch" to patch),
        ).updateExtension.extension
            ?: throw EngineException(EngineError.Other("Suwayomi returned no extension for $packageName"))
        if (action == ExtensionAction.INSTALL && !result.isInstalled) {
            throw EngineException(EngineError.Other("Suwayomi did not install $packageName"))
        }
        if (action == ExtensionAction.UNINSTALL && result.isInstalled) {
            throw EngineException(EngineError.Other("Suwayomi did not uninstall $packageName"))
        }
        extensionCatalogMutex.withLock {
            extensionCatalog = extensionCatalog?.map { extension ->
                if (extension.pkgName == packageName) extension.copy(
                    isInstalled = result.isInstalled,
                    versionName = result.versionName,
                    hasUpdate = result.hasUpdate,
                    isObsolete = result.isObsolete,
                ) else extension
            }
        }
    }

    suspend fun listSources(): List<Source> {
        val sources = mutableListOf<SourceDto>()
        var after: String? = null
        do {
            val result = execute<SourcesData>(
                LIST_SOURCES,
                variables("first" to JsonPrimitive(PAGE_SIZE), "after" to nullableString(after)),
            ).sources
            sources += result.nodes
            after = result.pageInfo.endCursor.takeIf { result.pageInfo.hasNextPage }
        } while (after != null)
        return sources.map { source ->
            Source(
                id = source.id,
                name = source.name,
                lang = source.lang,
                iconUrl = source.iconUrl?.takeIf(String::isNotBlank)?.let(::resolveUrl),
                extensionPackageName = source.extension?.pkgName,
            )
        }
    }

    /** Set a configurable cover-quality list to its lowest value, but only while it is untouched. */
    suspend fun initializeLowQualityCoverPreference(sourceId: String) {
        sourcePreferenceMutex.withLock {
            if (sourceId in initializedCoverPreferenceSources) return
            val preferences = execute<SourcePreferencesData>(
                SOURCE_PREFERENCES,
                variables("source" to JsonPrimitive(sourceId)),
            ).source.preferences
            val candidate = preferences.withIndex().firstNotNullOfOrNull { (index, preference) ->
                val key = preference.key.orEmpty()
                val label = preference.title.orEmpty()
                val isCoverQuality = (key.contains("quality", ignoreCase = true) && key.contains("cover", ignoreCase = true)) ||
                    (label.contains("cover", ignoreCase = true) && label.contains("quality", ignoreCase = true))
                if (!isCoverQuality || preference.entryValues.isNullOrEmpty()) return@firstNotNullOfOrNull null
                val values = preference.entryValues
                val lowestLabelIndex = preference.entries.orEmpty().indexOfFirst { entry ->
                    listOf("low", "small", "minimum", "data saver").any { entry.contains(it, ignoreCase = true) }
                }
                val valueIndex = if (lowestLabelIndex in values.indices) lowestLabelIndex else values.lastIndex
                val lowestValue = values[valueIndex]
                if (preference.currentValue != preference.default) return@firstNotNullOfOrNull null
                if (lowestValue == preference.currentValue) return@firstNotNullOfOrNull null
                index to lowestValue
            }
            if (candidate != null) {
                execute<UpdateSourcePreferenceData>(
                    UPDATE_SOURCE_PREFERENCE,
                    variables(
                        "source" to JsonPrimitive(sourceId),
                        "position" to JsonPrimitive(candidate.first),
                        "listState" to JsonPrimitive(candidate.second),
                    ),
                )
            }
            initializedCoverPreferenceSources += sourceId
        }
    }

    suspend fun fetchSourceManga(
        sourceId: String,
        type: FetchSourceMangaType,
        page: Int,
        query: String?,
    ): SourcePage<Manga> {
        if (page < 1) throw EngineException(EngineError.Other("Suwayomi source pages are 1-based"))
        val result = execute<FetchSourceMangaData>(
            FETCH_SOURCE_MANGA,
            variables(
                "source" to JsonPrimitive(sourceId),
                "type" to JsonPrimitive(type.name),
                "page" to JsonPrimitive(page),
                "query" to nullableString(query),
            ),
        ).fetchSourceManga
        return SourcePage(
            results = result.mangas.map { it.toManga(sourceId) },
            hasNextPage = result.hasNextPage,
        )
    }

    suspend fun fetchMangaDetails(mangaId: String): Manga {
        val id = parseMangaId(mangaId)
        return execute<FetchMangaDetailsData>(
            FETCH_MANGA_DETAILS,
            variables("id" to JsonPrimitive(id)),
        ).fetchMangaAndChapters.manga.toManga()
    }

    suspend fun fetchChapters(mangaId: String): List<Chapter> {
        val id = parseMangaId(mangaId)
        return execute<FetchChaptersData>(
            FETCH_CHAPTERS,
            variables("id" to JsonPrimitive(id)),
        ).fetchMangaAndChapters.chapters.map { it.toChapter() }
    }

    suspend fun fetchChapterPages(chapterId: String): List<Page> {
        val id = parseChapterId(chapterId)
        val pages = execute<FetchChapterPagesData>(
            FETCH_CHAPTER_PAGES,
            variables("chapterId" to JsonPrimitive(id)),
        ).fetchChapterPages.pages
        return pages.mapIndexed { index, path -> Page(index = index, imageUrl = resolveUrl(path)) }
    }

    suspend fun fetchPageImage(page: Page): ByteArray {
        val request = Request.Builder().url(resolveUrl(page.imageUrl)).get().build()
        return httpClient.newCall(request).awaitPageBytes()
    }

    private suspend fun Call.awaitPageBytes(): ByteArray = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) {
                    continuation.resumeWith(Result.failure(EngineException(EngineError.NetworkUnavailable, e)))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    Result.success(response.use {
                        if (it.code == 429) {
                            throw EngineException(EngineError.RateLimited, retryAfter = parseRetryAfter(it.header("Retry-After")))
                        }
                        if (!it.isSuccessful) throw EngineException(imageHttpError(it.code))
                        it.body?.bytes() ?: throw EngineException(EngineError.Other("Suwayomi returned an empty page image"))
                    })
                } catch (error: Exception) {
                    Result.failure(error)
                }
                if (!continuation.isCancelled) continuation.resumeWith(result)
            }
        })
    }

    private fun parseRetryAfter(value: String?): Duration? {
        val header = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
        header.toLongOrNull()?.let { seconds -> return Duration.ofSeconds(seconds.coerceAtLeast(0)) }
        val retryAt = runCatching { ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull()
            ?: return null
        val wait = Duration.between(Instant.now(), retryAt)
        return if (wait.isNegative) Duration.ZERO else wait
    }

    private suspend inline fun <reified T : Any> execute(query: String, variables: JsonObject): T =
        withContext(Dispatchers.IO) {
            val payload = json.encodeToString(GraphQlRequestDto(query, variables))
            val request = Request.Builder()
                .url(serverUrl.newBuilder().addPathSegments("api/graphql").build())
                .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            try {
                httpClient.newCall(request).execute().use { response ->
                    if (response.code == 429) throw EngineException(EngineError.RateLimited)
                    if (!response.isSuccessful) {
                        throw EngineException(
                            if (response.code >= 500) EngineError.NetworkUnavailable
                            else EngineError.Other("Suwayomi GraphQL returned HTTP ${response.code}"),
                        )
                    }
                    val body = response.body?.string()
                        ?: throw EngineException(EngineError.Other("Suwayomi returned an empty GraphQL response"))
                    val envelope = json.decodeFromString<GraphQlEnvelopeDto<T>>(body)
                    val errors = envelope.errors.orEmpty()
                    if (errors.isNotEmpty()) throw EngineException(mapGraphQlErrors(errors))
                    envelope.data ?: throw EngineException(EngineError.Other("Suwayomi GraphQL response contained no data"))
                }
            } catch (exception: EngineException) {
                throw exception
            } catch (exception: IOException) {
                throw EngineException(EngineError.NetworkUnavailable, exception)
            } catch (exception: kotlinx.serialization.SerializationException) {
                throw EngineException(EngineError.Other("Could not parse Suwayomi GraphQL response"), exception)
            }
        }

    private fun mapGraphQlErrors(errors: List<GraphQlErrorDto>): EngineError {
        val message = errors.joinToString("; ") { it.message }
        val code = errors.asSequence()
            .mapNotNull { it.extensions?.get("code")?.toString()?.trim('"') }
            .firstOrNull()
            .orEmpty()
        if (code.contains("RATE", ignoreCase = true) || message.contains("429") || message.contains("rate limit", ignoreCase = true)) {
            return EngineError.RateLimited
        }
        val path = errors.flatMap { error -> error.path.orEmpty().map { it.toString() } }
        if (path.any { it.contains("fetchSourceManga") || it.contains("fetchMangaAndChapters") || it.contains("fetchChapterPages") } ||
            message.contains("extension", ignoreCase = true) || message.contains("source", ignoreCase = true) ||
            message.contains("HTTP error", ignoreCase = true)
        ) {
            return EngineError.ExtensionFailed(message)
        }
        return EngineError.Other(message)
    }

    private fun imageHttpError(status: Int): EngineError = when (status) {
        404, 502, 503, 504 -> EngineError.ExtensionFailed("Source page request returned HTTP $status")
        else -> EngineError.Other("Suwayomi page route returned HTTP $status")
    }

    private fun MangaDto.toManga(sourceIdOverride: String? = null): Manga = Manga(
        id = id.toString(),
        sourceId = sourceIdOverride ?: source?.id ?: sourceId,
        title = title,
        author = author,
        description = description,
        coverUrl = thumbnailUrl?.let(::resolveUrl),
        url = url,
    )

    private fun ChapterDto.toChapter(): Chapter = Chapter(
        id = id.toString(),
        mangaId = mangaId.toString(),
        number = chapterNumber,
        name = name,
        scanlator = scanlator,
        pageCount = pageCount.takeIf { it >= 0 },
        uploadDate = uploadDate.toLongOrNull()?.takeIf { it > 0 }?.let { epochMillis ->
            runCatching { Instant.ofEpochMilli(epochMillis) }.getOrNull()
        },
    )

    private fun parseMangaId(value: String): Int = value.toIntOrNull()
        ?: throw EngineException(EngineError.Other("Invalid Suwayomi manga ID: $value"))

    private fun parseChapterId(value: String): Int = value.toIntOrNull()
        ?: throw EngineException(EngineError.Other("Invalid Suwayomi chapter ID: $value"))

    private fun resolveUrl(pathOrUrl: String): String =
        serverUrl.resolve(pathOrUrl)?.toString() ?: pathOrUrl

    private fun nullableString(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull

    private fun variables(vararg values: Pair<String, JsonElement>): JsonObject = buildJsonObject {
        values.forEach { (name, value) -> put(name, value) }
    }

    private fun emptyJsonObject() = JsonObject(emptyMap())

    @Serializable
    private data class GraphQlRequestDto(val query: String, val variables: JsonObject)

    @Serializable
    private data class GraphQlEnvelopeDto<T>(val data: T? = null, val errors: List<GraphQlErrorDto>? = null)

    @Serializable
    private data class GraphQlErrorDto(
        val message: String,
        val path: List<JsonElement>? = null,
        val extensions: JsonObject? = null,
    )

    @Serializable
    private data class RepositoryDto(
        val indexUrl: String,
        val name: String,
        val isLegacy: Boolean,
        val extensionListUrl: String? = null,
    )

    @Serializable
    private data class StoreConnectionDto(
        val totalCount: Int,
        val nodes: List<RepositoryDto>,
        val pageInfo: PageInfoDto,
    )

    @Serializable
    private data class PageInfoDto(val hasNextPage: Boolean, val endCursor: String? = null)

    @Serializable
    private data class RepositoriesData(@SerialName("extensionStores") val extensionStores: StoreConnectionDto)

    @Serializable
    private data class AddRepositoryPayloadDto(val extensionStore: RepositoryDto)

    @Serializable
    private data class AddRepositoryData(@SerialName("addExtensionStore") val addExtensionStore: AddRepositoryPayloadDto)

    @Serializable
    private data class RemoveRepositoryPayloadDto(val extensionStore: RepositoryDto? = null)

    @Serializable
    private data class RemoveRepositoryData(@SerialName("removeExtensionStore") val removeExtensionStore: RemoveRepositoryPayloadDto)

    @Serializable
    private data class ExtensionDto(
        val pkgName: String,
        val name: String,
        val lang: String,
        val isInstalled: Boolean,
        val versionName: String,
        val hasUpdate: Boolean = false,
        val isObsolete: Boolean = false,
        val storeIndexUrl: String? = null,
    )

    @Serializable
    private data class ExtensionsPayloadDto(val extensions: List<ExtensionDto>)

    @Serializable
    private data class ExtensionsData(@SerialName("fetchExtensions") val fetchExtensions: ExtensionsPayloadDto)

    @Serializable
    private data class UpdateExtensionPayloadDto(val extension: ExtensionDto? = null)

    @Serializable
    private data class UpdateExtensionData(@SerialName("updateExtension") val updateExtension: UpdateExtensionPayloadDto)

    @Serializable
    private data class SourcePreferenceDto(
        val key: String? = null,
        val title: String? = null,
        val currentValue: String? = null,
        val default: String? = null,
        val entries: List<String>? = null,
        val entryValues: List<String>? = null,
    )

    @Serializable
    private data class SourcePreferencesSourceDto(val preferences: List<SourcePreferenceDto> = emptyList())

    @Serializable
    private data class SourcePreferencesData(val source: SourcePreferencesSourceDto)

    @Serializable
    private data class UpdateSourcePreferencePayloadDto(val clientMutationId: String? = null)

    @Serializable
    private data class UpdateSourcePreferenceData(
        @SerialName("updateSourcePreference") val updateSourcePreference: UpdateSourcePreferencePayloadDto,
    )

    @Serializable
    private data class SourceDto(
        val id: String,
        val name: String,
        val lang: String,
        val iconUrl: String? = null,
        val supportsLatest: Boolean = false,
        val extension: SourceExtensionDto? = null,
    )

    @Serializable
    private data class SourceExtensionDto(val pkgName: String)

    @Serializable
    private data class SourceConnectionDto(
        val totalCount: Int,
        val nodes: List<SourceDto>,
        val pageInfo: PageInfoDto,
    )

    @Serializable
    private data class SourcesData(val sources: SourceConnectionDto)

    @Serializable
    private data class MangaPageDto(val hasNextPage: Boolean, val mangas: List<MangaDto>)

    @Serializable
    private data class FetchSourceMangaData(@SerialName("fetchSourceManga") val fetchSourceManga: MangaPageDto)

    @Serializable
    private data class MangaDto(
        val id: Int,
        val sourceId: String = "",
        val title: String,
        val author: String? = null,
        val artist: String? = null,
        val description: String? = null,
        val thumbnailUrl: String? = null,
        val url: String,
        val status: String? = null,
        val source: SourceDto? = null,
    )

    @Serializable
    private data class FetchMangaAndChaptersPayloadDto(
        val manga: MangaDto,
        val chapters: List<ChapterDto> = emptyList(),
    )

    @Serializable
    private data class FetchMangaDetailsData(
        @SerialName("fetchMangaAndChapters") val fetchMangaAndChapters: FetchMangaAndChaptersPayloadDto,
    )

    @Serializable
    private data class FetchChaptersData(
        @SerialName("fetchMangaAndChapters") val fetchMangaAndChapters: FetchMangaAndChaptersPayloadDto,
    )

    @Serializable
    private data class ChapterDto(
        val id: Int,
        val mangaId: Int,
        val name: String,
        val chapterNumber: Double,
        val scanlator: String? = null,
        val uploadDate: String = "0",
        val pageCount: Int = -1,
        val url: String = "",
        val sourceOrder: Int = 0,
    )

    @Serializable
    private data class FetchChapterPagesPayloadDto(
        val chapter: ChapterDto,
        val pages: List<String>,
    )

    @Serializable
    private data class FetchChapterPagesData(
        @SerialName("fetchChapterPages") val fetchChapterPages: FetchChapterPagesPayloadDto,
    )

    private companion object {
        const val PAGE_SIZE = 100
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        const val LIST_REPOSITORIES = """
            query ListRepositories(${'$'}first: Int!, ${'$'}after: Cursor) {
              extensionStores(first: ${'$'}first, after: ${'$'}after) {
                totalCount nodes { indexUrl name isLegacy extensionListUrl }
                pageInfo { hasNextPage endCursor }
              }
            }
        """

        const val ADD_REPOSITORY = """
            mutation AddExtensionRepository(${'$'}indexUrl: String!) {
              addExtensionStore(input: { indexUrl: ${'$'}indexUrl }) {
                extensionStore { indexUrl name isLegacy extensionListUrl }
              }
            }
        """

        const val REMOVE_REPOSITORY = """
            mutation RemoveExtensionRepository(${'$'}indexUrl: String!) {
              removeExtensionStore(input: { indexUrl: ${'$'}indexUrl }) {
                extensionStore { indexUrl name isLegacy extensionListUrl }
              }
            }
        """

        const val REFRESH_EXTENSIONS = """
            mutation RefreshExtensions {
              fetchExtensions(input: {}) {
                extensions { pkgName name lang isInstalled versionName hasUpdate isObsolete storeIndexUrl }
              }
            }
        """

        const val UPDATE_EXTENSION = """
            mutation UpdateExtension(${'$'}id: String!, ${'$'}patch: UpdateExtensionPatchInput!) {
              updateExtension(input: { id: ${'$'}id, patch: ${'$'}patch }) {
                extension { pkgName name lang isInstalled versionName hasUpdate isObsolete storeIndexUrl }
              }
            }
        """

        const val LIST_SOURCES = """
            query ListSources(${'$'}first: Int!, ${'$'}after: Cursor) {
              sources(first: ${'$'}first, after: ${'$'}after) {
                totalCount nodes { id name lang iconUrl supportsLatest extension { pkgName } }
                pageInfo { hasNextPage endCursor }
              }
            }
        """

        const val SOURCE_PREFERENCES = """
            query SourcePreferences(${'$'}source: LongString!) {
              source(id: ${'$'}source) {
                preferences {
                  ... on ListPreference { key title currentValue default entries entryValues }
                }
              }
            }
        """

        const val UPDATE_SOURCE_PREFERENCE = """
            mutation UpdateSourcePreference(${'$'}source: LongString!, ${'$'}position: Int!, ${'$'}listState: String!) {
              updateSourcePreference(input: {
                source: ${'$'}source,
                change: { position: ${'$'}position, listState: ${'$'}listState }
              }) { clientMutationId }
            }
        """

        const val FETCH_SOURCE_MANGA = """
            mutation FetchSourceManga(
              ${'$'}source: LongString!,
              ${'$'}type: FetchSourceMangaType!,
              ${'$'}page: Int!,
              ${'$'}query: String
            ) {
              fetchSourceManga(input: { source: ${'$'}source, type: ${'$'}type, page: ${'$'}page, query: ${'$'}query }) {
                hasNextPage
                mangas { id title author thumbnailUrl url }
              }
            }
        """

        const val FETCH_MANGA_DETAILS = """
            mutation FetchMangaDetails(${'$'}id: Int!) {
              fetchMangaAndChapters(input: { id: ${'$'}id, fetchManga: true, fetchChapters: false }) {
                manga { id sourceId title author description thumbnailUrl url source { id name lang iconUrl } }
              }
            }
        """

        const val FETCH_CHAPTERS = """
            mutation FetchMangaChapters(${'$'}id: Int!) {
              fetchMangaAndChapters(input: { id: ${'$'}id, fetchManga: true, fetchChapters: true }) {
                manga { id sourceId title author description thumbnailUrl url source { id name lang iconUrl } }
                chapters { id mangaId name chapterNumber scanlator uploadDate pageCount url sourceOrder }
              }
            }
        """

        const val FETCH_CHAPTER_PAGES = """
            mutation FetchChapterPages(${'$'}chapterId: Int!) {
              fetchChapterPages(input: { chapterId: ${'$'}chapterId }) {
                chapter { id mangaId name chapterNumber scanlator uploadDate pageCount }
                pages
              }
            }
        """
    }
}
