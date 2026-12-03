import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

// Settings every Android module shares. A module only declares its namespace and dependencies.
subprojects {
    fun CommonExtension.shared() {
        compileSdk { version = release(37) { minorApiLevel = 0 } }
        defaultConfig.minSdk = 26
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
        lint.warningsAsErrors = false
        lint.abortOnError = true
        packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    plugins.withId("com.android.application") { extensions.configure<ApplicationExtension> { shared() } }
    plugins.withId("com.android.library") { extensions.configure<LibraryExtension> { shared() } }
    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
    }
}
