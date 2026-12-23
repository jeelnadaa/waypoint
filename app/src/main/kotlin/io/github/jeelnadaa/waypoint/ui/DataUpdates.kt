package io.github.jeelnadaa.waypoint.ui

import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.WpBanner
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.map.OfflineTilesState
import io.github.jeelnadaa.waypoint.core.packs.PacksState
import io.github.jeelnadaa.waypoint.core.routing.AreasState
import io.github.jeelnadaa.waypoint.core.search.SearchAreasState

/** Newer versions of what is on the phone: map, buildings, roads, places, worlds and voices (SPEC.md §4.2). The app itself is not one of them. */
data class DataUpdates(val items: List<Item> = emptyList()) {
    enum class Kind(@StringRes val label: Int?) {
        MAP(R.string.country_map), BUILDINGS(R.string.country_buildings), ROADS(R.string.data_roads), PLACES(R.string.offline_search),
        /** A world or voice, called by its own name. */
        PACK(null),
    }

    /** [size] in bytes; [progress] while it is being downloaded. */
    data class Item(val kind: Kind, val id: String, val name: String, val version: Int, val size: Long, val progress: Float? = null, val failed: Boolean = false)

    val waiting: List<Item> get() = items.filter { it.progress == null }
    val waitingSize: Long get() = waiting.sumOf { it.size }
    val failed: Boolean get() = waiting.any { it.failed }

    /** How far the ones being downloaded are, together. */
    val percent: Int
        get() = items.filter { it.progress != null }.let { l -> l.sumOf { it.size }.let { all -> if (all <= 0) 0 else (l.sumOf { it.size * it.progress!!.toDouble() } * 100 / all).toInt() } }

    /** Without worlds and voices, which come by themselves on Wi-Fi. */
    val maps: DataUpdates get() = DataUpdates(items.filter { it.kind != Kind.PACK })

    /** The same updates have the same key, however far they are. */
    val key: String get() = items.joinToString(" ") { "${it.kind}/${it.id}/${it.version}" }

    companion object {
        fun of(tiles: OfflineTilesState, routing: AreasState, search: SearchAreasState, packs: PacksState): DataUpdates = DataUpdates(
            tiles.maps.mapNotNull { m ->
                val files = tiles.updatesOf(m.parts).ifEmpty { return@mapNotNull null }
                Item(Kind.MAP, m.id, m.name, m.version, m.size, tiles.fraction(m.parts).takeIf { tiles.isDownloading(files) }, tiles.error != null)
            } + tiles.buildings.mapNotNull { b ->
                val files = tiles.updatesOf(b.cells).ifEmpty { return@mapNotNull null }
                val here = tiles.onPhone(b.cells)
                Item(Kind.BUILDINGS, b.id, b.name, b.version, here.sumOf { it.size }, tiles.fraction(here).takeIf { tiles.isDownloading(files) }, tiles.error != null)
            } + routing.entries.filter { it.updateAvailable }.map { Item(Kind.ROADS, it.area.id, it.area.name, it.area.version, it.area.downloadSize, it.progress, it.error != null) } +
                search.entries.filter { it.updateAvailable }.map { Item(Kind.PLACES, it.area.id, it.area.name, it.area.version, it.area.downloadSize, it.progress, it.error != null) } +
                packs.entries.filter { it.updateAvailable }.map { Item(Kind.PACK, it.info.key, it.info.name, it.info.version, it.info.size, it.progress, it.error != null) },
        )
    }
}

/** "Map, Places, Outlaw" */
@Composable
fun DataUpdates.names(): String = names(LocalContext.current)

fun DataUpdates.names(context: android.content.Context): String = items.map { i -> i.kind.label?.let(context::getString) ?: i.name }.distinct().joinToString()

/** Newer data for what was downloaded, with the button that gets it. */
@Composable
fun DataUpdatesBanner(updates: DataUpdates, onUpdate: () -> Unit, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    if (updates.items.isEmpty()) return
    val waits = updates.waiting.isNotEmpty()
    WpBanner(
        WpIcons.Download, stringResource(R.string.data_updates_title),
        if (waits) stringResource(R.string.data_updates_sub, updates.names(), Formatter.formatShortFileSize(LocalContext.current, updates.waitingSize).replace(' ', '\u00a0')) else stringResource(R.string.data_updating, updates.percent),
        if (waits) stringResource(R.string.data_update) else null, onUpdate, modifier,
        onDismiss = onDismiss?.let { stringResource(R.string.data_update_later) to it },
    )
}
