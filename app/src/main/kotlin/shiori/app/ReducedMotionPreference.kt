package shiori.app

import java.util.concurrent.TimeUnit

/** Desktop accessibility preferences, read only. Unknown/unsupported desktops use Compose's scale. */
internal object ReducedMotionPreference {
    // Read once before the first reveal so an enabled preference never flashes an animation.
    val initial: Boolean by lazy { read() }

    fun read(): Boolean = runCatching {
        when {
            MacWindowAppearance.supported -> MacWindowAppearance.reduceMotion()
            System.getProperty("os.name").contains("Linux", ignoreCase = true) -> linuxReducedMotion(
                System.getenv("XDG_CURRENT_DESKTOP").orEmpty(), ::readCommand,
            )
            else -> false
        }
    }.getOrDefault(false)

    private fun readCommand(command: List<String>): String? = runCatching {
        val process = ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            if (process.waitFor(500, TimeUnit.MILLISECONDS) && process.exitValue() == 0) process.inputStream.bufferedReader().use { it.readText().trim() }
            else null
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
            process.outputStream.close()
        }
    }.getOrNull()
}

internal fun linuxReducedMotion(desktop: String, read: (List<String>) -> String?): Boolean {
    if (desktop.contains("KDE", ignoreCase = true)) {
        val arguments = listOf("--file", "kdeglobals", "--group", "KDE", "--key", "AnimationDurationFactor", "--default", "1")
        val value = read(listOf("kreadconfig6") + arguments) ?: read(listOf("kreadconfig5") + arguments)
        return value?.toDoubleOrNull() == 0.0
    }
    if (desktop.contains("XFCE", ignoreCase = true)) {
        return read(listOf("xfconf-query", "-c", "xsettings", "-p", "/Gtk/EnableAnimations")) == "false"
    }
    return read(listOf("gsettings", "get", "org.gnome.desktop.interface", "enable-animations")) == "false"
}
