package io.github.jeelnadaa.waypoint.ui.home

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSecondaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient

/** The stops still ahead, while driving: another order, one less, one more. Big targets, one tap each. */
@Composable
fun TripStopsSheet(
    stops: List<RouteStop>,
    /** A change is being worked out. */
    busy: Boolean,
    onMove: (RouteStop, Int) -> Unit,
    onRemove: (RouteStop) -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit,
) {
    val t = Wp.tokens
    Box(Modifier.fillMaxSize().background(t.surface.copy(alpha = 0.55f)).clickable(onClick = onClose)) {
        WpSheet(Modifier.align(Alignment.BottomCenter).clickable(enabled = false) {}) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.trip_stops), style = WpType.display(24.sp, bold = true), color = t.onSurface)
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    stops.forEachIndexed { i, stop ->
                        val last = i == stops.lastIndex
                        val name = stop.name.ifBlank { stringResource(R.string.dropped_pin) }
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            WpIconTile(if (last) WpIcons.Flag else WpIcons.Pin, filled = last, size = 40.dp)
                            Text(name, style = WpType.title, color = t.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (i > 0) WpIconButton(WpIcons.ArrowUp, stringResource(R.string.stop_earlier, name), { if (!busy) onMove(stop, -1) }, size = 48.dp)
                            if (stops.size > 1) WpIconButton(WpIcons.Trash, stringResource(R.string.pack_remove, name), { if (!busy) onRemove(stop) }, size = 48.dp)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (stops.size - 1 < ValhallaClient.MAX_STOPS) {
                        WpSecondaryButton(stringResource(R.string.add_stop, Wp.lex("stop", 1)), onAdd, Modifier.weight(1f), icon = WpIcons.Plus)
                    }
                    WpPrimaryButton(stringResource(if (busy) R.string.updating_route else R.string.done), onClose, Modifier.weight(1f))
                }
            }
        }
    }
}
