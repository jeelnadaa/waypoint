import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
}

val versionProps = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}
val tomtomTrafficKey = (
    providers.environmentVariable("TOMTOM_TRAFFIC_KEY").orNull
        ?: localProps.getProperty("TOMTOM_TRAFFIC_KEY")
        ?: ""
).trim().replace("\\", "\\\\").replace("\"", "\\\"")
val versionMajor = versionProps.getProperty("VERSION_MAJOR").trim()
val versionMinor = versionProps.getProperty("VERSION_MINOR").trim()
// CI passes -PversionCode / -PversionName (from the workflow run number). Local builds use 1 / x.y.0-local.
val ciVersionCode = providers.gradleProperty("versionCode").orNull?.toInt()
val ciVersionName = providers.gradleProperty("versionName").orNull
// The Google Play edition, which Android Auto accepts: Google Play updates it, not the app itself (SPEC.md §8).
val playEdition = providers.gradleProperty("play").orNull == "true"
val keystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull

android {
    namespace = "io.github.jeelnadaa.waypoint"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    // Strips debug symbols from native libraries (Valhalla: 133 MB -> a fraction). CI installs the same NDK.
    ndkVersion = "30.0.16248370"
    defaultConfig {
        applicationId = "io.github.jeelnadaa.waypoint"
        minSdk = 26
        targetSdk = 37
        versionCode = ciVersionCode ?: 1
        versionName = ciVersionName ?: "$versionMajor.$versionMinor.0-local"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("boolean", "SELF_UPDATE", "${!playEdition}")
        buildConfigField("String", "UPDATE_REPO", "\"jeelnadaa/waypoint\"")
        // Downloadable theme/voice packs: packs.json on the repo's "packs" release (SPEC.md §5.4).
        // Offline routing regions: routing.json on the repo's "routing" release (SPEC.md §7.2).
        buildConfigField("String", "ROUTING_URL", "\"https://github.com/jeelnadaa/waypoint/releases/download/routing/routing.json\"")
        // Whole countries of base map, and buildings OpenStreetMap does not have (SPEC.md §4.2, §5.3).
        buildConfigField("String", "BASEMAP_URL", "\"https://github.com/jeelnadaa/waypoint/releases/download/basemap/basemap.json\"")
        buildConfigField("String", "BUILDINGS_URL", "\"https://github.com/jeelnadaa/waypoint/releases/download/buildings/buildings.json\"")
        buildConfigField("String", "LETTERS_URL", "\"https://tiles.openfreemap.org/fonts\"")
        buildConfigField("String", "SEARCH_URL", "\"https://github.com/jeelnadaa/waypoint/releases/download/places/places.json\"")
        // Opening hours, phone and address of a place on its page (SPEC.md §7.3).
        // Shared tiles and fonts for "download this area" (tools/themegen/offline-style.json). CI tests its own commit's file.
        val offlineStyleRef = providers.gradleProperty("offlineStyleRef").orNull ?: "main"
        buildConfigField("String", "OFFLINE_STYLE_URL", "\"https://raw.githubusercontent.com/jeelnadaa/waypoint/$offlineStyleRef/tools/themegen/offline-style-2.json\"")
        buildConfigField("String", "DETAILS_URL", "\"https://nominatim.openstreetmap.org\"")
        buildConfigField("String", "PACKS_URL", "\"https://github.com/jeelnadaa/waypoint/releases/download/packs/packs.json\"")
        buildConfigField("String", "PHOTON_URL", "\"https://photon.komoot.io\"")
        buildConfigField("String", "VALHALLA_URL", "\"https://valhalla1.openstreetmap.de\"")
        buildConfigField("String", "TOMTOM_TRAFFIC_KEY", "\"$tomtomTrafficKey\"")
    }

    signingConfigs {
        create("release") {
            if (keystorePath != null) {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Unsigned when the keystore is not available (local builds); CI always signs.
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
            // Phones only: every current Android phone is arm64. Keeps the release APK in budget (SPEC.md §13).
            ndk { abiFilters += "arm64-v8a" }
        }
        debug {
            // Debug also runs on the x86_64 emulator (CI instrumented tests).
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.systemProperty("robolectric.pixelCopyRenderMode", "hardware") }
        }
        animationsDisabled = true
    }
    // The emulator tests draw the downloadable worlds too.
    sourceSets.getByName("androidTest").assets.srcDir("../packs/themes")
    if (playEdition) sourceSets.getByName("release").manifest.srcFile("src/play/AndroidManifest.xml")
    packaging {
        resources.excludes += listOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/versions/9/previous-compilation-data.bin")
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// The profile is recorded on CI's emulator, which needs its own native libraries. The released app stays arm64 only.
androidComponents.finalizeDsl { dsl ->
    dsl.buildTypes.filter { it.name == "nonMinifiedRelease" || it.name == "benchmarkRelease" }.forEach { it.ndk { abiFilters += "x86_64" } }
}

baselineProfile { automaticGenerationDuringBuild = false }

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:themes"))
    implementation(project(":core:map"))
    implementation(project(":core:location"))
    implementation(project(":core:search"))
    implementation(project(":core:nav"))
    implementation(project(":core:data"))
    implementation(project(":core:update"))
    implementation(project(":core:voice"))
    implementation(project(":core:packs"))
    implementation(project(":core:routing"))
    implementation(project(":feature:game"))
    implementation(project(":car"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.splashscreen)
    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))
    implementation(libs.androidx.work.runtime)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.okhttp.mockwebserver)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.uiautomator)
    androidTestImplementation(libs.play.services.location)
    androidTestImplementation(libs.maplibre)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
