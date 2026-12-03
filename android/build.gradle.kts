import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

// Settings every Android module shares. A module only declares its namespace and dependencies.
subprojects {
    fun CommonExtension.shared() {
        compileSdk { version = release(37) { minorApiLevel = 0 } }
        // 29: sites such as MangaDex accept TLS 1.3 only, which Android has since 10.
        defaultConfig.minSdk = 29
        compileOptions.sourceCompatibility = JavaVersion.VERSION_17
        compileOptions.targetCompatibility = JavaVersion.VERSION_17
        testOptions.unitTests.isIncludeAndroidResources = true
        testOptions.unitTests.all {
            it.maxHeapSize = "2g"
            // Screenshots taken by unit tests go to <module>/build/screenshots.
            it.systemProperty("shiori.screenshots", layout.buildDirectory.dir("screenshots").get().asFile.path)
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
        }
        lint.abortOnError = true
        packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    plugins.withId("com.android.application") { extensions.configure<ApplicationExtension> { shared() } }
    plugins.withId("com.android.library") { extensions.configure<LibraryExtension> { shared() } }
    // Modules with UI share the test helpers in android/testing.
    plugins.withId("org.jetbrains.kotlin.plugin.compose") {
        extensions.getByType<CommonExtension>().sourceSets.getByName("test") {
            kotlin.directories.add(rootDir.resolve("android/testing/kotlin").path)
            resources.directories.add(rootDir.resolve("android/testing/resources").path)
        }
        // These need nothing but Android, so tests on a device have them too.
        listOf("test", "androidTest").forEach { tests ->
            extensions.getByType<CommonExtension>().sourceSets.getByName(tests).kotlin.directories.add(rootDir.resolve("android/testing/shared").path)
        }
    }
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
}
