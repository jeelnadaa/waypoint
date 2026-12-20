package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import java.text.DateFormat
import java.util.Date

/** Phase 1 trip: route on the map, heading-up camera, next turn, time and distance left. Voices come in Phase 2. */
@Composable
fun TripOverlay(state: AppUiState, player: PlayerState?, mode: MapMode.Trip, vm: MainViewModel) {
    val t = Wp.tokens
    val units = state.settings?.units ?: Units.METRIC
    val progress = mode.progress
    val next = progress?.let { TripMath.next(mode.route, it) }
    Box(Modifier.fillMaxSize()) {
        if (next != null) {
            Row(
                Modifier
                    .statusBarsPadding()
                    .padding(12.dp)
                    .fillMaxWidth()
                    .clip(wpShape(t.radius))
                    .background(t.surface)
                    .border(BorderStroke(t.borderWidth, t.border), wpShape(t.radius))
                    .padding(14.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(Modifier.size(72.dp).clip(wpShape(t.radiusSmall)).background(t.accent), contentAlignment = Alignment.Center) {
                    val dir = TripMath.direction(next.maneuver.type)
                    val icon = when { dir < 0 -> WpIcons.Back; dir > 0 -> WpIcons.Chevron; else -> WpIcons.Route }
                    Icon(icon, null, tint = t.onAccent, modifier = Modifier.size(42.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(Format.distance(next.distanceMeters, units), style = WpType.display(44.sp, bold = true), color = t.onSurface)
                    Text(
                        next.maneuver.streetNames.firstOrNull() ?: next.maneuver.instruction,
                        style = WpType.street, color = t.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        WpSheet(Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val remainingS = progress?.let { TripMath.remainingSeconds(mode.route, it) } ?: mode.route.durationSeconds
                        val remainingM = progress?.distanceRemaining ?: mode.route.distanceMeters
                        val arrive = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + (remainingS * 1000).toLong()))
                        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(Format.duration(remainingS), style = WpType.display(32.sp, bold = true), color = t.accent)
                            Text("${Format.distance(remainingM, units)} · $arrive", style = WpType.label, color = t.onSurfaceDim)
                        }
                        val destination = mode.stops.last().place?.name.orEmpty()
                        Text(
                            "${Wp.lex("destination", 1).uppercase()} · $destination",
                            style = WpType.overline.copy(fontSize = 13.sp), color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if ((progress?.offRouteDistance ?: 0.0) > OFF_ROUTE_METERS) {
                            Text(stringResource(R.string.off_route), style = WpType.label, color = t.accent)
                        }
                    }
                    WpIconButton(WpIcons.Close, stringResource(R.string.end_trip), vm::endTrip, size = 56.dp)
                }
                val total = mode.route.distanceMeters
                val done = if (progress != null && total > 0) (progress.distanceAlong / total).toFloat().coerceIn(0f, 1f) else 0f
                Box(Modifier.padding(vertical = 12.dp).fillMaxWidth().height(6.dp).clip(wpShape(3.dp)).background(t.line)) {
                    Box(Modifier.fillMaxWidth(done).height(6.dp).background(t.accent))
                }
            }
        }
    }
}

private const val OFF_ROUTE_METERS = 50.0
