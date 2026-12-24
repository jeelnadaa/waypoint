package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpBanner
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.fabShape
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.location.PositionProblem
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.DataUpdatesBanner
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.SearchTarget
import io.github.jeelnadaa.waypoint.ui.UpdateUi

@Composable
fun BrowseOverlay(state: AppUiState, player: PlayerState?, vm: MainViewModel, onRequestLocation: () -> Unit) {
    val t = Wp.tokens
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(horizontal = 12.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clip(wpShape(if (t.pillOrSquare) 27.dp else t.radius))
                        .background(t.surface)
                        .border(BorderStroke(t.borderWidth, t.border), wpShape(if (t.pillOrSquare) 27.dp else t.radius))
                        .clickable(role = Role.Button) { vm.open(Screen.Search(SearchTarget.DESTINATION)) }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(WpIcons.Search, null, tint = t.onSurfaceDim, modifier = Modifier.size(20.dp))
                    Text(Wp.lex("search_hint"), style = WpType.body, color = t.onSurfaceDim, maxLines = 1)
                }
                WpIconButton(WpIcons.Settings, stringResource(R.string.settings), { vm.open(Screen.Settings) }, size = 54.dp)
            }
            if (!state.locationGranted) {
                WpBanner(WpIcons.Locate, stringResource(R.string.location_off_title), stringResource(R.string.location_off_body), stringResource(R.string.allow), onRequestLocation)
            } else if (state.positionProblem == PositionProblem.SwitchedOff) {
                WpBanner(WpIcons.Locate, stringResource(R.string.location_off_title), stringResource(R.string.location_switch_body), stringResource(R.string.turn_on), onRequestLocation)
            } else if (state.positionProblem == PositionProblem.Approximate) {
                WpBanner(WpIcons.Locate, stringResource(R.string.location_rough_title), stringResource(R.string.location_rough_body), stringResource(R.string.allow), onRequestLocation)
            } else if (state.positionProblem is PositionProblem.NoHelp && state.settings?.gpsAlone == false) {
                WpBanner(
                    WpIcons.Locate, stringResource(R.string.location_help_title), stringResource(R.string.location_help_body), stringResource(R.string.turn_on), onRequestLocation,
                    onDismiss = stringResource(R.string.no_thanks) to vm::keepGpsAlone,
                )
            } else if (player?.heading?.needsCalibration == true) {
                WpBanner(WpIcons.Compass, stringResource(R.string.calibrate_compass), null, stringResource(R.string.recalibrate_action), vm::recalibrate)
            }
            if (!state.online) {
                WpBanner(WpIcons.Wifi, stringResource(R.string.offline_title), stringResource(R.string.offline_body), null, {})
            }
            state.openTrip?.let { trip ->
                WpBanner(
                    WpIcons.Route, stringResource(R.string.resume_trip, trip.stops.last().name.ifBlank { stringResource(R.string.dropped_pin) }), stringResource(R.string.resume_trip_sub),
                    stringResource(R.string.resume_action), vm::resumeTrip, onDismiss = stringResource(R.string.cancel) to vm::forgetTrip,
                )
            }
            val update = state.update
            if (update is UpdateUi.Ready) {
                WpBanner(WpIcons.Download, stringResource(R.string.update_ready, update.update.info.versionName), stringResource(R.string.update_sub), stringResource(R.string.install), { vm.installUpdate() })
            }
            val data = state.dataUpdates.maps
            if (state.online && data.key != state.settings?.updatesLater) DataUpdatesBanner(data, vm::updateDataFromBanner, onDismiss = vm::updateDataLater)
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            Column(Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WpIconButton(if (state.muted) WpIcons.VolumeOff else WpIcons.Layers, stringResource(if (state.muted) R.string.map_and_voice_muted else R.string.map_and_voice), { vm.showQuick(true) }, size = 62.dp, caption = stringResource(if (state.muted) R.string.muted_short else R.string.world))
                WpIconButton(
                    icon = if (state.follow == FollowMode.HEADING_UP) WpIcons.Compass else WpIcons.Locate,
                    contentDescription = stringResource(if (state.follow == FollowMode.FOLLOW) R.string.heading_up else R.string.center_on_me),
                    onClick = vm::cycleFollow,
                    tint = if (state.follow == FollowMode.NONE) t.onSurface else t.accent,
                )
            }
            WpSheet {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.Bottom) {
                    Text(Wp.lex("saved_places"), style = WpType.display(24.sp, bold = true), color = t.onSurface, modifier = Modifier.weight(1f))
                    Text(
                        stringResource(R.string.see_all), style = WpType.label, color = t.accent,
                        modifier = Modifier.clip(wpShape(t.radiusSmall)).clickable(role = Role.Button) { vm.open(Screen.Saved) }.padding(8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (state.saved.isEmpty()) {
                    Text(stringResource(R.string.no_saved_yet), style = WpType.small, color = t.onSurfaceDim, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        state.saved.forEach { s -> SavedCard(s, player, state.settings?.units ?: Units.METRIC, onGo = { vm.planTo(vm.placeOf(s)) }) { vm.selectSaved(s) } }
                    }
                }
                Spacer(Modifier.height(10.dp))
                BottomTabs(vm)
            }
        }
    }
}

@Composable
private fun SavedCard(saved: SavedPlace, player: PlayerState?, units: Units, onGo: () -> Unit, onClick: () -> Unit) {
    val t = Wp.tokens
    Column(
        Modifier
            .width(132.dp)
            .clip(wpShape(t.radiusSmall))
            .background(t.surface2)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val name = displayName(saved)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            WpIconTile(iconFor(saved.kind), size = 36.dp)
            WpIconButton(WpIcons.Route, stringResource(R.string.directions_to, name), onGo, size = 48.dp, tint = t.accent)
        }
        Text(name, style = WpType.title.copy(fontSize = 15.sp), color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val here = player?.fix?.point
        Text(
            if (here != null) Format.distance(Geo.distance(here, saved.point), units) else saved.address.ifBlank { " " },
            style = WpType.small, color = t.onSurfaceDim, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Home and work use the world's word ("HQ", "Homestead"); custom places keep the owner's own name. */
@Composable
fun displayName(saved: SavedPlace): String = when (saved.kind) {
    SavedPlaceKind.HOME -> Wp.lex("home", 1)
    SavedPlaceKind.WORK -> Wp.lex("work", 1)
    SavedPlaceKind.PARKED -> stringResource(R.string.parked_car)
    SavedPlaceKind.CUSTOM -> saved.name
}

fun iconFor(kind: SavedPlaceKind): ImageVector = when (kind) {
    SavedPlaceKind.HOME -> WpIcons.Home
    SavedPlaceKind.WORK -> WpIcons.Work
    SavedPlaceKind.PARKED -> WpIcons.Car
    SavedPlaceKind.CUSTOM -> WpIcons.Pin
}

@Composable
private fun BottomTabs(vm: MainViewModel) {
    val t = Wp.tokens
    Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).heightIn(min = 64.dp)) {
        listOf(
            Triple(WpIcons.Map, stringResource(R.string.tab_map), null),
            Triple(WpIcons.Flag, Wp.lex("saved_places"), Screen.Saved),
            Triple(WpIcons.Star, Wp.lex("xp"), Screen.WorldMap),
        ).forEach { (icon, label, target) ->
            val active = target == null
            Column(
                Modifier.weight(1f).heightIn(min = 56.dp).clickable(role = Role.Tab) { target?.let(vm::open) }.semantics { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(icon, null, tint = if (active) t.accent else t.onSurfaceDim, modifier = Modifier.size(22.dp))
                Text(label, style = WpType.overline.copy(letterSpacing = 0.sp, fontSize = 12.sp), color = if (active) t.accent else t.onSurfaceDim, maxLines = 1)
            }
        }
    }
}
