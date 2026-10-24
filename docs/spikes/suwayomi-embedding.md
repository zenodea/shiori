# Suwayomi embedding spike

## Recommendation

**Run Suwayomi-Server as a child JVM process and use its loopback GraphQL API.** This path was exercised end-to-end: Keiyoushi repository registration, catalog refresh, MangaDex installation, source listing, search/popular/latest, manga/chapter retrieval, chapter pages, and an actual image download all worked. It keeps Suwayomi's Android compatibility layer, Kotlin/coroutines, HTTP/GraphQL stack, logging, and global server state out of Shiori's Compose JVM; the server has no supported embedding lifecycle/API and is built as an executable fat JAR.

This is a deliberate exception to the §2 wording that one JVM hosts both UI and source engine: the tested design uses the same Java 21+ runtime installation (or packaged runtime) but a **separate JVM process**. If “one JVM” meant strictly one process, that decision must be revisited; the process boundary is the safer and lower-coupling integration.

## Tested release and runtime

- Latest stable release at test time: **v2.4.2366**, published 2026-09-30 (`prerelease=false`, `draft=false`): [GitHub release](https://github.com/Suwayomi/Suwayomi-Server/releases/tag/v2.4.2366).
- Artifact: `Suwayomi-Server-v2.4.2366.jar`, **182,952,426 bytes** (about 174.5 MiB).
- SHA-256: `af9feb20af9d7ebe9e30769e6c6ebc7fc7ab1c447388d42e0280b1da5fe07bfd` (matches the release's `Checksums.sha256`).
- Tested on macOS arm64 with OpenJDK 21.0.13. The server build targets JVM 21; use Java 21 or newer.
- Test launch used `-Xms128m -Xmx768m`. After catalog and source requests, the process used about 125 MiB RSS in this test; this is an observation, not a minimum-memory guarantee.

## Startup recipe and configuration

`docs/spikes/run-suwayomi.sh` pins this release and checksum, downloads the JAR into `$TMPDIR/shiori-spike` only if it is missing, chooses an unused loopback port, starts the process with a private data root, waits for a GraphQL response, and prints the URL and PID. It is idempotent while its server is running. Tested twice: first start returned port 60413; after stopping it, a second invocation started successfully on port 60422. Both processes were stopped.

Run it with Java 21+ available:

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home
export PATH="$JAVA_HOME/bin:$PATH"
./docs/spikes/run-suwayomi.sh
```

The script prints the actual URL, log path, and `kill <PID>` shutdown command. By default it keeps its JAR, `run-data/`, PID, and logs in `$TMPDIR/shiori-spike/`; set `SHIORI_SPIKE_DIR` or `SHIORI_SUWAYOMI_DATA` to override those scratch locations. It requires `curl` and `python3` for the HTTP readiness probe and ephemeral-port selection. Port selection briefly binds `127.0.0.1:0`, then releases it before launching Java, so there is a small bind race; a caller may set `SHIORI_PORT` to a known-free port.

The successful fixed-port test used these JVM flags (arguments before `-jar`):

```sh
java -Xms128m -Xmx768m \
  -Dsuwayomi.tachidesk.config.server.rootDir="$DATA_ROOT" \
  -Dsuwayomi.tachidesk.config.server.ip=127.0.0.1 \
  -Dsuwayomi.tachidesk.config.server.port=4568 \
  -Dsuwayomi.tachidesk.config.server.webUIEnabled=false \
  -Dsuwayomi.tachidesk.config.server.initialOpenInBrowserEnabled=false \
  -Dsuwayomi.tachidesk.config.server.systemTrayEnabled=false \
  -jar "$JAR_PATH"
```

No custom `server.conf` key or application CLI flag was supplied. Suwayomi generated `server.conf` under `DATA_ROOT` with its normal defaults; the system properties above overrode `server.ip`, `server.port`, `server.webUIEnabled`, `server.initialOpenInBrowserEnabled`, and `server.systemTrayEnabled`. The root-directory property is `suwayomi.tachidesk.config.server.rootDir`; Suwayomi's `ApplicationRootDir` reads it before falling back to OS-specific app-data paths. With a clean root, the first successful GraphQL response arrived about **3 seconds** after process launch:

```http
POST http://127.0.0.1:4568/api/graphql
Content-Type: application/json

{"query":"{ __typename }"}
```

```json
{"data":{"__typename":"Query"}}
```

The server binds loopback only in this setup. Do not use the default `0.0.0.0` binding for an unauthenticated embedded instance.

## GraphQL integration contract

Endpoint: `POST http://127.0.0.1:<port>/api/graphql`, JSON body `{"query":"..."}`. GraphQL source IDs are serialized as `LongString` strings; manga and chapter IDs below are Suwayomi's local database IDs, not stable source identifiers. The examples below are copy-pasteable operations that were run against v2.4.2366. Responses are abbreviated excerpts from the actual JSON; omitted array entries are marked with `…`.

### a. Add the Keiyoushi extension repository

```graphql
mutation AddKeiyoushiRepository {
  addExtensionStore(input: {
    indexUrl: "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json"
  }) {
    extensionStore { indexUrl name isLegacy extensionListUrl }
  }
}
```

Abbreviated response (the server canonicalized the supplied URL):

```json
{
  "data": {
    "addExtensionStore": {
      "extensionStore": {
        "indexUrl": "https://github.com/keiyoushi/extensions/raw/repo/index.pb",
        "name": "Keiyoushi",
        "isLegacy": false,
        "extensionListUrl": null
      }
    }
  }
}
```

### b. Refresh and list available extensions; install MangaDex

`fetchExtensions` refreshed the catalog and returned 1,426 entries. The abbreviated excerpt shows the MangaDex entry in that real response; it is an `all`-language extension whose installed sources include separate language variants.

```graphql
mutation RefreshExtensionCatalog {
  fetchExtensions(input: {}) {
    extensions { pkgName name lang isInstalled versionName storeIndexUrl }
    extensionStores { name indexUrl isLegacy }
  }
}
```

```json
{
  "data": {
    "fetchExtensions": {
      "extensions": [
        {
          "pkgName": "eu.kanade.tachiyomi.extension.all.mangadex",
          "name": "MangaDex",
          "lang": "all",
          "isInstalled": false,
          "versionName": "1.6.0",
          "storeIndexUrl": "https://github.com/keiyoushi/extensions/raw/repo/index.pb"
        },
        "… (1,425 other catalog entries omitted)"
      ],
      "extensionStores": [
        {
          "name": "Keiyoushi",
          "indexUrl": "https://github.com/keiyoushi/extensions/raw/repo/index.pb",
          "isLegacy": false
        }
      ]
    }
  }
}
```

Install is `updateExtension` with the package name as `id` and `patch.install: true`:

```graphql
mutation InstallMangaDex {
  updateExtension(input: {
    id: "eu.kanade.tachiyomi.extension.all.mangadex",
    patch: { install: true }
  }) {
    extension { pkgName name lang isInstalled versionName }
  }
}
```

```json
{
  "data": {
    "updateExtension": {
      "extension": {
        "pkgName": "eu.kanade.tachiyomi.extension.all.mangadex",
        "name": "MangaDex",
        "lang": "all",
        "isInstalled": true,
        "versionName": "1.6.0"
      }
    }
  }
}
```

### c. List installed sources and choose English MangaDex

```graphql
query InstalledSources {
  sources(first: 100) {
    totalCount
    nodes { id name lang supportsLatest extension { pkgName name isInstalled } }
  }
}
```

Abbreviated response: 62 source entries were returned: 61 locale-specific MangaDex sources plus the built-in Local source. The English one was `id="2499283573021220255"`:

```json
{
  "data": {
    "sources": {
      "totalCount": 62,
      "nodes": [
        "…",
        {
          "id": "2499283573021220255",
          "name": "MangaDex",
          "lang": "en",
          "supportsLatest": true,
          "extension": {
            "pkgName": "eu.kanade.tachiyomi.extension.all.mangadex",
            "name": "MangaDex",
            "isInstalled": true
          }
        },
        "…"
      ]
    }
  }
}
```

### d. Search, popular, and latest (page 1)

Search uses the source ID, `type: SEARCH`, a 1-based page number, and `query`:

```graphql
mutation SearchBleach {
  fetchSourceManga(input: {
    source: "2499283573021220255",
    type: SEARCH,
    page: 1,
    query: "Bleach"
  }) {
    hasNextPage
    mangas { id title url }
  }
}
```

Abbreviated actual response (the selected result is local manga ID 129):

```json
{
  "data": {
    "fetchSourceManga": {
      "hasNextPage": true,
      "mangas": [
        {"id":128,"title":"Bleach (Pre-Serialization)","url":"/manga/06a37094-b3ba-4f25-bf2b-54c9751e0e91"},
        {"id":129,"title":"Bleach","url":"/manga/239d6260-d71f-43b0-afff-074e3619e3de"},
        "…"
      ]
    }
  }
}
```

Popular and latest use the same mutation and source ID; omit `query` for these types:

```graphql
mutation MangaDexPopularPage1 {
  fetchSourceManga(input: { source: "2499283573021220255", type: POPULAR, page: 1 }) {
    hasNextPage
    mangas { id title url }
  }
}
```

```json
{
  "data": {
    "fetchSourceManga": {
      "hasNextPage": true,
      "mangas": [
        {"id":21,"title":"No Taste for Gyaru and Vegetables","url":"/manga/cfef125c-7ca2-4c58-a5e8-e695a1ec9226"},
        "… (20 results on this response page)"
      ]
    }
  }
}
```

```graphql
mutation MangaDexLatestPage1 {
  fetchSourceManga(input: { source: "2499283573021220255", type: LATEST, page: 1 }) {
    hasNextPage
    mangas { id title url }
  }
}
```

```json
{
  "data": {
    "fetchSourceManga": {
      "hasNextPage": true,
      "mangas": [
        {"id":41,"title":"Miss Kobayashi's Dragon Maid","url":"/manga/67b35ba4-9c53-4957-91e7-4f7884e4b412"},
        "… (69 results on this response page)"
      ]
    }
  }
}
```

Both popular/latest requests returned `hasNextPage: true`; keep paging by incrementing `page` until it is false.

### e. Fetch manga details and the chapter list

The mutation fetches and persists details and chapters. For the selected Bleach row it returned one chapter in this test:

```graphql
mutation FetchBleach {
  fetchMangaAndChapters(input: { id: 129, fetchManga: true, fetchChapters: true }) {
    manga { id title source { id name lang } }
    chapters { id name chapterNumber scanlator uploadDate pageCount url }
  }
}
```

Abbreviated actual response before page retrieval:

```json
{
  "data": {
    "fetchMangaAndChapters": {
      "manga": {
        "id": 129,
        "title": "Bleach",
        "source": {"id":"2499283573021220255","name":"MangaDex","lang":"en"}
      },
      "chapters": [
        {
          "id": 2,
          "name": "Vol.39 Ch.336 - El Verdugo",
          "chapterNumber": 336.0,
          "scanlator": "Ju-Ni",
          "uploadDate": "1518123163000",
          "pageCount": -1,
          "url": "/chapter/2af914dc-0d63-4ac0-875e-75390ce59390"
        }
      ]
    }
  }
}
```

A follow-up query reads the persisted details and chapter connection (including the populated page count after step f):

```graphql
query MangaDetailsAndChapters {
  manga(id: 129) {
    id title description author artist status thumbnailUrl
    source { id name lang }
    chapters {
      totalCount
      nodes { id name chapterNumber scanlator uploadDate pageCount url sourceOrder }
      pageInfo { hasNextPage }
    }
  }
}
```

Abbreviated response: `title="Bleach"`, `author="Kubo Tite"`, `artist="Kubo Tite"`, `status="COMPLETED"`, `source.lang="en"`; one chapter node had `chapterNumber=336.0`, `scanlator="Ju-Ni"`, `uploadDate="1518123163000"`, and `pageCount=22` after page retrieval. `uploadDate` is a `LongString` containing epoch milliseconds, `chapterNumber` is a floating-point number, and `scanlator` may be null. In the tested server/source combination, the fetched chapter connection had `totalCount: 1`; do not assume one call exhausts a large source's chapter list without testing the chosen extension and pagination behavior.

### f. Fetch chapter pages and download one image

```graphql
mutation FetchBleachPages {
  fetchChapterPages(input: { chapterId: 2 }) {
    chapter { id name chapterNumber pageCount scanlator uploadDate }
    pages
  }
}
```

Abbreviated actual response: the server returned 22 pages and updated `pageCount` to 22. The page URLs are **relative local server routes**, not raw MangaDex CDN URLs:

```json
{
  "data": {
    "fetchChapterPages": {
      "chapter": {
        "id": 2,
        "name": "Vol.39 Ch.336 - El Verdugo",
        "chapterNumber": 336.0,
        "pageCount": 22,
        "scanlator": "Ju-Ni",
        "uploadDate": "1518123163000"
      },
      "pages": [
        "/api/v1/manga/129/chapter/1/page/0",
        "/api/v1/manga/129/chapter/1/page/1",
        "… (20 more local page routes)"
      ]
    }
  }
}
```

The first page was downloaded without custom headers from the local server. The observed route shape is `/api/v1/manga/<mangaId>/chapter/<serverChapterSegment>/page/<zeroBasedPageIndex>`; here the chapter DB ID was `2` while the returned route used `chapter/1`, so use the returned page URLs verbatim rather than constructing them from the GraphQL chapter ID:

```sh
curl -fL \
  http://127.0.0.1:4568/api/v1/manga/129/chapter/1/page/0 \
  -o page-0.jpg
```

Observed response: `HTTP 200`, `Content-Type: image/jpeg`, 341 KiB, 1074×1500 pixels. The extension/source-specific request and any required headers are handled by Suwayomi's server-side proxy route. A client should GET the returned URL against its local server origin; if authentication is enabled later, send the server credentials to this route too.

### g. Uninstall and remove repository

Uninstall the extension with `patch.uninstall: true`:

```graphql
mutation UninstallMangaDex {
  updateExtension(input: {
    id: "eu.kanade.tachiyomi.extension.all.mangadex",
    patch: { uninstall: true }
  }) {
    extension { pkgName name isInstalled }
  }
}
```

Actual response: `isInstalled: false`. A subsequent `sources(first: 100)` query returned one source (the built-in local source) and no MangaDex sources. Then remove the canonicalized repository URL:

```graphql
mutation RemoveKeiyoushiRepository {
  removeExtensionStore(input: {
    indexUrl: "https://github.com/keiyoushi/extensions/raw/repo/index.pb"
  }) {
    extensionStore { indexUrl name }
  }
}
```

Actual response returned Keiyoushi; a final `extensionStores(first: 100) { totalCount nodes { indexUrl name } }` returned `totalCount: 0` and `nodes: []`.

## Persistence observed

The test ran with `-Dsuwayomi.tachidesk.config.server.rootDir="$DATA_ROOT"`, so all durable server state stayed under `$DATA_ROOT` (the spike used `$TMPDIR/shiori-spike/data`). The root contained:

- `server.conf` — server settings, including `server.extensionStores` (empty after repository removal).
- `database.mv.db` — H2 database; source/manga/chapter records are not removed by uninstalling an extension.
- `extensions/<package>-v<version>.jar` — installed extension bytecode (removed by uninstall in this test); `extensions/icon/` images remained after uninstall.
- `settings/source_<source-id>.xml`, `settings/suwayomi.tachidesk.manga.impl.extension.Extension.xml`, `settings/server_util.xml`, and `settings/migrations.xml` — source preferences, extension/server settings, and migration state. The source/extension settings and icon remained after uninstall.
- `downloads/`, `local/`, `backups/`, and `logs/application.log`; a clean root also created an automatic backup.

The observed macOS default when `server.rootDir` is not overridden was `~/Library/Application Support/Tachidesk`; choose a Shiori-owned, explicit root rather than sharing this default with a standalone Suwayomi install. The code also puts transient data under `${java.io.tmpdir}/Tachidesk`. Repository removal and extension uninstall do **not** wipe the DB, settings, icons, or automatic backups; Shiori should own retention/backup behavior and should not promise that uninstall erases all cached source data.

## Process integration and packaging

### Subprocess contract

- Start `java -Xms128m -Xmx768m -D... -jar Suwayomi-Server-<version>.jar` with its working state in the explicit per-user root. The tested endpoint is `http://127.0.0.1:<port>/api/graphql`.
- Use `server.ip=127.0.0.1`; this release's default is `0.0.0.0`. Authentication was disabled for the isolated local spike, so loopback binding is essential. The embedded server is not a security sandbox.
- Select an available loopback port by binding port 0 briefly, close the socket, then pass the selected number as `server.port`. Port 0 itself is not suitable here (the setting is constrained to 1–65535), and there is a small release/bind race.
- Readiness: retry `POST /api/graphql` with `{"query":"{ __typename }"}` until HTTP 200 and a `data` object are returned; bound the wait and also watch the child process for early exit.
- Capture child stdout/stderr to a rotating Shiori log. Suwayomi also writes its own `logs/application.log` under the data root.
- Shutdown: send SIGTERM (`Process.destroy()`), wait for a short grace period, then force-kill only if it remains alive. SIGTERM was tested successfully. No GraphQL shutdown mutation was used.
- Keep a process handle, selected port, and server version in application state; do not discover the port by scraping logs.

### Shipping the JAR

The tested server JAR is about **183 MB decimal**. Bundling it as a Compose Desktop distribution resource makes offline first launch possible but adds roughly that size to each distribution; the child JVM needs a filesystem path, so copy/extract the resource into a versioned app-data runtime directory before launch. The preferred initial strategy is **download-on-first-run** from the pinned official GitHub release into an app-owned cache, verify the pinned SHA-256 before execution, and retain the JAR across launches. This avoids inflating the installer and allows a deliberate server upgrade independent of the app; first browse requires a network connection. Keep an explicit update policy and never trust an unchecked JAR.

Compose Desktop's packaged Java runtime can be reused by locating its bundled `java` executable; otherwise require Java 21+. The subprocess uses its own heap and dependency classpath, although it uses the same installed/bundled JRE version as the desktop app.

### In-process alternative

The release has a public `main()` entry point (`suwayomi.tachidesk.MainKt.main`) but not a supported embedding API: it initializes GraphQL schema generation, application-wide Android compatibility/Looper state, Koin globals, logging, filesystem paths, mutex handling, and Javalin startup. It does not return a managed server handle that Shiori can reliably stop. The repository's Gradle build is an `application` plus Shadow plugin producing an executable fat JAR; the release ships that runnable JAR, not a purpose-built library artifact.

Dependency collision is avoidable with the subprocess boundary. The inspected Suwayomi v2.4.2366 build uses Kotlin 2.4.10 and kotlinx-coroutines 1.11.0, plus Javalin 7.2.3, GraphQL Kotlin 10.2.2, Jackson 3.2.2, and OkHttp 5.5.0. Shiori currently uses Kotlin 2.4.21, Compose Multiplatform 1.12.2, and kotlinx-coroutines 1.10.2. These versions and Suwayomi's global Android/server state would share one classloader in-process; binary compatibility and lifecycle isolation would need to be engineered and tested. A child process avoids that coupling. A custom child classloader is theoretically possible but is not a supported integration contract and would still complicate native/global state.

## License, trust, and caveats

- Suwayomi-Server's GitHub license metadata and tagged `LICENSE` confirm **MPL-2.0**. Include the license/notices when redistributing the JAR; if distributing modifications to covered Suwayomi files, satisfy MPL source-availability requirements for those files. Review the license and notices as part of packaging; this spike is not legal advice.
- Repositories and extensions are third-party executable code, not just URLs. The downloaded extension runs with the server process's user privileges; neither Suwayomi nor this subprocess setup sandboxes it. Explain this trust boundary and require an explicit user decision before installing an extension/repository.
- Extension catalogs and website behavior change independently of the server. Pin/hash the server release, but expect repository metadata, extension updates, rate limits, Cloudflare, and source outages to change the GraphQL results.
- Observed source failure: an initial One Piece test returned a valid manga/chapter record, but `fetchChapterPages` for that chapter returned GraphQL `errors[0].message` containing `HTTP error 404` from `MangaDex.getPageList` (MangaDex's at-home endpoint had no page server for that chapter at test time). The Bleach chapter above succeeded. Treat a 404/empty chapter-page result as a source-level failure, not a server-readiness failure; show retry/source errors in the UI.
- MangaDex installed as one `all` extension exposed 61 localized Source records (plus the built-in local source); select the exact language source (English here), not just the extension package. Search/popular/latest use `fetchSourceManga`, while detail/chapter loading and page retrieval are separate mutations.
- This spike executed queries against v2.4.2366 only. Pin/test the GraphQL fields and server release in Shiori; do not assume source IDs or locally assigned manga/chapter IDs survive a fresh database.
