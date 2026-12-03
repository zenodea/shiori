import java.util.Properties

pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

// Desktop builds must work without an Android SDK, so the Android modules join only when one is found.
val androidSdk: File? = run {
    val local = File(settingsDir, "local.properties").takeIf { it.isFile }
        ?.let { file -> Properties().apply { file.inputStream().use(::load) }.getProperty("sdk.dir") }
    listOf(local, System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"))
        .filterNot { it.isNullOrBlank() }
        .map { File(it!!) }
        .firstOrNull { File(it, "platforms").isDirectory }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        if (androidSdk != null) {
            // Only this group: the 16 KB-aligned QuickJS build extensions need is not on Maven Central.
            exclusiveContent {
                forRepository { maven("https://jitpack.io") }
                filter { includeGroup("com.github.zhanghai.quickjs-java") }
            }
        }
    }
}

rootProject.name = "Shiori"
include(":app", ":core", ":engine", ":export", ":library")

if (androidSdk != null) {
    include(":android:design", ":android:sourceapi", ":android:sources", ":android:reader", ":android:app")
    // A test-only app that runs a real extension in a minified build; the shipped app does not depend on it.
    if (File(settingsDir, "android/sources/live").isDirectory) include(":android:sources:live")
} else {
    logger.lifecycle("No Android SDK found (ANDROID_HOME, ANDROID_SDK_ROOT or local.properties): building the desktop app only.")
}
