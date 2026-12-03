#!/usr/bin/env bash
# Rewrites gradle/verification-metadata.xml after a dependency changed. Needs an Android SDK. Adds checksums and removes
# none: delete what is no longer used by hand, and read the diff before committing, since every new checksum is trusted.
set -euo pipefail
cd "$(dirname "$0")/.."

compose="$(sed -n 's/^compose-multiplatform = "\(.*\)"/\1/p' gradle/libs.versions.toml)"
agp="$(sed -n 's/^agp = "\(.*\)"/\1/p' gradle/libs.versions.toml)"
[[ -n "$compose" && -n "$agp" ]]
# Other systems than this one need these, and no build here asks for them.
export SHIORI_PLATFORM_ARTIFACTS="$(printf 'org.jetbrains.compose.desktop:desktop-jvm-%s:'"$compose"'\n' macos-arm64 macos-x64 linux-x64 linux-arm64)"

init="$(mktemp -d)/platforms.init.gradle.kts"
cat > "$init" <<'KTS'
rootProject {
    tasks.register("resolvePlatforms") {
        doLast {
            System.getenv("SHIORI_PLATFORM_ARTIFACTS").lines().filter(String::isNotBlank).forEach {
                configurations.detachedConfiguration(dependencies.create(it)).resolve()
            }
            // The resource compiler is named after the plugin's build, which its classpath knows.
            val tools = project(":android:app").buildscript.configurations + rootProject.buildscript.configurations
            val aapt = tools.filter { it.isCanBeResolved }.flatMap { it.resolvedConfiguration.resolvedArtifacts }
                .first { it.name == "aapt2-proto" }.moduleVersion.id.version
            listOf("linux", "osx").forEach {
                configurations.detachedConfiguration(dependencies.create("com.android.tools.build:aapt2:$aapt:$it")).resolve()
            }
        }
    }
}
KTS
./gradlew --write-verification-metadata sha256 -I "$init" resolvePlatforms build testDebugUnitTest lintDebug \
    :android:app:checkNotices :android:app:assembleDebug :android:app:assembleDebugAndroidTest \
    :android:app:assembleRelease :android:app:bundleRelease
