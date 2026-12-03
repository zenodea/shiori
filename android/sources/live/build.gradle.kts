// Runs real extensions on a device, in a debug and in a minified build. Not part of the shipped app.
// See docs/android/SOURCES.md for the commands.
plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "shiori.android.sources.live"
    defaultConfig {
        applicationId = "shiori.sources.live"
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        create("minified") {
            initWith(getByName("release"))
            isMinifyEnabled = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            // Only the consumer rules of the two modules may keep the extension ABI.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            testProguardFiles("proguard-test-rules.pro")
        }
    }
    testBuildType = if (providers.gradleProperty("liveMinified").isPresent) "minified" else "debug"
}

dependencies {
    implementation(project(":android:sources"))
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.okhttp5.mockwebserver)
}
