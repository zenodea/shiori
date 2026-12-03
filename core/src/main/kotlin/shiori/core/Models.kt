package shiori.core

import java.time.Instant

data class Source(
    val id: String,
    val name: String,
    val lang: String,
    val iconUrl: String? = null,
    val extensionPackageName: String? = null,
    val supportsLatest: Boolean = true,
)

data class Manga(
    val id: String,
    val sourceId: String,
    val title: String,
    val author: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val url: String,
)

data class Chapter(
    val id: String,
    val mangaId: String,
    val number: Double,
    val name: String,
    val scanlator: String? = null,
    val pageCount: Int? = null,
    val uploadDate: Instant? = null,
)

data class Page(
    val index: Int,
    val imageUrl: String,
)

enum class SupportTier {
    TESTED,
    EXPECTED,
    EXPERIMENTAL,
}

data class KindleModel(
    val id: String,
    val displayName: String,
    val family: String,
    val year: Int,
    val screenInches: Double,
    val widthPx: Int,
    val heightPx: Int,
    val color: Boolean,
    val supportTier: SupportTier,
)

enum class ExportRoute {
    SEND_TO_KINDLE,
    USB,
}
