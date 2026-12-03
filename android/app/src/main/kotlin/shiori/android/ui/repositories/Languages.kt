package shiori.android.ui.repositories

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val names = ConcurrentHashMap<Pair<String, Locale>, String>()

/** "English", "Portuguese (Brazil)", "All languages"; the code itself when nobody knows it. */
fun languageName(code: String): String {
    val display = Locale.getDefault()
    return names.getOrPut(code to display) {
        when (code.lowercase()) {
            "", "all" -> "All languages"
            "other" -> "Other"
            else -> Locale.forLanguageTag(code.replace('_', '-')).getDisplayName(display)
                .ifBlank { code }.replaceFirstChar { it.titlecase(display) }
        }
    }
}

/** "EN", "PT-BR", "All". */
fun languageCode(code: String): String = if (code.equals("all", ignoreCase = true)) "All" else code.replace('_', '-').uppercase(Locale.ROOT)
