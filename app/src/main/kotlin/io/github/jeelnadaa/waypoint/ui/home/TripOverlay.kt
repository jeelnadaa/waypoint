package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpBanner
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpSecondaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.LaneDirection
import io.github.jeelnadaa.waypoint.core.model.LaneInfo
import io.github.jeelnadaa.waypoint.core.map.RouteLines
import io.github.jeelnadaa.waypoint.core.model.Maneuver
import io.github.jeelnadaa.waypoint.core.model.Route
import io.github.jeelnadaa.waypoint.core.model.delayAhead
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.navigation.NavState
import io.github.jeelnadaa.waypoint.core.nav.UpcomingManeuver
import io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives
import io.github.jeelnadaa.waypoint.core.voice.Utterance
import io.github.jeelnadaa.waypoint.feature.game.HeatMeter
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/** Turn-by-turn trip (SPEC.md Phase 2): next turn, the one after, voice subtitles, time left, HUD mode. */
@Composable
fun TripOverlay(state: AppUiState, player: PlayerState?, mode: MapMode.Trip, vm: MainViewModel) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    val units = state.settings?.units ?: Units.METRIC
    when {
        state.nav?.guidance?.arrived == true -> ArrivalOverlay(state, mode, units, vm)
        mode.hud -> HudOverlay(state, player, units, vm)
        else -> StandardTrip(state, player, mode, units, vm)
    }
}

/** "Objective complete": themed arrival with XP, rank progress, trip stats and unlocked achievements. */
@Composable
private fun ArrivalOverlay(state: AppUiState, mode: MapMode.Trip, units: Units, vm: MainViewModel) {
    val t = Wp.tokens
    val result = state.nav?.result
    val destination = mode.stops.lastOrNull()?.place
    Box(Modifier.fillMaxSize().background(t.surface.copy(alpha = 0.55f))) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(wpShape(t.radius)).background(t.surface)
                .border(BorderStroke(t.borderWidth, t.border), wpShape(t.radius))
                .windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(WpIcons.Flag, null, tint = t.accent, modifier = Modifier.size(44.dp))
                Text(Wp.lex("arrived", 1).uppercase(), style = WpType.display(32.sp, bold = true).copy(letterSpacing = 1.sp), color = t.accent)
                destination?.name?.let { Text(it, style = WpType.title, color = t.onSurface) }
            }
            state.subtitle?.let { Subtitle(it) }
            if (result != null) {
                Text(stringResource(R.string.xp_earned, result.xp.toInt()), style = WpType.display(28.sp, bold = true), color = t.accent)
                if (result.levelAfter > result.levelBefore) Text(stringResource(R.string.level_up, result.levelAfter), style = WpType.title, color = t.onSurface)
                io.github.jeelnadaa.waypoint.ui.game.RankCard(result.progress)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    // This trip only (lifetime totals are on the World map screen).
                    io.github.jeelnadaa.waypoint.ui.game.StatTile(stringResource(R.string.stat_distance), Format.distance(result.trip.meters, units), Modifier.weight(1f))
                    io.github.jeelnadaa.waypoint.ui.game.StatTile(stringResource(R.string.stat_time), Format.duration(result.trip.seconds.toDouble()), Modifier.weight(1f))
                    io.github.jeelnadaa.waypoint.ui.game.StatTile(stringResource(R.string.stat_new_ground), Format.distance(result.trip.newGroundMeters, units), Modifier.weight(1f))
                }
                result.unlocked.forEach { io.github.jeelnadaa.waypoint.ui.game.AchievementRow(it, unlocked = true) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (destination != null) {
                    WpSecondaryButton(stringResource(R.string.save_place), {
                        vm.savePlace(destination, destination.name, io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind.CUSTOM)
                    }, modifier = Modifier.weight(1f), icon = WpIcons.Save)
                }
                io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton(stringResource(R.string.done), vm::endTrip, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Multi-stop trips: the stops as an objective checklist (SPEC.md Phase 2b missions). */
@Composable
private fun MissionChecklist(stops: List<io.github.jeelnadaa.waypoint.ui.PlanStop>, done: Int, onClick: () -> Unit) {
    val t = Wp.tokens
    val targets = stops.drop(1)
    if (targets.size < 2) return
    Column(
        Modifier.fillMaxWidth().clip(wpShape(t.radiusSmall)).background(t.surface).border(BorderStroke(1.dp, t.line), wpShape(t.radiusSmall))
            .clickable(onClickLabel = stringResource(R.string.change_stops), role = Role.Button, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        targets.forEachIndexed { i, stop ->
            val complete = i < done
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(20.dp).clip(wpShape(4.dp)).background(if (complete) t.accent else t.surface2), contentAlignment = Alignment.Center) {
                    if (complete) Icon(WpIcons.Check, null, tint = t.onAccent, modifier = Modifier.size(14.dp))
                }
                val word = if (i == targets.lastIndex) Wp.lex("destination", 1) else Wp.lex("stop", 1)
                Text("$word · ${stop.place?.name.orEmpty()}", style = WpType.label, color = if (complete) t.onSurfaceDim else t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun StandardTrip(state: AppUiState, player: PlayerState?, mode: MapMode.Trip, units: Units, vm: MainViewModel) {
    val t = Wp.tokens
    val nav = state.nav
    val g = nav?.guidance
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                nav?.rerouting == true -> Banner(WpIcons.Route, Wp.lex("rerouting", 1), null, accent = true)
                g?.arrived == true -> Banner(WpIcons.Flag, Wp.lex("arrived", 1), nav.remainingStops.lastOrNull()?.name, accent = true)
                g?.next != null -> g.next?.let { ManeuverCard(it.maneuver, it.distanceMeters, units, g.then, vm.drivesOnLeft, g.lanes) }
                g != null -> nav.lastStretch()?.let { ManeuverCard(it.maneuver, it.distanceMeters, units, null, vm.drivesOnLeft, g.lanes) }
            }
            // A clearly quicker way gets a banner; every other way is listed below and on the map.
            val better = nav?.alternativeDeltas?.withIndex()?.minByOrNull { it.value }?.takeIf { it.value <= RouteLines.WORTH_SWITCHING_S }
            if (better != null && !nav.rerouting) {
                WpBanner(
                    icon = WpIcons.Route,
                    title = stringResource(R.string.route_switch_banner, RouteAlternatives.deltaLabel(better.value)),
                    subtitle = nav.alternatives.getOrNull(better.index)?.viaStreets?.firstOrNull()?.let { stringResource(R.string.route_via, it) },
                    action = stringResource(R.string.route_switch_action),
                    onAction = { vm.selectRoute(better.index + 1) },
                )
            }
            nav?.rerouteError?.let { Text(stringResource(R.string.reroute_failed, it), style = WpType.small, color = t.accent) }
            MissionChecklist(mode.stops, nav?.stopsDone ?: 0) { vm.showStops(true) }
            state.subtitle?.let { Subtitle(it) }
        }
        Column(Modifier.align(Alignment.CenterStart).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            g?.speedLimitKmh?.let { limit -> SpeedLimitSign(limit, units, g.isSpeeding) }
            SpeedTile(player?.fix?.speedMps ?: 0.0, units, g?.isSpeeding == true)
            val heat = nav?.heatLevel ?: 0
            if (heat > 0) HeatMeterBar(heat)
        }
        Column(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if ((nav?.remainingStops?.size ?: 1) - 1 < io.github.jeelnadaa.waypoint.core.nav.ValhallaClient.MAX_STOPS) {
                WpIconButton(
                    WpIcons.Plus,
                    stringResource(R.string.add_stop, Wp.lex("stop", 1)),
                    { vm.open(io.github.jeelnadaa.waypoint.ui.Screen.Search(io.github.jeelnadaa.waypoint.ui.SearchTarget.STOP)) },
                )
            }
            WpIconButton(if (state.muted) WpIcons.VolumeOff else WpIcons.Volume, stringResource(if (state.muted) R.string.unmute_voice else R.string.mute_voice), vm::toggleMute)
            WpIconButton(WpIcons.Layers, stringResource(R.string.map_and_voice), { vm.showQuick(true) }, caption = stringResource(R.string.world))
            WpIconButton(WpIcons.Compass, stringResource(R.string.driving_hud), vm::toggleHud)
            if (state.follow != io.github.jeelnadaa.waypoint.core.map.FollowMode.HEADING_UP) {
                // Shown only after the map was moved by hand.
                WpIconButton(WpIcons.Locate, stringResource(R.string.center_on_me), vm::recenterTrip, tint = Wp.tokens.accent)
            }
        }
        WpSheet(Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp, vertical = 4.dp)) {
                val hasNextStop = (nav?.remainingStops?.size ?: 0) > 1
                val overallSeconds = g?.secondsRemaining ?: nav?.route?.durationSeconds ?: 0.0
                val overallMeters = g?.distanceRemaining ?: nav?.route?.distanceMeters ?: 0.0
                val nextSeconds = if (hasNextStop) g?.nextStopSecondsRemaining ?: nav?.route?.legs?.firstOrNull()?.durationSeconds ?: overallSeconds else overallSeconds
                val nextMeters = if (hasNextStop) g?.nextStopDistanceRemaining ?: nav?.route?.legs?.firstOrNull()?.distanceMeters ?: overallMeters else overallMeters
                val nowMs = rememberNow()
                val timeFmt = DateFormat.getTimeInstance(DateFormat.SHORT)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.weight(1f).clickable(onClickLabel = stringResource(R.string.change_stops), role = Role.Button) { vm.showStops(true) },
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val arriveNext = timeFmt.format(Date(nowMs + (nextSeconds * 1000).toLong()))
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(Format.duration(nextSeconds), style = WpType.display(32.sp, bold = true), color = t.accent)
                            Text("${Format.distance(nextMeters, units)} · $arriveNext", style = WpType.label, color = t.onSurfaceDim)
                        }
                        val target = nav?.remainingStops?.firstOrNull()
                        val word = if (hasNextStop) Wp.lex("stop", 1) else Wp.lex("destination", 1)
                        Text("${word.uppercase()} · ${target?.name.orEmpty()}", style = WpType.overline.copy(fontSize = 13.sp), color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (hasNextStop) {
                            val arriveFinal = timeFmt.format(Date(nowMs + (overallSeconds * 1000).toLong()))
                            val finalName = nav?.remainingStops?.lastOrNull()?.name.orEmpty()
                            Text(
                                stringResource(
                                    R.string.route_overall_summary,
                                    Format.duration(overallSeconds),
                                    Format.distance(overallMeters, units),
                                    arriveFinal,
                                    finalName.ifBlank { Wp.lex("destination", 1) },
                                ),
                                style = WpType.small,
                                color = t.onSurfaceDim,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    WpIconButton(WpIcons.Close, stringResource(R.string.end_trip), vm::endTrip, size = 56.dp)
                }
                val jam = nav?.route?.delayAhead(g?.progress?.segmentIndex ?: 0) ?: 0.0
                if (jam >= 60) Text(stringResource(R.string.traffic_ahead, Format.duration(jam)), style = WpType.label, color = trafficColor(slow = true))
                val total = nav?.route?.distanceMeters ?: 0.0
                val done = if (g != null && total > 0) (1 - g.distanceRemaining / total).toFloat().coerceIn(0f, 1f) else 0f
                Box(Modifier.padding(vertical = 12.dp).fillMaxWidth().height(6.dp).clip(wpShape(3.dp)).background(t.line)) {
                    Box(Modifier.fillMaxWidth(done).height(6.dp).background(t.accent))
                }
                nav?.alternatives?.forEachIndexed { i, alt ->
                    val delta = nav.alternativeDeltas.getOrElse(i) { 0.0 }
                    OtherWay(alt, delta, timeFmt.format(Date(nowMs + ((overallSeconds + delta) * 1000).toLong()))) { vm.selectRoute(i + 1) }
                }
            }
        }
    }
}

/** Another way from here, with its live arrival time. One tap takes it. */
@Composable
private fun OtherWay(route: Route, delta: Double, arrive: String, onClick: () -> Unit) {
    val t = Wp.tokens
    val label = stringResource(R.string.take_route)
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(wpShape(t.radiusSmall)).background(t.surface2)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick).heightIn(min = 46.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(WpIcons.Route, null, tint = t.onSurfaceDim, modifier = Modifier.size(18.dp))
        Text(
            route.viaStreets.firstOrNull()?.let { stringResource(R.string.route_via, it) } ?: stringResource(R.string.route_alternative),
            style = WpType.label, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Text(arrive, style = WpType.small, color = t.onSurfaceDim, maxLines = 1)
        Text(RouteAlternatives.deltaLabel(delta), style = WpType.label, color = if (delta <= -30) t.accent else t.onSurface, maxLines = 1)
    }
}

/** Driving HUD: big next turn, the map seen through a circular window, speed and arrival. */
@Composable
private fun HudOverlay(state: AppUiState, player: PlayerState?, units: Units, vm: MainViewModel) {
    val t = Wp.tokens
    val g = state.nav?.guidance
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxSize()) {
        // Dim everything except a circle around the player. The circle sits where the map centres the
        // player: between the top padding (210 dp + status bar) and the bottom padding (330 dp), see HomeScreen.
        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            val center = Offset(size.width / 2, (size.height + (210.dp + statusTop).toPx() - 330.dp.toPx()) / 2)
            val r = size.width * 0.42f
            drawRect(t.surface.copy(alpha = 0.96f))
            drawCircle(Color.Black, radius = r, center = center, blendMode = BlendMode.Clear)
            drawCircle(t.accent, radius = r, center = center, style = Stroke(width = 3.dp.toPx()))
        }
        Column(Modifier.statusBarsPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            g?.next?.let { next ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TurnTile(next.maneuver, 88, vm.drivesOnLeft)
                    Column {
                        Text(Format.distance(next.distanceMeters, units), style = WpType.display(54.sp, bold = true), color = t.onSurface)
                        Text(next.maneuver.streetNames.firstOrNull() ?: next.maneuver.instruction, style = WpType.street, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            state.subtitle?.let { Subtitle(it) }
        }
        Column(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val heat = state.nav?.heatLevel ?: 0
            if (heat > 0 || g?.speedLimitKmh != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    g?.speedLimitKmh?.let { limit -> SpeedLimitSign(limit, units, g.isSpeeding) }
                    if (heat > 0) HeatMeterBar(heat)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val kmh = ((player?.fix?.speedMps ?: 0.0) * if (units == Units.METRIC) 3.6 else 2.23694).roundToInt()
                Stat(kmh.toString(), if (units == Units.METRIC) "km/h" else "mph", Modifier.weight(1f))
                val seconds = g?.secondsRemaining ?: 0.0
                Stat(DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(rememberNow() + (seconds * 1000).toLong())), Format.duration(seconds), Modifier.weight(1f), accent = true)
                Stat(Format.distance(g?.distanceRemaining ?: 0.0, units), Wp.lex("destination", 1), Modifier.weight(1f))
            }
            WpSecondaryButton(stringResource(R.string.full_map), vm::toggleHud, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ManeuverCard(
    m: Maneuver,
    distance: Double,
    units: Units,
    then: Maneuver?,
    leftHand: Boolean,
    lanes: List<LaneInfo> = emptyList(),
) {
    val t = Wp.tokens
    Column(
        Modifier.fillMaxWidth().clip(wpShape(t.radius)).background(t.surface).border(BorderStroke(t.borderWidth, t.border), wpShape(t.radius))
            .padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TurnTile(m, 72, leftHand)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(Format.distance(distance, units), style = WpType.display(44.sp, bold = true), color = t.onSurface)
                Text(m.streetNames.firstOrNull() ?: m.instruction, style = WpType.street, color = t.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (lanes.isNotEmpty()) {
            LaneGuidanceStrip(lanes)
        }
        if (then != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.then), style = WpType.label, color = t.onSurfaceDim)
                Icon(turnIcon(then.type, leftHand), null, tint = t.onSurface, modifier = Modifier.size(18.dp))
                Text(then.streetNames.firstOrNull() ?: then.instruction, style = WpType.label, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LaneGuidanceStrip(lanes: List<LaneInfo>) {
    val t = Wp.tokens
    val cd = stringResource(R.string.lane_guidance_cd)
    Row(
        Modifier.fillMaxWidth().clip(wpShape(t.radiusSmall)).background(t.surface2)
            .padding(horizontal = 10.dp, vertical = 6.dp).semantics { contentDescription = cd },
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lanes.forEach { lane ->
            val tint = if (lane.active) t.accent else t.onSurfaceDim.copy(alpha = 0.45f)
            val icon = when (lane.directions.firstOrNull()) {
                LaneDirection.LEFT, LaneDirection.SHARP_LEFT, LaneDirection.SLIGHT_LEFT, LaneDirection.MERGE_LEFT -> WpIcons.TurnLeft
                LaneDirection.RIGHT, LaneDirection.SHARP_RIGHT, LaneDirection.SLIGHT_RIGHT, LaneDirection.MERGE_RIGHT -> WpIcons.TurnRight
                else -> WpIcons.Straight
            }
            Box(
                Modifier.size(30.dp).clip(wpShape(4.dp))
                    .border(BorderStroke(if (lane.active) 2.dp else 1.dp, if (lane.active) t.accent else t.line), wpShape(4.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SpeedLimitSign(limitKmh: Double, units: Units, speeding: Boolean) {
    val t = Wp.tokens
    val display = if (units == Units.IMPERIAL) (limitKmh * 0.621371).roundToInt() else limitKmh.roundToInt()
    val cd = stringResource(R.string.speed_limit_cd, display)
    Box(
        Modifier.size(56.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (speeding) Color(0xFFD93025) else Color(0xFFF6F6F6))
            .border(BorderStroke(4.dp, if (speeding) Color.White else Color(0xFFD93025)), androidx.compose.foundation.shape.CircleShape)
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            display.toString(),
            style = WpType.display(20.sp, bold = true),
            color = if (speeding) Color.White else Color(0xFF111111),
            maxLines = 1,
        )
    }
}

/** Your speed, always in view; it turns red above the limit. */
@Composable
private fun SpeedTile(mps: Double, units: Units, speeding: Boolean) {
    val t = Wp.tokens
    val value = (mps * if (units == Units.METRIC) 3.6 else 2.23694).roundToInt()
    val unit = if (units == Units.METRIC) "km/h" else "mph"
    val cd = stringResource(R.string.speed_cd, value, unit)
    Column(
        Modifier.size(56.dp).clip(wpShape(t.radiusSmall)).background(if (speeding) Color(0xFFD93025) else t.surface)
            .border(BorderStroke(t.borderWidth, t.border), wpShape(t.radiusSmall)).clearAndSetSemantics { contentDescription = cd },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Text(value.toString(), style = WpType.display(22.sp, bold = true), color = if (speeding) Color.White else t.onSurface, maxLines = 1)
        Text(unit, style = WpType.small.copy(fontSize = 11.sp), color = if (speeding) Color.White else t.onSurfaceDim, maxLines = 1)
    }
}

@Composable
private fun HeatMeterBar(level: Int) {
    val t = Wp.tokens
    Row(
        Modifier.clip(wpShape(t.radiusSmall)).background(t.surface).border(BorderStroke(1.dp, t.border), wpShape(t.radiusSmall))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(stringResource(R.string.heat_label).uppercase(), style = WpType.overline.copy(fontSize = 11.sp), color = if (level >= 3) t.accent else t.onSurfaceDim)
        repeat(HeatMeter.MAX_LEVEL) { idx ->
            val lit = idx < level
            Box(Modifier.size(width = 10.dp, height = 14.dp).clip(wpShape(2.dp)).background(if (lit) t.accent else t.line))
        }
    }
}

/** No turn left before the next stop: then the stop itself is what comes next. */
private fun NavState.lastStretch(): UpcomingManeuver? {
    val g = guidance ?: return null
    val stop = remainingStops.firstOrNull() ?: return null
    return UpcomingManeuver(Maneuver(type = 4, instruction = "", streetNames = listOf(stop.name).filter { it.isNotBlank() }, lengthMeters = 0.0, timeSeconds = 0.0, beginShapeIndex = 0), g.nextStopDistanceRemaining)
}

/** The trip in a small window over another app: the next turn, and when it ends. Nothing to press. */
@Composable
fun FloatingTrip(state: AppUiState, vm: MainViewModel) {
    val t = Wp.tokens
    val units = state.settings?.units ?: Units.METRIC
    val g = state.nav?.guidance
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Row(Modifier.fillMaxWidth().background(t.surface).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val next = g?.next ?: state.nav?.lastStretch()
            when {
                g?.arrived == true -> Text(Wp.lex("arrived", 1), style = WpType.title, color = t.accent, maxLines = 2)
                state.nav?.rerouting == true || next == null -> Text(Wp.lex(if (next == null) "start_navigation" else "rerouting", 1), style = WpType.title, color = t.onSurface, maxLines = 2)
                else -> {
                    TurnTile(next.maneuver, 44, vm.drivesOnLeft)
                    Column(Modifier.weight(1f)) {
                        Text(Format.distance(next.distanceMeters, units), style = WpType.display(24.sp, bold = true), color = t.onSurface, maxLines = 1)
                        Text(next.maneuver.streetNames.firstOrNull() ?: next.maneuver.instruction.ifBlank { Wp.lex("destination", 1) }, style = WpType.small, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (g != null && !g.arrived) {
            val at = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(rememberNow() + (g.secondsRemaining * 1000).toLong()))
            Text(
                "${Format.duration(g.secondsRemaining)} · $at", style = WpType.label, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().background(t.surface).padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun TurnTile(m: Maneuver, sizeDp: Int, leftHand: Boolean) {
    val t = Wp.tokens
    Box(Modifier.size(sizeDp.dp).clip(wpShape(t.radiusSmall)).background(t.accent), contentAlignment = Alignment.Center) {
        val iconDp = sizeDp * 0.62f
        Icon(turnIcon(m.type, leftHand), null, tint = t.onAccent, modifier = Modifier.size(iconDp.dp))
        val exit = m.roundaboutExit
        if (exit != null && m.type == 26) {
            // Sits inside the circle of the icon, whose centre is a little above the middle.
            Text(exit.toString(), style = WpType.label.copy(fontSize = (sizeDp * 0.19f).sp), color = t.onAccent, modifier = Modifier.offset(y = -(iconDp * 2 / 24).dp))
        }
    }
}

/** The arrow for a Valhalla maneuver type. */
internal fun turnIcon(type: Int, leftHand: Boolean): ImageVector = when (type) {
    4, 5, 6 -> WpIcons.Flag
    9 -> WpIcons.SlightRight
    10 -> WpIcons.TurnRight
    11 -> WpIcons.SharpRight
    12 -> WpIcons.UTurnRight
    13 -> WpIcons.UTurnLeft
    14 -> WpIcons.SharpLeft
    15 -> WpIcons.TurnLeft
    16 -> WpIcons.SlightLeft
    18, 20, 23 -> WpIcons.KeepRight
    19, 21, 24 -> WpIcons.KeepLeft
    25, 37, 38 -> WpIcons.Merge
    26, 27 -> if (leftHand) WpIcons.RoundaboutLeftHand else WpIcons.Roundabout
    28, 29 -> WpIcons.Ferry
    else -> WpIcons.Straight
}

@Composable
private fun Subtitle(u: Utterance) {
    val t = Wp.tokens
    Row(
        Modifier.fillMaxWidth().clip(wpShape(t.radiusSmall)).background(t.surface).border(BorderStroke(1.dp, t.border), wpShape(t.radiusSmall)).padding(horizontal = 12.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(30.dp).clip(wpShape(4.dp)).background(t.accent), contentAlignment = Alignment.Center) {
            Text(u.speaker.take(1), style = WpType.display(13.sp, bold = true), color = t.onAccent)
        }
        Column {
            Text(u.speaker.uppercase(), style = WpType.overline, color = t.onSurfaceDim)
            Text(u.text, style = WpType.body.copy(fontSize = 15.sp), color = t.onSurface)
        }
    }
}

@Composable
private fun Banner(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String?, accent: Boolean) {
    val t = Wp.tokens
    Row(
        Modifier.fillMaxWidth().clip(wpShape(t.radius)).background(if (accent) t.accent else t.surface).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, tint = if (accent) t.onAccent else t.onSurface, modifier = Modifier.size(36.dp))
        Column {
            Text(title, style = WpType.display(24.sp, bold = true), color = if (accent) t.onAccent else t.onSurface)
            if (!subtitle.isNullOrBlank()) Text(subtitle, style = WpType.body, color = if (accent) t.onAccent else t.onSurfaceDim)
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    val t = Wp.tokens
    Column(
        modifier.clip(wpShape(t.radiusSmall)).background(t.surface).border(BorderStroke(1.dp, t.line), wpShape(t.radiusSmall)).padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Shrinks to fit: "12:02 AM" and long distances must never be cut off.
        BasicText(
            value,
            style = WpType.display(26.sp, bold = true).copy(color = if (accent) t.accent else t.onSurface),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 26.sp),
        )
        Text(label, style = WpType.small, color = t.onSurfaceDim, maxLines = 1)
    }
}
