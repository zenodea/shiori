package shiori.app.library

import java.nio.file.Path
import java.nio.file.Paths

/** `~/Documents/Shiori` on both macOS and Linux. */
fun defaultLibraryDirectory(): Path =
    Paths.get(System.getProperty("user.home"), "Documents", "Shiori")

/** The desktop library. Finder's `.DS_Store` does not keep a removed manga's folder alive. */
fun desktopDownloadLibrary(root: Path = defaultLibraryDirectory()): DownloadLibrary =
    DownloadLibrary(root, systemFileNames = setOf(".DS_Store"))
