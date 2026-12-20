package io.github.jeelnadaa.waypoint.core.voice

import android.content.res.AssetManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Loads voice packs from assets/voices. Broken packs are skipped and logged. */
class VoiceRepository(private val assets: AssetManager) {
    @Volatile private var cache: List<VoicePack>? = null

    suspend fun all(): List<VoicePack> = cache ?: withContext(Dispatchers.IO) {
        val folders = assets.list(ROOT).orEmpty().map { it.substringBefore('/') }.filterNot { it.startsWith(".") }.distinct().sorted()
        folders.mapNotNull { folder ->
            val dir = "$ROOT/$folder"
            runCatching {
                val m = VoiceManifest.parse(assets.open("$dir/voice.json").bufferedReader().use { it.readText() })
                val errors = VoiceValidator.validate(m, folder) { f -> runCatching { assets.open("$dir/$f").close(); true }.getOrDefault(false) }
                if (errors.isEmpty()) VoicePack(m, dir) else {
                    Log.w(TAG, "Skipping voice '$folder': ${errors.joinToString("; ")}")
                    null
                }
            }.onFailure { Log.w(TAG, "Skipping voice '$folder': ${it.message}") }.getOrNull()
        }.also { cache = it }
    }

    suspend fun byId(id: String?): VoicePack? = id?.let { wanted -> all().firstOrNull { it.id == wanted } }

    companion object {
        const val ROOT = "voices"
        private const val TAG = "VoiceRepository"
    }
}
