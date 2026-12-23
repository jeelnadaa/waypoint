package io.github.jeelnadaa.waypoint.ui.world

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.data.MapAppearance
import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpSegmented
import io.github.jeelnadaa.waypoint.core.designsystem.WpSwitchRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.packs.PackEntry
import io.github.jeelnadaa.waypoint.core.packs.PackKind
import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import java.util.Locale

/** Every world: one tap changes the map, the words and, unless another voice was chosen, the voice. Same row on the map and in Settings. */
@Composable
fun WorldRow(state: AppUiState, vm: MainViewModel) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        state.themes.forEach { WorldTile(it, it.id == state.theme?.id, state) { vm.selectWorld(it.id, finish = false) } }
        state.packs.of(PackKind.THEME).filter { p -> !p.installed && state.themes.none { it.id == p.info.id } }.forEach { GetTile(it) { vm.getAndUse(it) } }
    }
}

/** Every voice, and whether guidance is spoken at all. Same rows on the map and in Settings. */
@Composable
fun VoiceRow(state: AppUiState, vm: MainViewModel) {
    val chosen = state.chosenVoice
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        VoiceTile(WpIcons.Globe, stringResource(R.string.voice_of_world), chosen == null) { vm.chooseVoice(null) }
        state.voices.forEach { v -> VoiceTile(WpIcons.Volume, v.manifest.name, chosen == v.id) { vm.chooseVoice(v.id) } }
        state.packs.of(PackKind.VOICE).filter { p -> !p.installed && state.voices.none { it.id == p.info.id } }.forEach { GetTile(it) { vm.getAndUse(it) } }
        VoiceTile(WpIcons.Phone, stringResource(R.string.voice_phone), chosen == Settings.PHONE_VOICE) { vm.chooseVoice(Settings.PHONE_VOICE) }
    }
    WpSwitchRow(stringResource(R.string.voice_guidance), !state.muted, { on -> if (on == state.muted) vm.toggleMute() }, Modifier.padding(top = 6.dp),
        description = if (state.muted) stringResource(R.string.voice_guidance_off) else stringResource(R.string.voice_speaks, state.speakingVoiceName ?: stringResource(R.string.voice_phone)))
}

/** The list of worlds and voices to download could not be read. */
@Composable
fun PacksOfflineRow(state: AppUiState, vm: MainViewModel) {
    if (state.packs.catalogError == null || state.packs.entries.isNotEmpty()) return
    WpListRow(stringResource(R.string.packs_offline), leading = { WpIconTile(WpIcons.Wifi, size = 40.dp) },
        trailing = { Text(stringResource(R.string.retry), style = WpType.label, color = Wp.tokens.accent) }, onClick = vm::refreshPacks)
}

/** Day or night, live traffic and the photo map. Same rows on the map and in Settings. */
@Composable
fun MapLayers(state: AppUiState, vm: MainViewModel) {
    val s = state.settings ?: return
    WpSectionHeader(stringResource(R.string.map_appearance))
    WpSegmented(
        options = MapAppearance.entries, selected = s.mapAppearance,
        label = { stringResource(when (it) { MapAppearance.AUTO -> R.string.auto; MapAppearance.DAY -> R.string.appearance_day; MapAppearance.NIGHT -> R.string.appearance_night }) },
        icon = { when (it) { MapAppearance.AUTO -> null; MapAppearance.DAY -> WpIcons.Sun; MapAppearance.NIGHT -> WpIcons.Moon } },
        onSelect = vm::setMapAppearance, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
    )
    val hasKey = vm.effectiveTrafficKey(s) != null
    WpSwitchRow(stringResource(R.string.traffic_layer), s.trafficEnabled && hasKey, vm::setTrafficEnabled, Modifier.padding(top = 10.dp),
        description = stringResource(if (hasKey) R.string.traffic_layer_sub else R.string.traffic_key_needed))
    if (s.trafficEnabled && hasKey) state.theme?.manifest?.mapFor(state.mapIsNight)?.traffic?.let { TrafficLegend(it) }
    WpSwitchRow(stringResource(R.string.satellite), s.satellite && hasKey, vm::setSatellite,
        description = stringResource(if (hasKey) R.string.satellite_sub else R.string.traffic_key_needed))
}

/** One bar in the world's traffic colours, from free to jammed. */
@Composable
private fun TrafficLegend(tr: io.github.jeelnadaa.waypoint.core.themes.TrafficTokens) {
    val t = Wp.tokens
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        listOf(tr.free to R.string.traffic_clear_label, tr.moderate to R.string.traffic_slow_label, tr.heavy to R.string.traffic_heavy_label, tr.severe to R.string.traffic_jam_label)
            .forEach { (hex, label) ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 6.dp).background(Color(ThemeColor.parse(hex))))
                    Text(stringResource(label), style = WpType.small, color = t.onSurfaceDim)
                }
            }
    }
}

/** The world's own land, water, roads and route, with its name in its own lettering. */
@Composable
private fun WorldTile(pack: ThemePack, on: Boolean, state: AppUiState, onClick: () -> Unit) {
    val t = Wp.tokens
    val map = pack.manifest.mapFor(state.mapIsNight)
    fun c(hex: String) = Color(ThemeColor.parse(hex))
    Column(
        Modifier.width(104.dp).clip(wpShape(t.radiusSmall)).background(t.surface2)
            .border(BorderStroke(if (on) 2.dp else 1.dp, if (on) t.accent else t.line), wpShape(t.radiusSmall))
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(wpShape(4.dp)).background(c(map.land))) {
            Box(Modifier.align(Alignment.TopEnd).size(34.dp, 22.dp).background(c(map.water)))
            Box(Modifier.align(Alignment.BottomStart).size(30.dp, 20.dp).background(c(map.park)))
            Box(Modifier.align(Alignment.Center).fillMaxWidth().padding(vertical = 25.dp).heightIn(min = 6.dp).background(c(map.highway)))
            Box(Modifier.align(Alignment.Center).size(6.dp, 56.dp).background(c(map.route)))
            Box(Modifier.align(Alignment.Center).size(14.dp).clip(CircleShape).background(c(map.playerStroke)).padding(2.5.dp).clip(CircleShape).background(c(map.player)))
        }
        Text(
            pack.manifest.name, modifier = Modifier.heightIn(min = 22.dp).wrapContentHeight(), style = TextStyle(fontFamily = state.tokensByTheme[pack.id]?.display ?: t.display, fontSize = (13 * pack.manifest.displayScale).sp),
            color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A world or voice that is not on the phone yet: one tap downloads it and switches to it. */
@Composable
private fun GetTile(entry: PackEntry, onClick: () -> Unit) {
    val t = Wp.tokens
    val busy = entry.progress
    val what = stringResource(R.string.pack_download, entry.info.name)
    Column(
        Modifier.width(if (entry.info.kind == PackKind.THEME) 104.dp else 92.dp).heightIn(min = if (entry.info.kind == PackKind.THEME) 96.dp else 84.dp)
            .clip(wpShape(t.radiusSmall)).border(BorderStroke(1.dp, t.line), wpShape(t.radiusSmall))
            .clickable(enabled = busy == null, onClickLabel = what, role = Role.Button, onClick = onClick).padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(WpIcons.Download, null, tint = t.accent, modifier = Modifier.size(20.dp))
        Text(entry.info.name, style = WpType.small, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                busy != null -> "${(busy * 100).toInt()}%"
                entry.error != null -> stringResource(R.string.retry)
                else -> stringResource(R.string.size_mb, String.format(Locale.ROOT, "%.1f", entry.info.size / 1_048_576.0))
            },
            style = WpType.small, color = if (entry.error != null) t.accent else t.onSurfaceDim, maxLines = 1,
        )
    }
}

@Composable
private fun VoiceTile(icon: ImageVector, name: String, on: Boolean, onClick: () -> Unit) {
    val t = Wp.tokens
    Column(
        Modifier.width(92.dp).heightIn(min = 84.dp).clip(wpShape(t.radiusSmall)).background(if (on) t.accent else t.surface2)
            .clickable(role = Role.RadioButton, onClick = onClick).semantics { selected = on }.padding(horizontal = 8.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, tint = if (on) t.onAccent else t.accent, modifier = Modifier.size(22.dp))
        Text(name, style = WpType.small, color = if (on) t.onAccent else t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}
