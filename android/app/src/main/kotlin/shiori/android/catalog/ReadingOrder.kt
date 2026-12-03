package shiori.android.catalog

import shiori.app.library.LibraryState
import shiori.core.Chapter
import shiori.core.Manga

/**
 * Every chapter once, first chapter first: what the source lists ([listed], in its order; empty when
 * it cannot say) and what is on the device ([saved]).
 *
 * What is saved always stays in the list, because it can always be read. As in the library, a saved
 * chapter is the listed one when id and number match. Where only the id matches, the saved one takes
 * the row, since it is the one that opens from the device. A saved chapter whose id is no longer
 * listed takes the row of a listed one with the same number, scanlator and name: the source gave it
 * a new address.
 *
 * Numbers decide the order when the source numbers every chapter and the numbers fit its list: they
 * only rise or only fall, or nobody uses one twice. Otherwise they start again in every volume, or
 * mean nothing, and the order is the source's, which lists the newest first. Saved chapters it does
 * not list go where their number belongs, or to the end.
 */
fun readingOrder(listed: List<Chapter>, saved: List<Chapter>): List<Chapter> {
    val savedById = saved.associateBy { it.id }
    val source = listed.distinctBy { it.id }
    val sourceIds = source.mapTo(HashSet()) { it.id }
    val unlisted = saved.filterNotTo(ArrayList()) { it.id in sourceIds }
    val moved = unlisted.groupByTo(HashMap()) { Same(it) }.mapValues { ArrayDeque(it.value) }
    val rows = source.map { chapter ->
        savedById[chapter.id] ?: moved[Same(chapter)]?.takeIf { chapter.hasNumber }?.removeFirstOrNull() ?: chapter
    }
    val placed = rows.mapTo(HashSet()) { it.id }
    val rest = unlisted.filterNot { it.id in placed }.distinctBy { it.id }.sortedBy { it.sortNumber }
    return merge(inOrder(rows), rest)
}

/**
 * What can be shown of [manga] now, in [readingOrder]: the saved chapters at once, with the source's
 * ones when it has answered ([listed] is null until then). Null while there is nothing to show yet.
 */
fun LibraryState.chaptersOf(manga: Manga, listed: List<Chapter>?): List<Chapter>? {
    if (!loaded) return null
    val saved = this.manga.firstOrNull { it.manga.isSame(manga) }
    return if (listed == null && saved == null) null else readingOrder(listed.orEmpty(), saved?.chapters.orEmpty().map { it.chapter })
}

/**
 * The chapter to read after (or before) [chapterId] in a list in [readingOrder]. Other scanlators'
 * versions of the same number are skipped, and the same scanlator is preferred.
 */
fun List<Chapter>.neighbour(chapterId: String, forward: Boolean): Chapter? {
    val index = indexOfFirst { it.id == chapterId }
    if (index < 0) return null
    val current = this[index]
    // Away from the current chapter, in either direction.
    val ahead = if (forward) subList(index + 1, size) else subList(0, index).asReversed()
    val sameNumber = ahead.takeWhile { it.sharesNumber(current) }
    // One scanlator's "part 1" and "part 2" of a number are both read.
    sameNumber.firstOrNull { it.team == current.team && it.name != current.name }?.let { return it }
    val next = ahead.getOrNull(sameNumber.size) ?: return null
    val versions = ahead.drop(sameNumber.size).takeWhile { it === next || it.sharesNumber(next) }
    val team = if (versions.any { it.team == current.team }) current.team else (if (forward) next else versions.last()).team
    return versions.first { it.team == team }
}

private data class Same(val number: Double, val team: String?, val name: String) {
    constructor(chapter: Chapter) : this(chapter.number, chapter.team, chapter.name)
}

private val Chapter.hasNumber: Boolean get() = number.isFinite() && number >= 0
private val Chapter.sortNumber: Double get() = if (hasNumber) number else Double.POSITIVE_INFINITY
private val Chapter.team: String? get() = scanlator?.trim()?.ifEmpty { null }
private fun Chapter.sharesNumber(other: Chapter) = hasNumber && number == other.number

private fun inOrder(source: List<Chapter>): List<Chapter> {
    val steps = source.zipWithNext { a, b -> b.number.compareTo(a.number) }
    val rising = steps.count { it > 0 }
    val falling = steps.count { it < 0 }
    val unique = source.distinctBy { it.number to it.team }.size == source.size
    val numbersDecide = source.all { it.hasNumber } && (rising == 0 || falling == 0 || unique)
    if (!numbersDecide) return source.asReversed()
    // Sorting is stable: chapters of one number stay as the source has them.
    return (if (rising > falling) source else source.asReversed()).sortedBy { it.number }
}

/** [extra] is sorted. */
private fun merge(ordered: List<Chapter>, extra: List<Chapter>): List<Chapter> {
    if (extra.isEmpty()) return ordered
    val result = ArrayList<Chapter>(ordered.size + extra.size)
    var next = 0
    for (chapter in extra) {
        while (next < ordered.size && (!ordered[next].hasNumber || ordered[next].number <= chapter.sortNumber)) result += ordered[next++]
        result += chapter
    }
    return result.apply { addAll(ordered.subList(next, ordered.size)) }
}
