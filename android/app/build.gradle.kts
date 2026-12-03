import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Signing values come from Gradle properties or the environment, never from a file in the repository
// (docs/android/RELEASING.md). Blank counts as missing: that is what an absent CI secret looks like.
fun signingValue(property: String, variable: String): String? =
    providers.gradleProperty(property).orElse(providers.environmentVariable(variable)).orNull?.takeIf(String::isNotBlank)

val signing = listOf(
    signingValue("shioriKeystore", "SHIORI_KEYSTORE"),
    signingValue("shioriKeystorePassword", "SHIORI_KEYSTORE_PASSWORD"),
    signingValue("shioriKeyAlias", "SHIORI_KEY_ALIAS"),
    signingValue("shioriKeyPassword", "SHIORI_KEY_PASSWORD"),
)
require(signing.all { it == null } || signing.none { it == null }) {
    "Signing needs all of shioriKeystore, shioriKeystorePassword, shioriKeyAlias and shioriKeyPassword, or none of them."
}

val releaseVersion = providers.gradleProperty("shioriVersion").orElse("1.0.0").get()

android {
    namespace = "shiori.android"
    defaultConfig {
        applicationId = "app.shiori.android"
        targetSdk = 36
        versionName = releaseVersion
        // X.Y.Z as one growing number.
        versionCode = releaseVersion.split('.').map(String::toInt).let { (x, y, z) ->
            require(y < 1_000 && z < 1_000) { "$releaseVersion has no room in the version code" }
            x * 1_000_000 + y * 1_000 + z
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    if (signing.none { it == null }) {
        signingConfigs.create("release") {
            storeFile = rootProject.file(signing[0]!!)
            storePassword = signing[1]
            keyAlias = signing[2]
            keyPassword = signing[3]
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // Debug builds show made-up sources and downloads unless -PshioriFakes=false.
            buildConfigField("boolean", "USE_FAKES", providers.gradleProperty("shioriFakes").orElse("true").get())
        }
        release {
            // Without signing values the release is built unsigned.
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    androidResources.generateLocaleConfig = false
}

/** The licences and notices of what the app contains, shipped in it as assets/licenses. */
abstract class PackageNotices : DefaultTask() {
    @get:InputFiles abstract val files: ConfigurableFileCollection
    @get:OutputDirectory abstract val output: DirectoryProperty
    @get:Inject abstract val fs: FileSystemOperations

    @TaskAction fun copy() {
        fs.sync {
            from(files) { into("licenses") }
            into(output)
            rename("^NOTICE.md$", "Mihon-NOTICE.md")
            rename("^LICENSE$", "Apache-2.0.txt")
        }
    }
}

/** Fails when the release app contains a library or adapted code that THIRD_PARTY_NOTICES.md does not name. */
abstract class CheckNotices : DefaultTask() {
    @get:Input abstract val modules: SetProperty<String>
    @get:InputFile abstract val notices: RegularFileProperty
    @get:InputFiles abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val root: DirectoryProperty

    @TaskAction fun check() {
        val text = notices.get().asFile.readText().substringAfter("## Android app", "").substringBefore("\n## ")
        val named = Regex("`([^`]+)`").findAll(text).map { it.groupValues[1] }.toSet()
        val missing = modules.get().filter { module ->
            val group = module.substringBefore(':')
            module !in named && group !in named && named.none { it.endsWith(".*") && group.startsWith(it.removeSuffix("*")) }
        }
        // Packages that are not ours are adapted code: their module needs a NOTICE.md, named in the notices.
        val adapted = sources.files.map { it.relativeTo(root.get().asFile).invariantSeparatorsPath }
            .filter { "/kotlin/" in it && !it.substringAfter("/kotlin/").startsWith("shiori/") }
            .map { it.substringBefore("/src/") + "/NOTICE.md" }.toSet()
            .filter { it !in named || !root.file(it).get().asFile.isFile }
        check(missing.isEmpty() && adapted.isEmpty()) {
            "Add to THIRD_PARTY_NOTICES.md, under \"Android app\":\n" + (missing + adapted).sorted().joinToString("\n") { "  `$it`" }
        }
    }
}

val packageNotices = tasks.register<PackageNotices>("packageNotices") {
    files.from(rootProject.file("LICENSE"), rootProject.file("THIRD_PARTY_NOTICES.md"))
    files.from(rootProject.file("android/sourceapi/NOTICE.md").let { if (it.isFile) listOf(it) else emptyList() })
}
androidComponents.onVariants { it.sources.assets?.addGeneratedSourceDirectory(packageNotices, PackageNotices::output) }

val checkNotices = tasks.register<CheckNotices>("checkNotices") {
    group = "verification"
    description = "Checks that THIRD_PARTY_NOTICES.md covers everything in the release app."
    modules.set(
        configurations.named("releaseRuntimeClasspath").flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
            val seen = LinkedHashSet<ResolvedComponentResult>()
            val queue = ArrayDeque(listOf(root))
            while (queue.isNotEmpty()) {
                val next = queue.removeFirst()
                if (seen.add(next)) queue += next.dependencies.filterIsInstance<ResolvedDependencyResult>().map { it.selected }
            }
            seen.mapNotNull { it.id as? ModuleComponentIdentifier }.map { "${it.group}:${it.module}" }
        },
    )
    notices.set(rootProject.file("THIRD_PARTY_NOTICES.md"))
    sources.from(rootProject.fileTree("android") { include("*/src/main/kotlin/**/*.kt") })
    root.set(rootProject.layout.projectDirectory)
}
tasks.named("check") { dependsOn(checkNotices) }

/** Fails while the app's code contains a marked stub. Builds with a version, which are the ones users get, run it. */
abstract class CheckNoStubs : DefaultTask() {
    @get:InputFiles abstract val sources: ConfigurableFileCollection

    @TaskAction fun check() {
        val stubs = sources.files.filter { "STUB, must not be released" in it.readText() }
        check(stubs.isEmpty()) { "Stubs left, not for release:\n" + stubs.joinToString("\n") { "  $it" } }
    }
}

val checkNoStubs = tasks.register<CheckNoStubs>("checkNoStubs") {
    group = "verification"
    description = "Checks that no marked stub is left in the app."
    sources.from(rootProject.fileTree("android") { include("*/src/main/kotlin/**/*.kt", "*/src/release/kotlin/**/*.kt") })
}
if (providers.gradleProperty("shioriVersion").isPresent) {
    tasks.configureEach { if (name == "preReleaseBuild") dependsOn(checkNoStubs) }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":library"))
    implementation(project(":android:design"))
    implementation(project(":android:reader"))
    implementation(project(":android:sources"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json.android)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test.android)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso)
    androidTestImplementation(libs.kotlin.test.junit4)
}
