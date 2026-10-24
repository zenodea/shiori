package shiori.core

import java.nio.file.Path

data class ExportRequest(
    val manga: Manga,
    val chapters: List<Chapter>,
    val route: ExportRoute,
    val chaptersPerFile: Int,
    val outputDirectory: Path,
    val kindleModel: KindleModel = KindlePresets.default,
)

data class ExportProgress(
    val completed: Int,
    val total: Int,
    val message: String? = null,
)

data class ExportResult(
    val files: List<Path>,
)

interface Exporter {
    suspend fun export(request: ExportRequest, progress: (ExportProgress) -> Unit): ExportResult
}
