package shiori.android.ui.settings

/** One entry of the licences screen. [asset] is the full text, in `assets/licenses`. */
internal data class Licence(val title: String, val licence: String, val asset: String)

private const val APACHE = "Apache-2.0.txt"

/**
 * What the Android app contains. The build puts LICENSE, THIRD_PARTY_NOTICES.md and the Mihon notice into the assets
 * (`packageNotices`) and checks that the notices name every library (`checkNotices`); `SettingsTest` checks that this
 * list has everything the notices name.
 */
internal val licences = listOf(
    Licence("Shiori", "Apache License 2.0", APACHE),
    Licence("Third-party components", "Notices for all Shiori apps", "THIRD_PARTY_NOTICES.md"),
    Licence("AndroidX and Jetpack Compose", "Apache License 2.0", APACHE),
    Licence("apksig", "Apache License 2.0", APACHE),
    Licence("Brotli decoder", "MIT License", "Brotli-MIT.txt"),
    Licence("Figtree", "SIL Open Font License 1.1", "Figtree-OFL.txt"),
    Licence("Guava ListenableFuture", "Apache License 2.0", APACHE),
    Licence("Injekt", "MIT License", "Injekt-MIT.txt"),
    Licence("Inter", "SIL Open Font License 1.1", "Inter-OFL.txt"),
    Licence("jsoup", "MIT License", "jsoup-MIT.txt"),
    Licence("JSpecify", "Apache License 2.0", APACHE),
    Licence("Kotlin and kotlinx libraries", "Apache License 2.0", APACHE),
    Licence("Mihon extension interface", "Apache License 2.0", "Mihon-NOTICE.md"),
    Licence("Noto Serif JP", "SIL Open Font License 1.1", "NotoSerifJP-OFL.txt"),
    Licence("OkHttp and Okio", "Apache License 2.0", APACHE),
    Licence("Protocol Buffers", "BSD 3-Clause License", "Protobuf-BSD.txt"),
    Licence("Public Suffix List", "Mozilla Public License 2.0", "PublicSuffixList-MPL-2.0.txt"),
    Licence("QuickJS", "MIT License", "QuickJS-MIT.txt"),
    Licence("quickjs-java", "Apache License 2.0", APACHE),
    Licence("RxJava", "Apache License 2.0", APACHE),
    Licence("Zstandard", "BSD License", "Zstandard-BSD.txt"),
    Licence("zstd-kmp", "Apache License 2.0", APACHE),
)

/** One paragraph of a licence; [heading] for Markdown headings. */
internal data class Paragraph(val text: String, val heading: Boolean = false)

/** Licence files break lines at 80 columns, which a phone would break again. Lists keep their lines. */
internal fun paragraphs(file: String): List<Paragraph> = file.replace("\r", "").split(Regex("\n[ \t]*\n")).mapNotNull { block ->
    val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val text = StringBuilder()
    lines.forEach { line ->
        val own = line.startsWith("- ") || line.startsWith("* ") || line.startsWith("Copyright") || line.startsWith("http")
        if (text.isNotEmpty()) text.append(if (own) "\n" else " ")
        text.append(line)
    }
    val heading = text.startsWith("#")
    val shown = text.toString().trimStart('#', ' ').replace("**", "").replace("`", "")
        .replace(Regex("^[-* ] ", RegexOption.MULTILINE), "• ").replace(Regex("<(https?://[^>]+)>"), "$1")
    if (shown.isBlank() || shown.all { it in "-=_" }) null else Paragraph(shown, heading)
}
