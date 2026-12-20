import java.net.URI
import java.util.zip.ZipFile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

/**
 * Downloads Satoshi from Fontshare at build time.
 * The ITF Free Font License allows embedding Satoshi in the app but not publishing the font files,
 * so they are never committed: they live in the build directory and in the git-ignored .fonts-cache.
 */
abstract class FetchSatoshiTask : DefaultTask() {
    @get:Input abstract val url: Property<String>
    @get:Internal abstract val cacheFile: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun fetch() {
        val zip = cacheFile.get().asFile
        if (!zip.exists() || zip.length() < 100_000) {
            zip.parentFile.mkdirs()
            val connection = URI(url.get()).toURL().openConnection()
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (waypoint build)")
            connection.connectTimeout = 30_000
            connection.readTimeout = 60_000
            connection.getInputStream().use { input -> zip.outputStream().use { input.copyTo(it) } }
        }
        val fontDir = outputDir.get().asFile.resolve("font").apply { mkdirs() }
        ZipFile(zip).use { z: ZipFile ->
            mapOf("Regular" to "satoshi_regular", "Medium" to "satoshi_medium", "Bold" to "satoshi_bold", "Black" to "satoshi_black")
                .forEach { (weight, name) ->
                    val entry = z.getEntry("Satoshi_Complete/Fonts/WEB/fonts/Satoshi-$weight.ttf")
                        ?: error("Satoshi-$weight.ttf not found in the Fontshare download")
                    z.getInputStream(entry).use { i -> fontDir.resolve("$name.ttf").outputStream().use { i.copyTo(it) } }
                }
        }
    }
}

val fetchFonts = tasks.register<FetchSatoshiTask>("fetchFonts") {
    group = "build setup"
    description = "Downloads the Satoshi font (not committed, see AGENTS.md)."
    url.set("https://api.fontshare.com/v2/fonts/download/satoshi")
    cacheFile.set(rootProject.layout.projectDirectory.file(".fonts-cache/satoshi.zip"))
    outputDir.set(layout.buildDirectory.dir("generated/fonts"))
}

android {
    namespace = "io.github.jeelnadaa.waypoint.core.designsystem"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    buildFeatures { compose = true }
}

androidComponents {
    onVariants { variant ->
        variant.sources.res?.addGeneratedSourceDirectory(fetchFonts, FetchSatoshiTask::outputDir)
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    api(project(":core:model"))
    api(project(":core:themes"))
    api(platform(libs.compose.bom))
    api(libs.compose.ui)
    api(libs.compose.foundation)
    api(libs.compose.material3)
    api(libs.compose.ui.tooling.preview)
    debugApi(libs.compose.ui.tooling)
    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
}
