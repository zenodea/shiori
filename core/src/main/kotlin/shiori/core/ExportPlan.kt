package shiori.core

import java.math.BigDecimal

data class FilePart(
    val index: Int,
    val chapters: List<Chapter>,
    val label: String,
)

object ExportPlan {
    /** [firstPartNumber] only changes the "Part NN" shown in labels; [FilePart.index] stays 1, 2, 3… */
    fun planParts(chapters: List<Chapter>, chaptersPerFile: Int, firstPartNumber: Int = 1): List<FilePart> {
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
                    label = "Part ${(zeroBasedIndex + firstPartNumber.coerceAtLeast(1)).toString().padStart(2, '0')} · Ch $range",
                )
            }
    }

    private fun Double.toChapterLabel(): String =
        if (isFinite()) BigDecimal.valueOf(this).stripTrailingZeros().toPlainString() else toString()
}
