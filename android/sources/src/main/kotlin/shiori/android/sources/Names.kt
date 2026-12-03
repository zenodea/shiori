package shiori.android.sources

/** Text in dialogs and lists where somebody who is not trusted yet chose the words. */
private const val MAX_NAME = 100

/** Letters by name that show nothing: a Braille blank and Hangul fillers. */
private val BLANK_LETTERS = setOf(0x2800, 0x115F, 0x1160, 0x3164, 0xFFA0)

/**
 * [text] as one short line: without control and format characters (which include those that turn text around), runs of
 * blanks as one space, at most three marks on one letter, and cut after [limit]. May be empty.
 */
internal fun cleanName(text: String, limit: Int = MAX_NAME): String {
    val out = StringBuilder()
    var isGap = false
    var marks = 0
    var at = 0
    while (at < text.length) {
        val code = text.codePointAt(at)
        at += Character.charCount(code)
        if (Character.isWhitespace(code) || Character.isSpaceChar(code) || code in BLANK_LETTERS) {
            isGap = out.isNotEmpty()
            continue
        }
        when (Character.getType(code).toByte()) {
            Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE -> continue
            Character.NON_SPACING_MARK, Character.ENCLOSING_MARK -> if (++marks > 3) continue
            else -> marks = 0
        }
        if (out.length + (if (isGap) 1 else 0) + Character.charCount(code) > limit) return out.append('…').toString()
        if (isGap) out.append(' ')
        isGap = false
        out.appendCodePoint(code)
    }
    return out.toString()
}

/** At most [limit] long, without splitting a character. */
internal fun String.cut(limit: Int): String = when {
    length <= limit -> this
    this[limit - 1].isHighSurrogate() -> substring(0, limit - 1)
    else -> substring(0, limit)
}
