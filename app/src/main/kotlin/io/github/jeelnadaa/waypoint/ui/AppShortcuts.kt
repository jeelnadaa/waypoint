package io.github.jeelnadaa.waypoint.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import io.github.jeelnadaa.waypoint.MainActivity
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.search.PlaceCategory
import io.github.jeelnadaa.waypoint.core.themes.Lexicon

/** Long-press on the app icon: straight home, to work, to the parked car, or to the nearest fuel. */
object AppShortcuts {
    private const val SCHEME = "waypoint"

    sealed interface Target {
        data class Go(val kind: SavedPlaceKind) : Target
        data class Find(val category: PlaceCategory) : Target
    }

    fun parse(uri: String?): Target? {
        val parts = uri?.takeIf { it.startsWith("$SCHEME://") }?.removePrefix("$SCHEME://")?.split('/') ?: return null
        val word = parts.getOrNull(1)?.uppercase() ?: return null
        return when (parts[0]) {
            "go" -> SavedPlaceKind.entries.firstOrNull { it.name == word && it != SavedPlaceKind.CUSTOM }?.let(Target::Go)
            "find" -> PlaceCategory.entries.firstOrNull { it.name == word }?.let(Target::Find)
            else -> null
        }
    }

    fun publish(context: Context, saved: List<SavedPlace>, lexicon: Lexicon) {
        fun shortcut(uri: String, label: String, icon: Int, rank: Int) = ShortcutInfoCompat.Builder(context, uri)
            .setShortLabel(label)
            .setIcon(IconCompat.createWithResource(context, icon))
            .setRank(rank)
            .setIntent(Intent(Intent.ACTION_VIEW, Uri.parse("$SCHEME://$uri"), context, MainActivity::class.java))
            .build()
        val kinds = saved.map { it.kind }.toSet()
        val list = listOfNotNull(
            shortcut("go/home", lexicon.one("home"), R.drawable.ic_shortcut_home, 0).takeIf { SavedPlaceKind.HOME in kinds },
            shortcut("go/work", lexicon.one("work"), R.drawable.ic_shortcut_work, 1).takeIf { SavedPlaceKind.WORK in kinds },
            shortcut("go/parked", context.getString(R.string.parked_car), R.drawable.ic_shortcut_car, 2).takeIf { SavedPlaceKind.PARKED in kinds },
            shortcut("find/fuel", context.getString(R.string.cat_fuel), R.drawable.ic_shortcut_fuel, 3),
        )
        runCatching { ShortcutManagerCompat.setDynamicShortcuts(context, list) }
    }
}
