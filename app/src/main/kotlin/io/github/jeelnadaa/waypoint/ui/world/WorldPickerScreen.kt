package io.github.jeelnadaa.waypoint.ui.world

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpTopBar
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen

/** "Choose your world". Selecting a world switches it live; each row previews its own colours and display font. */
@Composable
fun WorldPickerScreen(state: AppUiState, vm: MainViewModel, firstRun: Boolean) {
    val t = Wp.tokens
    Column(Modifier.fillMaxSize().background(t.surface).statusBarsPadding().navigationBarsPadding()) {
        WpTopBar(stringResource(R.string.choose_world_title), onBack = if (firstRun) null else ({ vm.open(Screen.Map) }))
        Text(stringResource(R.string.choose_world_subtitle), style = WpType.body, color = t.onSurfaceDim, modifier = Modifier.padding(horizontal = 20.dp))
        LazyColumn(Modifier.weight(1f).padding(top = 12.dp)) {
            items(state.themes, key = { it.id }) { pack ->
                val selected = pack.id == state.theme?.id
                val rowTokens = state.tokensByTheme[pack.id]
                val map = pack.manifest.map
                Row(
                    Modifier
                        .padding(horizontal = 20.dp, vertical = 5.dp)
                        .fillMaxWidth()
                        .heightIn(min = 76.dp)
                        .clip(wpShape(10.dp))
                        .background(if (selected) t.surface2 else Color.Transparent)
                        .border(BorderStroke(1.dp, if (selected) t.accent else t.line), wpShape(10.dp))
                        .clickable(role = Role.RadioButton) { vm.selectWorld(pack.id, finish = false) }
                        .semantics { this.selected = selected }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Mini palette tile: land, roads, route.
                    Box(Modifier.size(60.dp).clip(wpShape(6.dp)).background(Color(ThemeColor.parse(map.land)))) {
                        Box(Modifier.align(Alignment.Center).size(60.dp, 6.dp).background(Color(ThemeColor.parse(map.roadMajor))))
                        Box(Modifier.align(Alignment.Center).size(6.dp, 60.dp).background(Color(ThemeColor.parse(map.highway))))
                        Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(10.dp).clip(CircleShape).background(Color(ThemeColor.parse(map.route))))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            pack.manifest.name,
                            style = TextStyle(fontFamily = rowTokens?.displayBold ?: t.displayBold, fontSize = (20 * pack.manifest.displayScale).sp),
                            // The world's own accent when it suits the current background; a light world shown on a
                            // dark screen uses its parchment colour instead, so the name stays readable.
                            color = Color(ThemeColor.parse(when {
                                pack.manifest.ui.dark == t.dark -> pack.manifest.ui.accent
                                t.dark -> pack.manifest.ui.surface
                                else -> pack.manifest.ui.onSurface
                            })),
                            maxLines = 1,
                        )
                        Text(pack.manifest.description, style = WpType.small, color = t.onSurfaceDim, maxLines = 2)
                    }
                    if (selected) {
                        Box(Modifier.size(28.dp).clip(CircleShape).background(t.accent), contentAlignment = Alignment.Center) {
                            Icon(WpIcons.Check, stringResource(R.string.world_selected), tint = t.onAccent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            item {
                io.github.jeelnadaa.waypoint.ui.DownloadablePacks(
                    stringResource(R.string.worlds_more), state.packs.of(io.github.jeelnadaa.waypoint.core.packs.PackKind.THEME),
                    state.packs, vm::installPack, vm::refreshPacks,
                )
            }
        }
        WpPrimaryButton(
            stringResource(R.string.enter_world),
            onClick = { state.theme?.let { vm.selectWorld(it.id, finish = true) } },
            modifier = Modifier.fillMaxWidth().padding(20.dp),
        )
    }
}
