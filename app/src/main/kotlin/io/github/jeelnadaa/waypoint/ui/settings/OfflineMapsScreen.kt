package io.github.jeelnadaa.waypoint.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSecondaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpTopBar
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.map.OfflineArea
import io.github.jeelnadaa.waypoint.core.map.OfflineMaps
import io.github.jeelnadaa.waypoint.core.map.TileMath
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun OfflineMapsScreen(state: AppUiState, vm: MainViewModel) {
    val t = Wp.tokens
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    var areas by remember { mutableStateOf<List<OfflineArea>>(emptyList()) }
    val live = remember { mutableStateMapOf<Long, OfflineArea>() }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun refresh() { areas = runCatching { vm.offline.list() }.getOrDefault(emptyList()) }
    LaunchedEffect(Unit) { refresh() }
    fun fetch(start: suspend () -> Long) = scope.launch {
        runCatching {
            val id = start()
            refresh()
            vm.offline.progress(id).collect { live[id] = it; if (it.complete) refresh() }
        }.onFailure { if (it !is kotlinx.coroutines.CancellationException) error = it.message }
    }

    val newAreaName = stringResource(R.string.area_name, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date()))
    val area = state.visibleArea
    val tiles = area?.let { TileMath.count(it.south, it.west, it.north, it.east, OfflineMaps.MIN_ZOOM, OfflineMaps.MAX_ZOOM) }
    val tooLarge = tiles != null && tiles > OfflineMaps.MAX_TILES

    Column(Modifier.fillMaxSize().background(t.surface).statusBarsPadding().navigationBarsPadding()) {
        WpTopBar(stringResource(R.string.offline_maps), onBack = { vm.open(Screen.Settings) })
        val free = remember { vm.freeBytes() }
        val metered = remember(state.online) { vm.onMeteredNetwork() }
        val actions = remember { CountryActions(vm::downloadCountry, vm::downloadTiles, vm::stopTiles, vm::removeOfflineMap, vm::removeBuildings, vm::refreshTiles) }
        val here = vm.player.collectAsStateWithLifecycle().value?.fix?.point
        LazyColumn(Modifier.weight(1f)) {
            updatesSection(state.dataUpdates, state.checkingData, state.dataCheckFailed, metered, state.settings?.autoDownloadUpdates ?: true, vm::setAutoUpdates, vm::updateData) { vm.checkData(now = true) }
            countrySection(OfflineCountry.list(state.tiles, state.routingAreas, state.searchAreas), state.tiles, here, free, metered, actions)
            routingAreasSection(state.routingAreas, vm::installRoutingArea, vm::removeRoutingArea, vm::refreshRoutingAreas)
            searchAreasSection(state.searchAreas, vm::installSearchArea, vm::removeSearchArea, vm::refreshSearchAreas)
            item {
                WpSectionHeader(stringResource(R.string.other_areas), Modifier.padding(top = 16.dp))
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    WpSecondaryButton(
                        stringResource(R.string.download_visible_area),
                        icon = WpIcons.Download,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val a = area?.takeIf { !tooLarge && state.online } ?: return@WpSecondaryButton
                            fetch { vm.offline.download(newAreaName, a.south, a.west, a.north, a.east, density) }
                        },
                    )
                    if (tiles != null) {
                        Text(
                            if (tooLarge) stringResource(R.string.area_too_large)
                            else stringResource(R.string.download_estimate, "%,d".format(tiles), Formatter.formatShortFileSize(context, TileMath.estimateBytes(tiles))),
                            style = WpType.small, color = if (tooLarge) t.accent else t.onSurfaceDim, modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    error?.let { Text(it, style = WpType.small, color = t.accent, modifier = Modifier.padding(top = 8.dp)) }
                }
            }
            if (areas.isEmpty()) item { Text(stringResource(R.string.no_offline_areas), style = WpType.body, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp)) }
            items(areas, key = { it.id }) { stored ->
                val a = live[stored.id] ?: stored
                val pct = if (a.required > 0) (a.completed * 100 / a.required).toInt() else 0
                WpListRow(
                    title = a.name,
                    subtitle = when {
                        !a.complete -> stringResource(R.string.downloading, pct)
                        a.createdAt > 0 -> stringResource(R.string.area_from, Formatter.formatShortFileSize(context, a.bytes), DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(a.createdAt)))
                        else -> stringResource(R.string.downloaded, Formatter.formatShortFileSize(context, a.bytes))
                    },
                    leading = { WpIconTile(WpIcons.Map, filled = a.complete, size = 44.dp) },
                    trailing = {
                        // Nobody says whether these have a newer version; fetching them again always brings the newest.
                        if (state.online && (a.complete || live[a.id] == null)) WpIconButton(WpIcons.Refresh, stringResource(R.string.area_again, a.name), { live.remove(a.id); fetch { vm.offline.again(a.id) } }, size = 44.dp)
                        WpIconButton(WpIcons.Trash, stringResource(R.string.delete), { scope.launch { vm.offline.delete(a.id); live.remove(a.id); refresh() } }, size = 44.dp)
                    },
                )
            }
        }
    }
}
