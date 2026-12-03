plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "shiori.android.sources"
}

dependencies {
    api(project(":core"))
    implementation(project(":android:sourceapi"))
}
