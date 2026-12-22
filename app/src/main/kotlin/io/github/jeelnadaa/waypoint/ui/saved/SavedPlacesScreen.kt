package io.github.jeelnadaa.waypoint.ui.saved

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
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
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpBanner
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpTopBar
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.home.displayName
import io.github.jeelnadaa.waypoint.ui.home.iconFor

@Composable
fun SavedPlacesScreen(state: AppUiState, vm: MainViewModel) {
    val t = Wp.tokens
    var renaming by remember { mutableStateOf<SavedPlace?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportPlaces) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importPlaces) }
    Column(Modifier.fillMaxSize().background(t.surface).statusBarsPadding().navigationBarsPadding()) {
        WpTopBar(Wp.lex("saved_places"), onBack = { vm.open(Screen.Map) })
        state.message?.let { WpBanner(WpIcons.Info, it, null, stringResource(R.string.done), vm::dismissMessage, Modifier.padding(horizontal = 20.dp)) }
        LazyColumn(Modifier.weight(1f)) {
            val bases = state.saved.filter { it.kind != SavedPlaceKind.CUSTOM }
            val mine = state.saved.filter { it.kind == SavedPlaceKind.CUSTOM }
            if (state.saved.isEmpty()) item { Text(stringResource(R.string.no_saved_yet), style = WpType.body, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp)) }
            if (bases.isNotEmpty()) item { WpSectionHeader(stringResource(R.string.bases)) }
            items(bases, key = { it.id }) { SavedRow(it, vm) { renaming = it } }
            if (mine.isNotEmpty()) item { WpSectionHeader(Wp.lex("saved_places")) }
            items(mine, key = { it.id }) { SavedRow(it, vm) { renaming = it } }
            item { WpSectionHeader(stringResource(R.string.backup_section)) }
            if (state.saved.isNotEmpty()) item {
                WpListRow(stringResource(R.string.backup_save), subtitle = stringResource(R.string.backup_save_sub), leading = { WpIconTile(WpIcons.Share, size = 44.dp) }, onClick = { save.launch("waypoint-places.json") })
            }
            item {
                WpListRow(stringResource(R.string.backup_restore), subtitle = stringResource(R.string.backup_restore_sub), leading = { WpIconTile(WpIcons.Download, size = 44.dp) }, onClick = { open.launch(arrayOf("*/*")) })
            }
            item { Text(stringResource(R.string.names_stay), style = WpType.small, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp)) }
        }
    }
    renaming?.let { place ->
        var name by remember(place.id) { mutableStateOf(place.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            containerColor = t.surface,
            title = { Text(stringResource(R.string.rename), style = WpType.display(22.sp, bold = true), color = t.onSurface) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(stringResource(R.string.name_label)) }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = { vm.renameSaved(place.id, name); renaming = null }) { Text(stringResource(R.string.done), color = t.accent) } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(stringResource(R.string.cancel), color = t.onSurfaceDim) } },
        )
    }
}

@Composable
private fun SavedRow(place: SavedPlace, vm: MainViewModel, onRename: () -> Unit) {
    WpListRow(
        title = displayName(place),
        subtitle = if (place.kind == SavedPlaceKind.CUSTOM) place.address else listOf(place.name, place.address).filter { it.isNotBlank() }.joinToString(" · "),
        leading = { WpIconTile(iconFor(place.kind), filled = place.kind != SavedPlaceKind.CUSTOM, size = 44.dp) },
        trailing = {
            Row {
                WpIconButton(WpIcons.Edit, stringResource(R.string.rename), onRename, size = 44.dp)
                WpIconButton(WpIcons.Trash, stringResource(R.string.delete), { vm.deleteSaved(place.id) }, size = 44.dp)
            }
        },
        onClick = { vm.selectSaved(place) },
    )
}
