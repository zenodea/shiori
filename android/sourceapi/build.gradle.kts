plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "shiori.android.sourceapi"
    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xcontext-parameters",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

// Extensions are compiled against these libraries and expect the app to contain them, hence `api`.
dependencies {
    api(libs.kotlinx.coroutines.android)
    api(libs.kotlinx.serialization.json.android)
    api(libs.kotlinx.serialization.json.okio)
    api(libs.kotlinx.serialization.protobuf)
    api(libs.okhttp5)
    api(libs.okhttp5.brotli)
    api(libs.okhttp5.zstd)
    api(libs.jsoup)
    api(libs.rxjava)
    api(libs.injekt)
    api(libs.quickjs)
    api(libs.androidx.preference)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit4)
}
