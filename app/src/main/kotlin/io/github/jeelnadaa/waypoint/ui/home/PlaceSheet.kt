package io.github.jeelnadaa.waypoint.ui.home

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode

@Composable
fun PlaceSheet(state: AppUiState, player: PlayerState?, mode: MapMode.PlaceSelected, vm: MainViewModel) {
    val t = Wp.tokens
    val place = mode.place
    val context = LocalContext.current
    var saving by remember(place.id) { mutableStateOf(false) }
    val title = place.name.ifBlank { stringResource(R.string.dropped_pin) }
    Box(Modifier.fillMaxSize()) {
        WpIconButton(WpIcons.Back, stringResource(R.string.cancel), { vm.back() }, modifier = Modifier.statusBarsPadding().padding(12.dp))
        WpSheet(Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars)) {
                Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(title, style = WpType.display(28.sp, bold = true), color = t.onSurface, maxLines = 2)
                    val meta = listOf(place.category, place.subtitle).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, style = WpType.body, color = t.onSurfaceDim, maxLines = 2)
                    player?.fix?.point?.let { here ->
                        val units = state.settings?.units ?: Units.METRIC
                        Text(stringResource(R.string.away, Format.distance(Geo.distance(here, place.point), units)), style = WpType.mono(15.sp), color = t.onSurface)
                    }
                }
                Row(Modifier.padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    WpPrimaryButton(
                        stringResource(R.string.set_destination, Wp.lex("destination", 1)),
                        onClick = { vm.planTo(place.copy(name = title)) },
                        icon = WpIcons.Flag,
                        modifier = Modifier.weight(1f),
                    )
                    if (mode.savedId == null) WpIconButton(WpIcons.Save, stringResource(R.string.save_place), { saving = true }, size = 56.dp)
                    WpIconButton(WpIcons.Share, stringResource(R.string.share), {
                        val uri = "geo:${place.point.lat},${place.point.lon}?q=${place.point.lat},${place.point.lon}(${title})"
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$title\n$uri"), null))
                    }, size = 56.dp)
                }
                WpListRow(
                    title = "%.5f, %.5f".format(place.point.lat, place.point.lon),
                    subtitle = stringResource(R.string.coordinates),
                    leading = { androidx.compose.material3.Icon(WpIcons.Locate, null, tint = t.onSurfaceDim) },
                )
            }
        }
    }
    if (saving) SaveDialog(defaultName = title, onDismiss = { saving = false }) { name, kind ->
        vm.savePlace(place, name, kind)
        saving = false
    }
}

@Composable
fun SaveDialog(defaultName: String, onDismiss: () -> Unit, onSave: (String, SavedPlaceKind) -> Unit) {
    val t = Wp.tokens
    var name by remember { mutableStateOf(defaultName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.surface,
        title = { Text(Wp.lex("saved_places", 1), style = WpType.display(22.sp, bold = true), color = t.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { onSave(name, SavedPlaceKind.HOME) }) { Text(stringResource(R.string.save_as_home, Wp.lex("home", 1)), color = t.accent) }
                TextButton(onClick = { onSave(name, SavedPlaceKind.WORK) }) { Text(stringResource(R.string.save_as_work, Wp.lex("work", 1)), color = t.accent) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, SavedPlaceKind.CUSTOM) }) { Text(stringResource(R.string.save_place), color = t.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = t.onSurfaceDim) } },
    )
}
