package io.github.jeelnadaa.waypoint.ui.game

import androidx.compose.foundation.background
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.feature.game.Achievement
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen

/** "World map": the map with fog of war behind a game-menu frame, rank, totals and achievements. */
@Composable
fun WorldMapScreen(state: AppUiState, vm: MainViewModel) {
    val t = Wp.tokens
    val p = state.progress
    val units = state.settings?.units ?: Units.METRIC
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(t.surface).statusBarsPadding().padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.world_map).uppercase(), style = WpType.display(24.sp, bold = true).copy(letterSpacing = 2.sp), color = t.onSurface)
                Text("${"%,d".format(state.exploredCells)} ${stringResource(R.string.stat_explored).lowercase()}", style = WpType.mono(13.sp), color = t.onSurfaceDim)
            }
            WpIconButton(WpIcons.Close, stringResource(R.string.cancel), { vm.open(Screen.Map) }, size = 48.dp)
        }
        WpSheet(Modifier.align(Alignment.BottomCenter).heightIn(max = 460.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                RankCard(p)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(stringResource(R.string.stat_trips), p.objectives.toString(), Modifier.weight(1f))
                    StatTile(stringResource(R.string.stat_distance), Format.distance(p.meters, units), Modifier.weight(1f))
                    StatTile(stringResource(R.string.stat_new_ground), Format.distance(p.newGroundMeters, units), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.legend).uppercase(), style = WpType.overline, color = t.onSurfaceDim)
                    Legend(t.accent, stringResource(R.string.legend_explored))
                    Legend(t.surface2, stringResource(R.string.legend_unexplored))
                }
                Text(stringResource(R.string.achievements).uppercase(), style = WpType.overline, color = t.onSurfaceDim, modifier = Modifier.padding(top = 8.dp))
                Achievement.entries.forEach { AchievementRow(it, it.name in p.achievements) }
            }
        }
    }
}

@Composable
private fun Legend(color: androidx.compose.ui.graphics.Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(12.dp).clip(CircleShape).background(color))
        Text(label, style = WpType.small, color = Wp.tokens.onSurface)
    }
}
