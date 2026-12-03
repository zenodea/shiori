# Third-party components

Shiori uses the following third-party projects. Their licenses are separate from the application's own licensing. This file does not grant a license to manga artwork or third-party extensions.

## Packaged components

- **Kotlin, kotlinx libraries and Compose Multiplatform** — JetBrains and contributors; Apache License 2.0. <https://github.com/JetBrains/compose-multiplatform>, <https://github.com/JetBrains/kotlin>.
- **Skiko / Skia** — JetBrains / Google and contributors; Apache License 2.0 / BSD-style licenses. <https://github.com/JetBrains/skiko>, <https://skia.org/docs/user/license/>.
- **OkHttp / Okio** — Square and contributors; Apache License 2.0. <https://square.github.io/okhttp/>, <https://square.github.io/okio/>.
- **TwelveMonkeys ImageIO** — Harald Kuhr and contributors; BSD 3-Clause. <https://github.com/haraldk/TwelveMonkeys>.
- **Java Native Access (JNA)** — JNA contributors; dual-licensed LGPL 2.1 or Apache License 2.0. <https://github.com/java-native-access/jna>.
- **Inter** — Rasmus Andersson; SIL Open Font License 1.1. The full license is included at `fonts/OFL.txt` in the app resources. <https://rsms.me/inter/>.
- **Figtree** — The Figtree Project Authors (Erik Kennedy); SIL Open Font License 1.1. Used for manga titles and headings. The full license is included at `fonts/Figtree-OFL.txt` in the app resources. <https://github.com/erikdkennedy/figtree>.
- **Demo cover illustration** (`demo/cover.jpg`, used only in demo mode, screenshots and the website): "Manga couple in fashionable streetwear" from Freepik, used under the Freepik free license, which requires attribution: image by Freepik. <https://www.freepik.com>.
- **Demo cover illustrations** (`demo/cover-kabuki.jpg` and `demo/cover-lyra.jpg`, used only in demo mode and screenshots): "Hand drawn asian style poster template" and "Comic book cover design template" from Freepik, used under the Freepik free license, which requires attribution: image by Freepik. <https://www.freepik.com>.
- **Noto Serif JP** — Noto contributors; SIL Open Font License 1.1. The app icon uses an outlined glyph. The upstream [Serif license](https://github.com/notofonts/noto-cjk/blob/main/Serif/LICENSE) is included verbatim at `licenses/NotoSerifJP-OFL.txt`. <https://github.com/notofonts/noto-cjk>.
- **Bundled Java runtime** — the JDK distribution used to build the package. Corretto/OpenJDK is GPL version 2 with the Classpath Exception, with additional third-party notices. The runtime's `legal/` directory retains its license files; on macOS this is inside `Shiori.app/Contents/runtime/Contents/Home/legal/`. <https://github.com/corretto/corretto-21>.

Dependency JARs retain their upstream license/notice resources. Before public distribution, review the complete resolved dependency set and the chosen JDK's notices; this summary is not a legal audit or a substitute for those licenses.

## Linux AppImage runtime

Linux AppImages additionally contain the [AppImage Type 2 runtime](https://github.com/AppImage/type2-runtime/tree/20251108), under the MIT license, including its upstream notice for statically linked libraries. The complete upstream notice is shipped as `licenses/AppImage-runtime-LICENSE.txt` in app resources and under `usr/share/licenses/shiori/` in the AppImage. `scripts/build-appimage.sh` pins both appimagetool and the embedded runtime to versioned assets with SHA-256 verification; appimagetool is a build-time tool, not the application payload.

## Downloaded or separately installed components

- **Suwayomi-Server** — MPL 2.0, downloaded on first use rather than embedded in this repository's app resources. Version and download URL are pinned in `engine/src/main/kotlin/shiori/engine/SuwayomiProcess.kt`. Source and license: <https://github.com/Suwayomi/Suwayomi-Server>. Shiori does not modify the downloaded server. Redistributing the server or modifications requires complying with MPL 2.0, including source availability.
- **Source extensions** — supplied by user-selected repositories, under their respective licenses. They execute third-party code with the app user's privileges and are not sandboxed.
- **Calibre** — separately installed, GPLv3. Shiori invokes `ebook-convert`; Calibre is not bundled. <https://calibre-ebook.com>.
- **libmtp** — separately installed, LGPL 2.1. Shiori's MTP support uses the user's local installation. <https://libmtp.sourceforge.net>.
