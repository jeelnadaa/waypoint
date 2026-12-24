package io.github.jeelnadaa.waypoint.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.BuildConfig
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpBanner
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpSwitchRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpTopBar
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.DataUpdatesBanner
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.UpdateUi
import io.github.jeelnadaa.waypoint.ui.world.MapLayers
import io.github.jeelnadaa.waypoint.ui.world.PacksOfflineRow
import io.github.jeelnadaa.waypoint.ui.world.VoiceRow
import io.github.jeelnadaa.waypoint.ui.world.WorldRow

@Composable
fun SettingsScreen(state: AppUiState, vm: MainViewModel) {
    val t = Wp.tokens
    val s = state.settings
    var editingTrafficKey by remember { mutableStateOf(false) }
    val chevron: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { Icon(WpIcons.Chevron, null, tint = t.onSurfaceDim) }
    Column(Modifier.fillMaxSize().background(t.surface).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        WpTopBar(stringResource(R.string.settings), onBack = { vm.open(Screen.Map) })
        when (val u = state.update) {
            is UpdateUi.Available -> WpBanner(WpIcons.Download, stringResource(R.string.update_ready, u.update.info.versionName), u.update.info.notes.ifBlank { null }, stringResource(R.string.install), vm::downloadUpdate, Modifier.padding(horizontal = 20.dp))
            is UpdateUi.Downloading -> WpBanner(WpIcons.Download, stringResource(R.string.update_ready, u.update.info.versionName), stringResource(R.string.downloading, (u.progress * 100).toInt()), null, {}, Modifier.padding(horizontal = 20.dp))
            is UpdateUi.Ready -> WpBanner(WpIcons.Download, stringResource(R.string.update_ready, u.update.info.versionName), stringResource(R.string.update_sub), stringResource(R.string.install), { vm.installUpdate() }, Modifier.padding(horizontal = 20.dp))
            is UpdateUi.Failed -> WpBanner(WpIcons.Download, stringResource(R.string.update_failed, u.message), null, stringResource(R.string.retry), { vm.checkForUpdate() }, Modifier.padding(horizontal = 20.dp))
            else -> Unit
        }
        DataUpdatesBanner(state.dataUpdates, vm::updateDataFromBanner, Modifier.padding(horizontal = 20.dp, vertical = if (state.update == UpdateUi.Idle || state.update == UpdateUi.UpToDate) 0.dp else 8.dp))

        WpSectionHeader(stringResource(R.string.section_world))
        WorldRow(state, vm)
        WpListRow(stringResource(R.string.all_worlds), subtitle = state.theme?.manifest?.name, trailing = chevron, onClick = { vm.open(Screen.WorldPicker(firstRun = false)) })
        WpSectionHeader(stringResource(R.string.voice))
        VoiceRow(state, vm)
        WpListRow(stringResource(R.string.all_voices), subtitle = stringResource(R.string.all_voices_sub), trailing = chevron, onClick = { vm.open(Screen.Voices) })
        PacksOfflineRow(state, vm)
        MapLayers(state, vm)

        WpSectionHeader(stringResource(R.string.section_maps))
        WpListRow(stringResource(R.string.offline_maps), subtitle = stringResource(R.string.offline_maps_sub), trailing = chevron, onClick = { vm.open(Screen.Offline) })

        WpSectionHeader(stringResource(R.string.section_navigation))
        WpListRow(stringResource(R.string.recalibrate), subtitle = stringResource(R.string.recalibrate_sub), trailing = chevron, onClick = vm::recalibrate)
        WpListRow(
            stringResource(R.string.units),
            subtitle = stringResource(if (s?.units == Units.IMPERIAL) R.string.units_imperial else R.string.units_metric),
            trailing = chevron,
            onClick = { vm.setUnits(if (s?.units == Units.IMPERIAL) Units.METRIC else Units.IMPERIAL) },
        )
        val learned = remember(s?.ownPace) { io.github.jeelnadaa.waypoint.core.nav.OwnPace(s?.ownPace.orEmpty()).hours }
        WpListRow(
            stringResource(R.string.own_pace),
            subtitle = if (learned == 0.0) stringResource(R.string.own_pace_none) else stringResource(R.string.own_pace_sub, Format.duration(learned * 3600)),
            trailing = if (learned == 0.0) null else ({ Text(stringResource(R.string.own_pace_forget), style = WpType.label, color = Wp.tokens.accent) }),
            onClick = if (learned == 0.0) null else vm::forgetOwnPace,
        )
        val hasTrafficKey = !vm.effectiveTrafficKey(s).isNullOrBlank()
        WpListRow(
            stringResource(R.string.traffic_key_title),
            subtitle = stringResource(if (hasTrafficKey) R.string.traffic_key_set else R.string.traffic_key_none),
            trailing = chevron,
            onClick = { editingTrafficKey = true },
        )

        WpSwitchRow(stringResource(R.string.floating_trip), s?.floatingTrip ?: true, vm::setFloatingTrip, description = stringResource(R.string.floating_trip_sub))

        WpSectionHeader(stringResource(R.string.section_game))
        WpSwitchRow(stringResource(R.string.fog_on_map), s?.fogOnMap ?: false, vm::setFogOnMap, description = stringResource(R.string.fog_on_map_sub))

        WpSectionHeader(stringResource(R.string.section_app))
        WpSwitchRow(stringResource(R.string.auto_download_updates), s?.autoDownloadUpdates ?: true, vm::setAutoUpdates, description = stringResource(if (state.selfUpdate) R.string.auto_updates_sub else R.string.auto_updates_sub_play))
        if (state.selfUpdate) WpListRow(
            stringResource(R.string.check_updates),
            subtitle = when (state.update) {
                UpdateUi.UpToDate -> stringResource(R.string.up_to_date)
                else -> stringResource(R.string.version, BuildConfig.VERSION_NAME)
            },
            trailing = chevron,
            onClick = { vm.checkForUpdate() },
        )
        WpSectionHeader(stringResource(R.string.credits))
        Text(stringResource(R.string.credits_body), style = WpType.small, color = t.onSurfaceDim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        Text(stringResource(R.string.version, BuildConfig.VERSION_NAME), style = WpType.mono(), color = t.onSurfaceDim, modifier = Modifier.padding(20.dp))
    }
    if (editingTrafficKey) {
        var keyDraft by remember(s?.trafficApiKey) { mutableStateOf(s?.trafficApiKey.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingTrafficKey = false },
            containerColor = t.surface,
            title = { Text(stringResource(R.string.traffic_key_title), style = WpType.display(22.sp, bold = true), color = t.onSurface) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.traffic_key_hint), style = WpType.small, color = t.onSurfaceDim)
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text(stringResource(R.string.traffic_key_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setTrafficApiKey(keyDraft)
                    editingTrafficKey = false
                }) { Text(stringResource(R.string.done), color = t.accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    vm.setTrafficApiKey("")
                    editingTrafficKey = false
                }) { Text(stringResource(R.string.traffic_clear), color = t.onSurfaceDim) }
            },
        )
    }
}
