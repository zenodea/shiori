package shiori.core

import java.math.BigDecimal

data class FilePart(
    val index: Int,
    val chapters: List<Chapter>,
    val label: String,
)

object ExportPlan {
    fun planParts(chapters: List<Chapter>, chaptersPerFile: Int): List<FilePart> {
        require(chaptersPerFile > 0) { "chaptersPerFile must be greater than zero" }

        return chapters
            .chunked(chaptersPerFile)
            .mapIndexed { zeroBasedIndex, partChapters ->
                val firstNumber = partChapters.first().number.toChapterLabel()
                val lastNumber = partChapters.last().number.toChapterLabel()
                val range = if (firstNumber == lastNumber) firstNumber else "$firstNumber–$lastNumber"
                val partIndex = zeroBasedIndex + 1
                FilePart(
                    index = partIndex,
                    chapters = partChapters,
                    label = "Part ${partIndex.toString().padStart(2, '0')} · Ch $range",
                )
            }
    }

    private fun Double.toChapterLabel(): String =
        if (isFinite()) BigDecimal.valueOf(this).stripTrailingZeros().toPlainString() else toString()
}
