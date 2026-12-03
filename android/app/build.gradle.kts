plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val releaseVersion = providers.gradleProperty("shioriVersion").orElse("1.0.0").get()

android {
    namespace = "shiori.android"
    defaultConfig {
        applicationId = "app.shiori.android"
        targetSdk = 36
        versionName = releaseVersion
        // X.Y.Z as one growing number.
        versionCode = releaseVersion.split('.').map(String::toInt).let { (x, y, z) -> x * 1_000_000 + y * 1_000 + z }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            // Debug builds show made-up sources and downloads unless -PshioriFakes=false.
            buildConfigField("boolean", "USE_FAKES", providers.gradleProperty("shioriFakes").orElse("true").get())
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    androidResources.generateLocaleConfig = false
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
