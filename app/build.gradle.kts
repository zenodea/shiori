import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.compose.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.compose.desktop.application.tasks.AbstractJPackageTask

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core"))
    implementation(project(":engine"))
    implementation(project(":export"))
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("net.java.dev.jna:jna:5.17.0")
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.jupiter.engine)
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    from(listOf(rootProject.file("LICENSE"), rootProject.file("THIRD_PARTY_NOTICES.md"))) { into("licenses") }
}

val renderAppIcons = tasks.register<JavaExec>("renderAppIcons") {
    group = "distribution"
    description = "Render PNG/iconset assets from the application SVG"
    dependsOn(tasks.named("classes"))
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("shiori.app.MainKt")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    args("--export-icons", layout.buildDirectory.dir("native-icons").get().asFile.absolutePath)
    outputs.dir(layout.buildDirectory.dir("native-icons/Shiori.iconset"))
    outputs.file(layout.buildDirectory.file("native-icons/shiori.png"))
}

val generateMacIcon = tasks.register<Exec>("generateMacIcon") {
    group = "distribution"
    dependsOn(renderAppIcons)
    onlyIf { System.getProperty("os.name").contains("Mac", ignoreCase = true) }
    val iconset = layout.buildDirectory.dir("native-icons/Shiori.iconset")
    val icon = layout.buildDirectory.file("native-icons/Shiori.icns")
    inputs.dir(iconset)
    outputs.file(icon)
    commandLine("/usr/bin/iconutil", "-c", "icns", iconset.get().asFile, "-o", icon.get().asFile)
}

// Compose 1.12.2 defaults to stripping bin/java. Suwayomi needs that launcher.
// This internal flag is pinned to the plugin version; bundle verification checks it.
@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")
tasks.withType<AbstractJLinkTask>().configureEach {
    stripNativeCommands.set(false)
}

tasks.withType<AbstractJPackageTask>().configureEach {
    dependsOn(renderAppIcons)
    if (System.getProperty("os.name").contains("Mac", ignoreCase = true)) dependsOn(generateMacIcon)
}

compose.desktop {
    application {
        mainClass = "shiori.app.MainKt"
        if (System.getProperty("os.name").contains("Mac", ignoreCase = true)) {
            jvmArgs += "-Xdock:name=Shiori"
        }

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "Shiori"
            packageVersion = providers.gradleProperty("shioriVersion").orElse("1.0.0").get()
            description = "Browse manga sources and export Kindle-ready books"
            vendor = "Shiori"
            // Suwayomi runs as a child JVM and its extension dependencies are dynamic.
            includeAllModules = true
            macOS {
                bundleID = "app.shiori.desktop"
                dockName = "Shiori"
                iconFile.set(layout.buildDirectory.file("native-icons/Shiori.icns"))
            }
            linux {
                packageName = "shiori"
                shortcut = true
                menuGroup = "Graphics"
                iconFile.set(layout.buildDirectory.file("native-icons/shiori.png"))
            }
        }
    }
}
