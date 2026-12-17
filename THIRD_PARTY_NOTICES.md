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

## Android app

Everything the Android app contains, by Maven group. `./gradlew :android:app:checkNotices` fails when a library is
missing here. The app ships this file, the Apache License 2.0 (`Apache-2.0.txt`, a copy of `LICENSE`) and the licence
texts below in `assets/licenses/`, and shows them in Settings.

| What | Maven group or file | License |
| --- | --- | --- |
| AndroidX and Jetpack Compose — The Android Open Source Project | `androidx.*` | Apache License 2.0 |
| Protocol Buffers, inside AndroidX DataStore — Google | `androidx.datastore:datastore-preferences-external-protobuf` | BSD 3-Clause, `Protobuf-BSD.txt` |
| Kotlin and kotlinx libraries — JetBrains and contributors | `org.jetbrains.kotlin`, `org.jetbrains.kotlinx`, `org.jetbrains` | Apache License 2.0 |
| JSpecify annotations — The JSpecify Authors | `org.jspecify` | Apache License 2.0 |
| Guava (`ListenableFuture` only) — Google | `com.google.guava` | Apache License 2.0 |
| OkHttp, Okio — Square and contributors; OkHttp contains the Public Suffix List — Mozilla Foundation and contributors | `com.squareup.okhttp3`, `com.squareup.okio` | Apache License 2.0; the list Mozilla Public License 2.0, `PublicSuffixList-MPL-2.0.txt` |
| zstd-kmp — Square; contains Zstandard — Meta Platforms | `com.squareup.zstd` | Apache License 2.0; Zstandard BSD 3-Clause, `Zstandard-BSD.txt` |
| Brotli decoder — the Brotli Authors | `org.brotli` | MIT, `Brotli-MIT.txt` |
| jsoup — Jonathan Hedley | `org.jsoup` | MIT, `jsoup-MIT.txt` |
| RxJava 1 — Netflix and contributors | `io.reactivex` | Apache License 2.0 |
| Injekt — Jayson Minard, Collokia | `uy.kohesive.injekt` | MIT, `Injekt-MIT.txt` |
| quickjs-java — Square, Hai Zhang; contains QuickJS — Fabrice Bellard, Charlie Gordon | `com.github.zhanghai.quickjs-java` | Apache License 2.0; QuickJS MIT, `QuickJS-MIT.txt` |
| apksig — The Android Open Source Project | `com.android.tools.build` | Apache License 2.0 |
| Inter, Figtree, Noto Serif JP (icon glyph) | `Inter-OFL.txt`, `Figtree-OFL.txt`, `NotoSerifJP-OFL.txt` | SIL Open Font License 1.1 |

**Code adapted from [Mihon](https://github.com/mihonapp/mihon)** (Copyright the Mihon and Tachiyomi contributors, Apache
License 2.0): the interface extensions are compiled against, and some parsing code. The commit, the files and which of
them Shiori changed are listed in `android/sourceapi/NOTICE.md`, which the app ships as `Mihon-NOTICE.md`. Shiori is not
affiliated with Mihon.

Robolectric (MIT), JUnit 4 (EPL 1.0) and the AndroidX test libraries (Apache License 2.0) are used to test the app and
are not part of it. Extensions are not part of it either: the user installs them, under their own licenses, and they run
third-party code inside the app's own process and permissions.

## Website only

- **Galaxy Z Fold8 model** — adapted from [react-3d-mockups](https://github.com/area-is/react-3d-mockups/tree/7e4e989), © 2026 Ye Joo Park. [MIT license](website/fold/fold8-license.txt).
- **Three.js and GLTFLoader** — [Three.js r184](https://github.com/mrdoob/three.js/tree/r184), © 2010–2026 three.js authors. [MIT license](website/fold/three-license.txt).

## Downloaded or separately installed components

- **Suwayomi-Server** — MPL 2.0, downloaded on first use rather than embedded in this repository's app resources. Version and download URL are pinned in `engine/src/main/kotlin/shiori/engine/SuwayomiProcess.kt`. Source and license: <https://github.com/Suwayomi/Suwayomi-Server>. Shiori does not modify the downloaded server. Redistributing the server or modifications requires complying with MPL 2.0, including source availability.
- **Source extensions** — supplied by user-selected repositories, under their respective licenses. They execute third-party code with the app user's privileges and are not sandboxed.
- **Calibre** — separately installed, GPLv3. Shiori invokes `ebook-convert`; Calibre is not bundled. <https://calibre-ebook.com>.
- **libmtp** — separately installed, LGPL 2.1. Shiori's MTP support uses the user's local installation. <https://libmtp.sourceforge.net>.
