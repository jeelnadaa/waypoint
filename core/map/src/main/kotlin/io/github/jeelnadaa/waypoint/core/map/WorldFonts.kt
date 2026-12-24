package io.github.jeelnadaa.waypoint.core.map

import android.content.res.AssetManager
import android.graphics.Typeface
import java.util.concurrent.ConcurrentHashMap

/** The worlds' display fonts for what is drawn outside Compose, each file read once. */
object WorldFonts {
    private const val ASSET = "asset:"
    private val loaded = ConcurrentHashMap<String, Typeface>()

    fun key(path: String, downloaded: Boolean) = if (downloaded) path else ASSET + path

    /** [key] from [MapOverlayColors.font]; the phone's own bold font when there is none. */
    fun of(assets: AssetManager, key: String?): Typeface {
        if (key == null) return Typeface.DEFAULT_BOLD
        return loaded.getOrPut(key) {
            runCatching { if (key.startsWith(ASSET)) Typeface.createFromAsset(assets, key.removePrefix(ASSET)) else Typeface.createFromFile(key) }.getOrDefault(Typeface.DEFAULT_BOLD)
        }
    }
}
