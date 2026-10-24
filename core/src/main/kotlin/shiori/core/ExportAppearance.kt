package shiori.core

/** Per-selection settings, captured immutably when an export is queued. */
data class ExportAppearance(
    val title: String = "",
    val coverLabelEnabled: Boolean = false,
    val coverLabelTemplate: String = DEFAULT_COVER_LABEL,
    /** The number the first file is given, so a series can be exported in batches (e.g. Part 06 onward). */
    val firstPartNumber: Int = 1,
    val coverLabelPosition: CoverLabelPosition = CoverLabelPosition.LEFT,
) {
    /** The number shown for the [partIndex]-th file (1-based) of this export. */
    fun partNumber(partIndex: Int): Int = partIndex + firstPartNumber.coerceIn(1, MAX_FIRST_PART_NUMBER) - 1

    fun resolvedTitle(originalTitle: String): String = sanitizeExportText(title, MAX_TITLE_LENGTH).trim()
        .ifBlank { sanitizeExportText(originalTitle).trim().ifBlank { "Manga" } }

    /** Expand against the FINAL group, including groups created by the size cap. */
    fun labelFor(partIndex: Int, chapters: List<Chapter>): String? {
        if (!coverLabelEnabled) return null
        val range = ExportPlan.planParts(chapters, chapters.size.coerceAtLeast(1))
            .firstOrNull()?.label?.substringAfter(" · Ch ").orEmpty()
        return sanitizeExportText(coverLabelTemplate, MAX_LABEL_LENGTH)
            .replace("{part}", partNumber(partIndex).toString().padStart(2, '0'))
            .replace("{chapters}", range)
            .trim().takeIf(String::isNotBlank)
    }

    companion object {
        const val DEFAULT_COVER_LABEL = "Part {part}"
        // Limits count Unicode code points, not UTF-16 code units.
        const val MAX_TITLE_LENGTH = 120
        const val MAX_LABEL_LENGTH = 80
        const val MAX_FIRST_PART_NUMBER = 999
    }
}

/** Where the cover label is drawn: a vertical strip on a side edge, or a horizontal band. */
enum class CoverLabelPosition { LEFT, RIGHT, TOP, BOTTOM }

/** Valid Unicode/XML text, truncated without splitting emoji or supplementary CJK. */
fun sanitizeExportText(value: String, maxCodePoints: Int = Int.MAX_VALUE): String = buildString {
    require(maxCodePoints >= 0)
    var count = 0
    for (point in value.codePoints().toArray()) {
        if (point in 0xD800..0xDFFF || point == 0xFFFE || point == 0xFFFF || Character.isISOControl(point)) continue
        if (count == maxCodePoints) break
        appendCodePoint(point)
        count++
    }
}
