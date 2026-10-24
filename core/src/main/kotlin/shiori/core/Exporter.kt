package shiori.core

import java.nio.file.Path

data class ExportRequest(
    val manga: Manga,
    val chapters: List<Chapter>,
    val route: ExportRoute,
    val chaptersPerFile: Int,
    val outputDirectory: Path,
    val kindleModel: KindleModel = KindlePresets.default,
    val splitSpreads: Boolean = true,
    val rightToLeft: Boolean = true,
    val jpegQuality: Float = 0.85f,
    val cropPageMargins: Boolean = true,
    val appearance: ExportAppearance = ExportAppearance(),
) {
    val bookTitle: String get() = appearance.resolvedTitle(manga.title)
}

data class ExportProgress(
    val completed: Int,
    val total: Int,
    val message: String? = null,
    val phase: String? = null,
    val partIndex: Int? = null,
    val partCount: Int? = null,
    val chapterName: String? = null,
    val page: Int? = null,
    val pageCount: Int? = null,
    val chapterId: String? = null,
)

data class ExportWarning(
    val message: String,
    val chapterName: String? = null,
)

data class ExportedFile(
    val path: Path,
    val sizeBytes: Long,
)

data class ExportResult(
    val files: List<Path>,
    val warnings: List<ExportWarning> = emptyList(),
    val writtenFiles: List<ExportedFile> = emptyList(),
)

interface Exporter {
    suspend fun export(request: ExportRequest, progress: (ExportProgress) -> Unit): ExportResult
}
