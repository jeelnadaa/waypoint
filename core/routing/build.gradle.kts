import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

// Offline routing (SPEC.md §4 Phase 3, §7.2): Valhalla on the phone with region tiles built and hosted on GitHub.
android {
    namespace = "io.github.jeelnadaa.waypoint.core.routing"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":core:nav"))
    api(libs.okhttp)
    implementation(libs.valhalla.mobile)
    implementation(libs.valhalla.models.config) // runtime-scoped in the library's POM, but its config type is in the API
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
