package io.github.jeelnadaa.waypoint.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSwitchRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpTopBar
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.packs.PackKind
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.DownloadablePacks
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen

/** Voice picker: the world's own voice, any other character, or the phone's voice. */
@Composable
fun VoicesScreen(state: AppUiState, vm: MainViewModel) {
    val t = Wp.tokens
    val s = state.settings
    val follows = s?.voiceFollowsTheme ?: true
    val activeId = if (follows) state.theme?.manifest?.defaultVoice else s?.voiceId
    val activeExists = state.voices.any { it.id == activeId }
    Column(Modifier.fillMaxSize().background(t.surface).statusBarsPadding().navigationBarsPadding()) {
        WpTopBar(stringResource(R.string.voice), onBack = { vm.open(Screen.Settings) })
        WpSwitchRow(stringResource(R.string.voice_follows_world), follows, vm::setVoiceFollows, description = stringResource(R.string.voice_follows_sub))
        LazyColumn(Modifier.weight(1f)) {
            items(state.voices, key = { it.id }) { pack ->
                val selected = pack.id == activeId
                WpListRow(
                    title = pack.manifest.name,
                    subtitle = pack.manifest.description,
                    leading = { WpIconTile(WpIcons.Volume, filled = selected, size = 44.dp) },
                    trailing = {
                        if (selected) Icon(WpIcons.Check, null, tint = t.accent)
                        WpIconButton(WpIcons.Play, stringResource(R.string.voice_sample, pack.manifest.name), { vm.previewVoice(pack.id) }, size = 44.dp)
                        if (pack.location.downloaded) {
                            WpIconButton(WpIcons.Trash, stringResource(R.string.pack_remove, pack.manifest.name), { vm.removePack(PackKind.VOICE, pack.id) }, size = 44.dp)
                        }
                    },
                    onClick = { vm.chooseVoice(pack.id) },
                )
            }
            item {
                val selected = !activeExists
                WpListRow(
                    title = stringResource(R.string.voice_phone),
                    subtitle = stringResource(R.string.voice_phone_sub),
                    leading = { WpIconTile(WpIcons.Volume, filled = selected, size = 44.dp) },
                    trailing = {
                        if (selected) Icon(WpIcons.Check, null, tint = t.accent)
                        WpIconButton(WpIcons.Play, stringResource(R.string.voice_sample, stringResource(R.string.voice_phone)), { vm.previewVoice(null) }, size = 44.dp)
                    },
                    onClick = { vm.chooseVoice(Settings.PHONE_VOICE) },
                )
            }
            item {
                DownloadablePacks(stringResource(R.string.voices_more), state.packs.of(PackKind.VOICE), state.packs, vm::installPack, vm::refreshPacks)
            }
            item { Text(stringResource(R.string.voices_original), style = WpType.small, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp)) }
        }
    }
}
