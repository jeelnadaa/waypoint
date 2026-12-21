package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSecondaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSegmented
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.SearchTarget
import java.text.DateFormat
import java.util.Date

@Composable
fun PlannerOverlay(state: AppUiState, mode: MapMode.Planning, vm: MainViewModel) {
    val t = Wp.tokens
    val units = state.settings?.units ?: Units.METRIC
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .statusBarsPadding()
                .padding(12.dp)
                .fillMaxWidth()
                .clip(wpShape(t.radius))
                .background(t.surface)
                .border(BorderStroke(t.borderWidth, t.border), wpShape(t.radius))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallIcon(WpIcons.Back, stringResource(R.string.cancel)) { vm.back() }
                Column(Modifier.weight(1f).heightIn(max = 210.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    mode.stops.forEachIndexed { i, stop ->
                        val isEnd = i == 0 || i == mode.stops.lastIndex
                        val name = stop.place?.name?.ifBlank { stringResource(R.string.dropped_pin) } ?: stringResource(R.string.your_position)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(wpShape(t.radiusSmall)).background(t.surface2).padding(start = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StopBadge(i, mode.stops.lastIndex, stop.passThrough)
                            Text(name, style = WpType.label.copy(fontSize = 15.sp), color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(start = 10.dp))
                            if (!isEnd) {
                                if (i > 1) SmallIcon(WpIcons.Back, stringResource(R.string.move_up), rotate = 90f) { vm.moveStop(i, -1) }
                                if (i < mode.stops.lastIndex - 1) SmallIcon(WpIcons.Back, stringResource(R.string.move_down), rotate = -90f) { vm.moveStop(i, 1) }
                                SmallIcon(WpIcons.Route, stringResource(R.string.pass_through), tint = if (stop.passThrough) t.accent else t.onSurfaceDim) { vm.togglePassThrough(i) }
                                SmallIcon(WpIcons.Close, stringResource(R.string.remove_stop, Wp.lex("stop", 1))) { vm.removeStop(i) }
                            }
                        }
                    }
                }
                SmallIcon(WpIcons.Swap, stringResource(R.string.swap)) { vm.swapEnds() }
            }
            if (mode.intermediate.size < ValhallaClient.MAX_STOPS) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(wpShape(t.radiusSmall)).clickable(role = Role.Button) { vm.open(Screen.Search(SearchTarget.STOP)) }.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(WpIcons.Plus, null, tint = t.accent, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.add_stop, Wp.lex("stop", 1)), style = WpType.label, color = t.accent)
                }
            }
            WpSegmented(
                options = TravelMode.entries,
                selected = mode.mode,
                label = { stringResource(when (it) { TravelMode.DRIVE -> R.string.mode_drive; TravelMode.WALK -> R.string.mode_walk; TravelMode.BIKE -> R.string.mode_bike }) },
                icon = { when (it) { TravelMode.DRIVE -> WpIcons.Car; TravelMode.WALK -> WpIcons.Walk; TravelMode.BIKE -> WpIcons.Bike } },
                onSelect = vm::setTravelMode,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        WpSheet(Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    mode.loading -> Row(Modifier.fillMaxWidth().heightIn(min = 72.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = t.accent, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
                        Text(stringResource(R.string.routing), style = WpType.body, color = t.onSurfaceDim)
                    }
                    mode.error != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (mode.error == MainViewModel.WAITING_FOR_GPS) stringResource(R.string.waiting_for_gps) else stringResource(R.string.route_error, mode.error),
                            style = WpType.body, color = t.onSurface,
                        )
                        WpSecondaryButton(stringResource(R.string.retry), vm::recalculate)
                    }
                    else -> {
                        val fastest = mode.routes.minByOrNull { it.durationSeconds }
                        mode.routes.forEachIndexed { i, r ->
                            val badge = if (r === fastest || (fastest != null && r.durationSeconds <= fastest.durationSeconds + 30)) {
                                stringResource(R.string.route_fastest)
                            } else if (fastest != null) {
                                io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives.deltaLabel(r, fastest)
                            } else {
                                stringResource(R.string.route_alternative)
                            }
                            RouteOption(r, badge, i == mode.selected, units, mode.intermediate.isNotEmpty()) { vm.selectRoute(i) }
                        }
                    }
                }
                WpPrimaryButton(
                    Wp.lex("start_navigation", 1),
                    onClick = vm::startTrip,
                    enabled = mode.routes.isNotEmpty() && !mode.loading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun RouteOption(route: Route, badge: String, selected: Boolean, units: Units, hasStops: Boolean, onClick: () -> Unit) {
    val t = Wp.tokens
    Column(
        Modifier
            .fillMaxWidth()
            .clip(wpShape(t.radiusSmall))
            .background(if (selected) t.surface2 else t.surface)
            .border(BorderStroke(1.dp, if (selected) t.accent else t.line), wpShape(t.radiusSmall))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val arrive = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + (route.durationSeconds * 1000).toLong()))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(Format.duration(route.durationSeconds), style = WpType.display(28.sp, bold = true), color = if (selected) t.accent else t.onSurface)
            Text("${Format.distance(route.distanceMeters, units)} · ${stringResource(R.string.route_arrive, arrive)}", style = WpType.label, color = t.onSurfaceDim)
        }
        val via = route.viaStreets.takeIf { it.isNotEmpty() }?.joinToString(", ")
        Text(
            listOfNotNull(via?.let { stringResource(R.string.route_via, it) }, badge).joinToString(" · "),
            style = WpType.small, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (hasStops && selected) {
            route.legs.forEachIndexed { li, leg ->
                Text(stringResource(R.string.leg_summary, li + 1, Format.duration(leg.durationSeconds), Format.distance(leg.distanceMeters, units)), style = WpType.small, color = t.onSurfaceDim)
            }
        }
    }
}

@Composable
private fun StopBadge(index: Int, last: Int, passThrough: Boolean) {
    val t = Wp.tokens
    Box(
        Modifier.size(22.dp).clip(CircleShape).background(when { index == 0 -> t.surface; passThrough -> t.line; else -> t.accent })
            .border(BorderStroke(2.dp, if (index == 0) t.onSurfaceDim else t.accent), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            index == last -> Icon(WpIcons.Flag, null, tint = t.onAccent, modifier = Modifier.size(13.dp))
            index > 0 -> Text(index.toString(), style = WpType.overline.copy(fontSize = 11.sp, letterSpacing = 0.sp), color = if (passThrough) t.onSurface else t.onAccent)
        }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector, description: String, rotate: Float = 0f, tint: androidx.compose.ui.graphics.Color = Wp.tokens.onSurfaceDim, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp).rotate(rotate))
    }
}
