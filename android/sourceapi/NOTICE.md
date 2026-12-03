# Where this code comes from

This module is the interface Mihon extensions are compiled against. It is adapted from
[Mihon](https://github.com/mihonapp/mihon) at commit `824efae44a98910e7000b860d79bba7617068da3` (2026-12-02),
Copyright the Mihon and Tachiyomi contributors, licensed under the
[Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0). The files carry no licence header upstream; each one
here starts with a line that points to this notice. Mihon has no NOTICE file.

Names and packages are kept because extensions refer to them. Shiori is not affiliated with Mihon.

## Files

`S` marks files Shiori changed beyond the first line.

| File under `src/main/kotlin` | From (in Mihon) | |
| --- | --- | --- |
| `eu/kanade/tachiyomi/source/**` (Source, CatalogueSource, ConfigurableSource, SourceFactory, UnmeteredSource, `model/*`, `online/*`) | `source-api` | `FilterList`: S, no Compose annotation |
| `eu/kanade/tachiyomi/util/JsoupExtensions.kt` | `source-api` | |
| `eu/kanade/tachiyomi/AppInfo.kt` | `app` | S: version and image types filled in by the app |
| `eu/kanade/tachiyomi/network/ProgressListener.kt`, `ProgressResponseBody.kt`, `Requests.kt` | `core/common` | |
| `eu/kanade/tachiyomi/network/AndroidCookieJar.kt`, `JavaScriptEngine.kt` | `core/common` | S: annotations Shiori does not use |
| `eu/kanade/tachiyomi/network/NetworkHelper.kt` | `core/common` | S: no logging, no DNS over HTTPS, fixed user agent |
| `eu/kanade/tachiyomi/network/HttpException.kt`, `OkHttpExtensions.kt` | `core/common` | S: keeps the `Retry-After` header |
| `eu/kanade/tachiyomi/network/interceptor/CloudflareInterceptor.kt` | `core/common` | S: throws `CloudflareChallengeException`, no toasts or logs |
| `eu/kanade/tachiyomi/network/interceptor/WebViewInterceptor.kt` | `core/common` | S: no toasts |
| `eu/kanade/tachiyomi/network/interceptor/RateLimitInterceptor.kt` | `core/common` | S: plain clock, for unit tests |
| `eu/kanade/tachiyomi/network/interceptor/SpecificHostRateLimitInterceptor.kt`, `UncaughtExceptionInterceptor.kt`, `UserAgentInterceptor.kt` | `core/common` | |
| `eu/kanade/tachiyomi/util/system/WebViewUtil.kt` | `core/common` | S: unused parts removed, no file access, no console log |
| `mihon/core/common/extensions/JsonObject.kt`, `tachiyomi/core/common/util/lang/RxCoroutineBridge.kt` | `core/common` | |
| `mihon/data/dalvik/DelegateLastClassLoaderCompat.kt` | `app` | |
| `shiori/sourceapi/ReadOnlyInjektRegistrar.kt` | `app`, `MetroInjektRegistrar.kt` | S: bindings passed in |
| `consumer-rules.pro` | `source-api` and `app` | S: also keeps private members |

`shiori/sourceapi/SourceApi.kt` and `ChallengeActivity.kt` are Shiori's own.

In `android/sources`, under `shiori/android/sources`: `ChapterRecognition.kt` (Mihon `domain`), `ChapterSanitizer.kt`
(Mihon `data`) and the index formats in `RepositoryIndex.kt` (Mihon `data`) come from the same commit. Shiori changes
to `ChapterRecognition.kt`: names are cut, absurd numbers ignored, and ranges removed in one pass.

## Libraries

Extensions expect the app to contain these. Coroutines, serialization, OkHttp, Okio, RxJava 1, androidx.preference,
androidx.webkit and apksig are Apache-2.0; jsoup is MIT; Injekt (`uy.kohesive.injekt`) is MIT; zstd-kmp is Apache-2.0 and
contains zstd (BSD-3-Clause); the Brotli decoder and QuickJS are MIT, and quickjs-java (zhanghai's fork of Cash App's,
from JitPack at commit `547f5b1597`) is Apache-2.0.
