package io.github.jeelnadaa.waypoint.core.voice

import android.content.res.AssetManager
import android.util.Log
import io.github.jeelnadaa.waypoint.core.model.PackLocation
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads voice packs: built in (assets/voices) and downloaded ([downloaded]/<id>); a built-in pack wins over a
 * downloaded one with the same id. Broken packs are skipped and logged.
 */
class VoiceRepository(private val assets: AssetManager, private val downloaded: File? = null) {
    @Volatile private var cache: List<VoicePack>? = null
    private val generation = java.util.concurrent.atomic.AtomicInteger()

    /** Forget loaded packs (after a pack was installed or removed). */
    fun invalidate() { generation.incrementAndGet(); cache = null }

    suspend fun all(): List<VoicePack> = cache ?: withContext(Dispatchers.IO) {
        val started = generation.get()
        val builtIn = assets.list(ROOT).orEmpty().map { it.substringBefore('/') }.filterNot { it.startsWith(".") }.distinct().sorted()
            .mapNotNull { folder ->
                val dir = "$ROOT/$folder"
                load(folder, PackLocation.Asset(dir), { assets.open("$dir/voice.json").bufferedReader().use { it.readText() } }) { f ->
                    runCatching { assets.open("$dir/$f").close(); true }.getOrDefault(false)
                }
            }
        val ids = builtIn.map { it.id }.toSet()
        val extra = downloaded?.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith(".") && it.name !in ids }
            .sortedBy { it.name }.mapNotNull { dir ->
                load(dir.name, PackLocation.Files(dir.absolutePath), { File(dir, "voice.json").readText() }) { File(dir, it).isFile }
            }
        (builtIn + extra).also {
            // A list read while a pack was being installed does not have it: read again next time.
            if (generation.get() == started) cache = it
        }
    }

    private fun load(folder: String, location: PackLocation, json: () -> String, exists: (String) -> Boolean): VoicePack? = runCatching {
        val m = VoiceManifest.parse(json())
        val errors = VoiceValidator.validate(m, folder, exists)
        if (errors.isEmpty()) VoicePack(m, location) else {
            Log.w(TAG, "Skipping voice '$folder': ${errors.joinToString("; ")}")
            null
        }
    }.onFailure { Log.w(TAG, "Skipping voice '$folder': ${it.message}") }.getOrNull()

    suspend fun byId(id: String?): VoicePack? = id?.let { wanted -> all().firstOrNull { it.id == wanted } }

    /** The voice that came with the app: it speaks when another one cannot. */
    suspend fun builtIn(): VoicePack? = all().firstOrNull { !it.location.downloaded }

    companion object {
        const val ROOT = "voices"
        private const val TAG = "VoiceRepository"
    }
}
