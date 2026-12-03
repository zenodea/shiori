package shiori.android.ui.repositories

import shiori.engine.SourceExtension

/** The extension list as it is drawn. Built off the main thread: repositories list thousands. */
sealed interface ExtensionRow {
    val key: String

    data class Header(val title: String) : ExtensionRow {
        override val key get() = "header:$title"
    }

    data class Item(val extension: SourceExtension, val detail: String) : ExtensionRow {
        override val key get() = extension.packageName
    }
}

/** Updates, then installed, then the rest. [language] narrows only the rest, so what is installed stays in reach. */
fun extensionRows(extensions: List<SourceExtension>, query: String, language: String?): List<ExtensionRow> {
    val wanted = query.trim()
    val found = extensions.filter { wanted.isEmpty() || it.name.contains(wanted, ignoreCase = true) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    val (installed, others) = found.partition { it.isInstalled }
    val (updates, current) = installed.partition { it.hasUpdate }
    val available = others.filter { language == null || it.language == language || it.language.equals("all", ignoreCase = true) }
    return buildList {
        fun section(title: String, list: List<SourceExtension>) {
            if (list.isEmpty()) return
            add(ExtensionRow.Header("$title (${list.size})"))
            list.forEach { add(ExtensionRow.Item(it, it.detail())) }
        }
        section("Updates", updates)
        section("Installed", current)
        section("Available", available)
    }
}

fun SourceExtension.detail(): String =
    if (isObsolete) "${languageName(language)} · No longer in its repository" else "${languageName(language)} · $versionName"

/** Languages to choose from, by name. Extensions in all languages always show. */
fun extensionLanguages(extensions: List<SourceExtension>): List<String> =
    extensions.filterNot { it.isInstalled }.map { it.language }.distinct()
        .filterNot { it.equals("all", ignoreCase = true) || it.isBlank() }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { languageName(it) })
