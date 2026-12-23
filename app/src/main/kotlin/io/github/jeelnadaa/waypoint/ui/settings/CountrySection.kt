package io.github.jeelnadaa.waypoint.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpSmallButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.map.OfflineTilesState
import io.github.jeelnadaa.waypoint.core.map.TileFile
import io.github.jeelnadaa.waypoint.core.map.TilesError
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.routing.AreasState
import io.github.jeelnadaa.waypoint.core.search.SearchAreasState

/** Everything one country needs without internet: map, buildings, roads and places, as one download. */
data class OfflineCountry(
    val id: String,
    val name: String,
    /** Bytes of the whole, and of what is still to come. */
    val total: Long,
    val left: Long,
    val downloading: Boolean,
    val failed: Boolean,
    /** All of it is here, some in an older version. */
    val onlyUpdates: Boolean = false,
) {
    val complete: Boolean get() = left == 0L
    val percent: Int get() = if (total <= 0) 0 else ((total - left) * 100 / total).toInt()

    companion object {
        /** Countries with a map or buildings of their own; the routing test region is not one. */
        fun list(tiles: OfflineTilesState, routing: AreasState, search: SearchAreasState): List<OfflineCountry> =
            (tiles.maps.map { it.id to it.name } + tiles.buildings.map { it.id to it.name }).distinctBy { it.first }.map { (id, name) ->
                val files = files(tiles, id)
                val road = routing.entries.firstOrNull { it.area.id == id }
                val place = search.entries.firstOrNull { it.area.id == id }
                fun left(size: Long, ready: Boolean, progress: Float?) = if (ready) 0 else (size * (1 - (progress ?: 0f))).toLong()
                val filesSize = files.sumOf { it.size }
                val filesLeft = if (tiles.isComplete(files)) 0 else (filesSize * (1 - tiles.fraction(files).toDouble())).toLong().coerceAtLeast(1)
                OfflineCountry(
                    id, name,
                    total = filesSize + (road?.area?.downloadSize ?: 0) + (place?.area?.downloadSize ?: 0),
                    left = filesLeft + (road?.let { left(it.area.downloadSize, it.installed && !it.updateAvailable, it.progress) } ?: 0) +
                        (place?.let { left(it.area.downloadSize, it.installed && !it.updateAvailable, it.progress) } ?: 0),
                    downloading = tiles.isDownloading(files) || road?.progress != null || place?.progress != null,
                    failed = (tiles.error != null && !tiles.isComplete(files)) || road?.error != null || place?.error != null,
                    onlyUpdates = files.size == files.count { it.file in tiles.files } + tiles.updatesOf(files).size && road?.installed != false && place?.installed != false,
                )
            }

        fun files(tiles: OfflineTilesState, id: String): List<TileFile> =
            tiles.maps.firstOrNull { it.id == id }?.parts.orEmpty() + tiles.buildings.firstOrNull { it.id == id }?.cells.orEmpty()
    }
}

class CountryActions(
    val downloadAll: (id: String) -> Unit = {},
    val download: (List<TileFile>) -> Unit = {},
    val stop: () -> Unit = {},
    val removeMap: (id: String) -> Unit = {},
    val removeBuildings: () -> Unit = {},
    val retry: () -> Unit = {},
)

/** "All of India" first, then its map and its buildings on their own. Roads and places have their sections below. */
fun LazyListScope.countrySection(countries: List<OfflineCountry>, tiles: OfflineTilesState, here: GeoPoint?, freeBytes: Long, metered: Boolean, actions: CountryActions) {
    if (countries.isEmpty() && tiles.error != null) item {
        WpListRow(
            title = stringResource(R.string.packs_offline),
            leading = { WpIconTile(WpIcons.Wifi, size = 44.dp) },
            trailing = { Text(stringResource(R.string.retry), style = WpType.label, color = Wp.tokens.accent) },
            onClick = actions.retry,
        )
    }
    countries.forEach { c ->
        item(key = "country-${c.id}") {
            val context = LocalContext.current
            fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
            WpSectionHeader(stringResource(R.string.country_title, c.name), Modifier.padding(top = 8.dp))
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.country_sub), style = WpType.small, color = Wp.tokens.onSurfaceDim)
                when {
                    c.complete -> Text(stringResource(R.string.country_ready), style = WpType.label, color = Wp.tokens.accent)
                    c.downloading -> {
                        Text(stringResource(R.string.country_progress, c.percent, size(c.left)), style = WpType.label, color = Wp.tokens.accent)
                        Text(stringResource(R.string.country_background), style = WpType.small, color = Wp.tokens.onSurfaceDim)
                    }
                    c.onlyUpdates -> Text(stringResource(R.string.country_newer), style = WpType.label, color = Wp.tokens.accent)
                    else -> {
                        WpPrimaryButton(stringResource(R.string.country_download, size(c.left)), { actions.downloadAll(c.id) }, Modifier.fillMaxWidth(), icon = WpIcons.Download)
                        // Unpacked, roads and places take about three times their download.
                        val warning = when {
                            freeBytes in 0 until c.left * 2 -> stringResource(R.string.country_space, size(freeBytes))
                            c.failed -> stringResource(R.string.country_failed)
                            metered -> stringResource(R.string.country_metered)
                            else -> null
                        }
                        warning?.let { Text(it, style = WpType.small, color = Wp.tokens.accent) }
                    }
                }
            }
        }
        tiles.maps.firstOrNull { it.id == c.id }?.let { m ->
            item(key = "map-${c.id}") {
                TilesRow(stringResource(R.string.country_map), WpIcons.Map, m.parts, tiles, actions, onRemove = { actions.removeMap(m.id) })
            }
        }
        tiles.buildings.firstOrNull { it.id == c.id }?.let { b ->
            item(key = "buildings-${c.id}") {
                TilesRow(stringResource(R.string.country_buildings), WpIcons.Home, b.cells, tiles, actions, onRemove = actions.removeBuildings)
            }
            val near = here?.let { p -> tiles.squaresAround(p) }.orEmpty()
            if (near.isNotEmpty() && !tiles.isComplete(b.cells) && !tiles.isDownloading(b.cells)) item(key = "near-${c.id}") {
                TilesRow(stringResource(R.string.country_buildings_near), WpIcons.Locate, near, tiles, actions, onRemove = actions.removeBuildings)
            }
        }
    }
}

@Composable
private fun TilesRow(title: String, icon: ImageVector, files: List<TileFile>, tiles: OfflineTilesState, actions: CountryActions, onRemove: () -> Unit) {
    val context = LocalContext.current
    // Newer versions of what is here; of the buildings only the squares on the phone.
    val updates = tiles.updatesOf(files)
    val size = Formatter.formatShortFileSize(context, updates.ifEmpty { files }.sumOf { it.size })
    val complete = tiles.isComplete(files)
    val downloading = tiles.isDownloading(files)
    val some = files.any { it.file in tiles.files }
    val percent = (tiles.fraction(files) * 100).toInt()
    val status = when {
        downloading -> stringResource(R.string.downloading, percent)
        complete -> stringResource(R.string.routing_ready, size)
        tiles.error != null && (some || updates.isNotEmpty()) -> stringResource(tilesErrorText(tiles.error!!))
        updates.isNotEmpty() -> stringResource(R.string.routing_update, size)
        some -> stringResource(R.string.country_part, percent, size)
        else -> stringResource(R.string.routing_download_size, size)
    }
    WpListRow(
        title = title,
        subtitle = status,
        leading = { WpIconTile(icon, filled = complete || updates.isNotEmpty(), size = 44.dp) },
        trailing = {
            when {
                downloading -> WpIconButton(WpIcons.Close, stringResource(R.string.country_stop, title), actions.stop, size = 44.dp)
                updates.isNotEmpty() -> {
                    WpSmallButton(stringResource(R.string.data_update), { actions.download(updates) }, description = stringResource(R.string.pack_update, title))
                    WpIconButton(WpIcons.Trash, stringResource(R.string.pack_remove, title), onRemove, size = 44.dp)
                }
                complete -> WpIconButton(WpIcons.Trash, stringResource(R.string.pack_remove, title), onRemove, size = 44.dp)
                else -> WpIconButton(WpIcons.Download, stringResource(R.string.pack_download, title), { actions.download(files) }, size = 44.dp)
            }
        },
        onClick = { if (!complete && !downloading) actions.download(updates.ifEmpty { files }) },
    )
}

private fun tilesErrorText(e: TilesError): Int = when (e) {
    TilesError.NETWORK -> R.string.pack_error_network
    TilesError.CHECKSUM -> R.string.pack_error_checksum
    TilesError.NO_SPACE -> R.string.routing_no_space
    TilesError.TOO_NEW -> R.string.pack_error_too_new
}
