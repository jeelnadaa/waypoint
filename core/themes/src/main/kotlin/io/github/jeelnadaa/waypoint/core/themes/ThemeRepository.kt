package io.github.jeelnadaa.waypoint.core.themes

import android.content.res.AssetManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A loaded, validated theme pack. [assetDir] is e.g. "themes/tactical". */
data class ThemePack(val manifest: ThemeManifest, val assetDir: String) {
    val id: String get() = manifest.id
    val lexicon: Lexicon by lazy { Lexicon(manifest.lexicon) }
    val styleUri: String get() = "asset://$assetDir/${manifest.style}"
    fun assetPath(relative: String) = "$assetDir/$relative"
}

/** Loads built-in theme packs from assets/themes. Broken packs are skipped and logged, never a crash. */
class ThemeRepository(private val assets: AssetManager, private val appVersion: Int) {
    @Volatile private var cache: List<ThemePack>? = null

    suspend fun all(): List<ThemePack> = cache ?: withContext(Dispatchers.IO) {
        loadAll().also { cache = it }
    }

    suspend fun byId(id: String?): ThemePack {
        val packs = all()
        return packs.firstOrNull { it.id == id } ?: packs.firstOrNull { it.id == DEFAULT_ID } ?: packs.first()
    }

    private fun loadAll(): List<ThemePack> {
        // Some AssetManager implementations (e.g. Robolectric) list nested paths; keep the first segment.
        val folders = assets.list(ROOT).orEmpty().map { it.substringBefore('/') }.distinct().sorted()
        return folders.mapNotNull { folder ->
            val dir = "$ROOT/$folder"
            runCatching {
                val manifest = ThemeManifest.parse(assets.open("$dir/theme.json").bufferedReader().use { it.readText() })
                val errors = ThemeValidator.validate(manifest, folder, { exists("$dir/$it") }, appVersion)
                if (errors.isNotEmpty()) {
                    Log.w(TAG, "Skipping theme '$folder': ${errors.joinToString("; ")}")
                    null
                } else {
                    ThemePack(manifest, dir)
                }
            }.onFailure { Log.w(TAG, "Skipping theme '$folder': ${it.message}") }.getOrNull()
        }.sortedBy { if (it.id == DEFAULT_ID) "" else it.manifest.name }
    }

    private fun exists(path: String): Boolean = runCatching { assets.open(path).close(); true }.getOrDefault(false)

    companion object {
        const val ROOT = "themes"
        const val DEFAULT_ID = "tactical"
        private const val TAG = "ThemeRepository"
    }
}
