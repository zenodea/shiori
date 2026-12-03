package shiori.android.ui.repositories

import java.net.IDN

private const val NAME = 100
private const val ISOLATE = '\u2068'
private const val END = '\u2069'

/**
 * A name from an index as the interface shows it: one line, no control or direction characters, not long, and isolated
 * so that it cannot turn the text around it. Empty when nothing is left.
 */
internal fun String.shownName(): String {
    val clean = StringBuilder()
    var marks = 0
    var index = 0
    // Enough to fill the line even when half of it is dropped; an index may send megabytes.
    val end = minOf(length, NAME * 10)
    while (index < end) {
        val code = codePointAt(index)
        index += Character.charCount(code)
        val type = Character.getType(code).toByte()
        val mark = type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK
        marks = if (mark) marks + 1 else 0
        when {
            Character.isWhitespace(code) || Character.isSpaceChar(code) -> clean.append(' ')
            type == Character.CONTROL || type == Character.FORMAT || type == Character.SURROGATE ||
                type == Character.PRIVATE_USE || type == Character.UNASSIGNED -> {}
            // Piled up they cover what is above and below.
            mark && marks > 3 -> {}
            else -> clean.appendCodePoint(code)
        }
    }
    val text = clean.replace(Regex(" +"), " ").trim()
    val cut = if (text.length <= NAME) text else text.take(NAME - 1).let { if (it.last().isHighSurrogate()) it.dropLast(1) else it } + "…"
    return if (cut.isEmpty()) "" else buildString { append(ISOLATE).append(cut).append(END) }
}

/** Host and the rest, as the address is asked for: nothing but plain characters, so none can pretend to be another. */
internal fun shownAddress(url: String): Pair<String, String> {
    val rest = url.removePrefix("https://")
    if (rest == url) return "" to url.plain()
    val host = rest.takeWhile { it != '/' && it != '?' && it != '#' }
    val ascii = try {
        IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).lowercase()
    } catch (_: IllegalArgumentException) {
        host
    }
    return ascii.plain() to rest.drop(host.length).plain()
}

private fun String.plain(): String = buildString {
    this@plain.encodeToByteArray().forEach { byte ->
        val char = byte.toInt().toChar()
        if (byte > 0x20 && byte < 0x7f) append(char) else append("%%%02X".format(byte.toInt() and 0xff))
    }
}
