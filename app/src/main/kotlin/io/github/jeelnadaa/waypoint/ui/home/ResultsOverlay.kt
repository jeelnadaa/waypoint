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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSecondaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpSwitchRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.SearchTarget
import io.github.jeelnadaa.waypoint.ui.label
import io.github.jeelnadaa.waypoint.ui.placeIcon

/** Results as pins on the map and a list below; moving the map offers to search there. */
@Composable
fun ResultsOverlay(state: AppUiState, player: PlayerState?, mode: MapMode.Results, vm: MainViewModel) {
    val t = Wp.tokens
    val title = mode.category?.let { c -> listOfNotNull(stringResource(c.label()), mode.area?.name).joinToString(" · ") } ?: mode.query
    val places = mode.shown()
    val units = state.settings?.units ?: Units.METRIC
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                WpIconButton(WpIcons.Back, stringResource(R.string.cancel), { vm.back() }, size = 54.dp)
                Row(
                    Modifier.weight(1f).height(54.dp).clip(wpShape()).background(t.surface).border(BorderStroke(t.borderWidth, t.border), wpShape())
                        .clickable(role = Role.Button) { vm.open(Screen.Search(SearchTarget.DESTINATION, mode.query)) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(WpIcons.Search, null, tint = t.onSurfaceDim, modifier = Modifier.size(20.dp))
                    Text(title, style = WpType.body, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val area = state.visibleArea
            val moved = area != null && !mode.loading && mode.category != null &&
                Geo.distance(area.center, mode.near) > Geo.distance(GeoPoint(area.south, area.west), GeoPoint(area.north, area.west)) * 0.6
            if (moved) WpSecondaryButton(stringResource(R.string.search_here), vm::searchHere, icon = WpIcons.Search)
        }
        WpSheet(Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)) {
                Text(title, style = WpType.display(24.sp, bold = true), color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp))
                when {
                    mode.loading -> Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = t.accent, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
                        Text(stringResource(R.string.searching), style = WpType.body, color = t.onSurfaceDim)
                    }
                    mode.places.isEmpty() -> Text(
                        stringResource(if (mode.failed) R.string.results_failed else R.string.results_none),
                        style = WpType.body, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp),
                    )
                    else -> {
                        if (mode.hours.isNotEmpty()) WpSwitchRow(stringResource(R.string.open_now_only), mode.openOnly, vm::setOpenOnly)
                        if (places.isEmpty()) Text(stringResource(R.string.open_now_none), style = WpType.body, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp))
                        LazyColumn(Modifier.heightIn(max = if (mode.hours.isNotEmpty()) 220.dp else 270.dp)) {
                            items(places, key = { it.id }) { p ->
                                PlaceRow(p, player?.fix?.point ?: mode.near, units, note = mode.hours[p.id]?.let { openStatus(it).second }, onDirections = { vm.planTo(p) }) { vm.selectPlace(p) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One place in a list: its badge, name, kind and address, and how far it is. */
@Composable
fun PlaceRow(p: Place, near: GeoPoint?, units: Units, note: String? = null, onDirections: (() -> Unit)? = null, onClick: () -> Unit) {
    WpListRow(
        title = p.name,
        subtitle = listOf(note.orEmpty(), p.category, p.subtitle).filter { it.isNotBlank() }.distinct().joinToString(" · ").ifBlank { null },
        leading = { WpIconTile(placeIcon(p.icon), filled = false, size = 40.dp) },
        trailing = {
            if (near != null) Text(Format.distance(Geo.distance(near, p.point), units), style = WpType.mono(), color = Wp.tokens.onSurface)
            if (onDirections != null) WpIconButton(WpIcons.Route, stringResource(R.string.directions_to, p.name), onDirections, size = 44.dp, tint = Wp.tokens.accent)
        },
        onClick = onClick,
    )
}
