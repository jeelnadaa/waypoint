package io.github.jeelnadaa.waypoint.core.themes

import android.content.res.AssetManager
import android.util.Log
import io.github.jeelnadaa.waypoint.core.model.PackLocation
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A loaded, validated theme pack, built in or downloaded. */
data class ThemePack(val manifest: ThemeManifest, val location: PackLocation) {
    val id: String get() = manifest.id
    val lexicon: Lexicon by lazy { Lexicon(manifest.lexicon) }
    val styleUri: String get() = location.uri(manifest.style)
    fun styleUriFor(night: Boolean): String {
        val chosen = if (night) manifest.variants?.night else manifest.variants?.day
        return location.uri(chosen ?: manifest.style)
    }
    fun file(relative: String) = location.path(relative)
}

/**
 * Loads theme packs: built in (assets/themes) and downloaded ([downloaded]/<id>). A built-in pack wins over a
 * downloaded one with the same id. Broken packs are skipped and logged, never a crash.
 */
class ThemeRepository(private val assets: AssetManager, private val appVersion: Int, private val downloaded: File? = null) {
    @Volatile private var cache: List<ThemePack>? = null

    /** Forget loaded packs (after a pack was installed or removed). */
    fun invalidate() { cache = null }

    suspend fun all(): List<ThemePack> = cache ?: withContext(Dispatchers.IO) {
        loadAll().also { cache = it }
    }

    suspend fun byId(id: String?): ThemePack {
        val packs = all()
        return packs.firstOrNull { it.id == id } ?: packs.firstOrNull { it.id == DEFAULT_ID } ?: packs.first()
    }

    private fun loadAll(): List<ThemePack> {
        // Some AssetManager implementations (e.g. Robolectric) list nested paths; keep the first segment.
        val builtIn = assets.list(ROOT).orEmpty().map { it.substringBefore('/') }.distinct().sorted().mapNotNull { folder ->
            val dir = "$ROOT/$folder"
            load(folder, PackLocation.Asset(dir), { assets.open("$dir/theme.json").bufferedReader().use { it.readText() } }) { rel ->
                runCatching { assets.open("$dir/$rel").close(); true }.getOrDefault(false)
            }
        }
        val ids = builtIn.map { it.id }.toSet()
        val extra = downloaded?.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") && it.name !in ids }
            .sortedBy { it.name }.mapNotNull { dir ->
                load(dir.name, PackLocation.Files(dir.absolutePath), { File(dir, "theme.json").readText() }) { File(dir, it).isFile }
            }
        return (builtIn + extra).sortedBy { if (it.id == DEFAULT_ID) "" else it.manifest.name }
    }

    private fun load(folder: String, location: PackLocation, json: () -> String, exists: (String) -> Boolean): ThemePack? = runCatching {
        val manifest = ThemeManifest.parse(json())
        val errors = ThemeValidator.validate(manifest, folder, exists, appVersion)
        if (errors.isNotEmpty()) {
            Log.w(TAG, "Skipping theme '$folder': ${errors.joinToString("; ")}")
            null
        } else {
            ThemePack(manifest, location)
        }
    }.onFailure { Log.w(TAG, "Skipping theme '$folder': ${it.message}") }.getOrNull()

    companion object {
        const val ROOT = "themes"
        const val DEFAULT_ID = "tactical"
        private const val TAG = "ThemeRepository"
    }
}
