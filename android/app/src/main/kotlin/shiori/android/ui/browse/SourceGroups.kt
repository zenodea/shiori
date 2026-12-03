package shiori.android.ui.browse

import shiori.core.Source
import java.util.Locale

/** One chip: an extension often brings the same source once per language. */
data class SourceGroup(val key: String, val name: String, val sources: List<Source>) {
    val iconUrl: String? get() = sources.first().iconUrl

    /** The source for the language chosen last, else the device's language, English, or the first. */
    fun source(language: String?): Source {
        fun of(code: String?) = code?.let { wanted -> sources.firstOrNull { it.lang.equals(wanted, ignoreCase = true) } }
        return of(language) ?: of(Locale.getDefault().toLanguageTag()) ?: of(Locale.getDefault().language) ?: of("en") ?: sources.first()
    }
}

fun List<Source>.grouped(): List<SourceGroup> =
    groupBy { "${it.extensionPackageName ?: it.id}|${it.name}" }.map { (key, sources) -> SourceGroup(key, sources.first().name, sources) }
