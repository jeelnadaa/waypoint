package io.github.jeelnadaa.waypoint.ui.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSearchField
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.SearchTarget
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

@OptIn(FlowPreview::class)
@Composable
fun SearchScreen(
    state: AppUiState,
    player: PlayerState?,
    vm: MainViewModel,
    target: SearchTarget,
    initialQuery: String = "",
) {
    val t = Wp.tokens
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searchedOffline by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val units = state.settings?.units ?: Units.METRIC
    val near = player?.fix?.point ?: state.visibleArea?.center
    val hasOfflineIndex = state.searchAreas.installed.isNotEmpty()

    LaunchedEffect(Unit) { if (initialQuery.isBlank()) focus.requestFocus() }
    // 150 ms debounce; collectLatest cancels the previous request when the owner keeps typing.
    LaunchedEffect(state.online) {
        snapshotFlow { query }.debounce(150).distinctUntilChanged().collectLatest { q ->
            if (q.isBlank()) {
                results = emptyList()
                return@collectLatest
            }
            val local = vm.placesRepo.searchLocal(vm.placesRepo.state.first(), q)
            val hybrid = vm.hybridSearch.search(q, near, onlineAllowed = state.online)
            searchedOffline = hybrid.usedOffline
            results = (local + hybrid.places).distinctBy { it.id }
        }
    }

    fun pick(place: Place) {
        if (target == SearchTarget.STOP) vm.addStop(place) else vm.selectPlace(place)
    }

    Column(Modifier.fillMaxSize().background(t.surface).statusBarsPadding().imePadding()) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WpIconButton(WpIcons.Back, stringResource(R.string.cancel), { vm.open(Screen.Map) }, size = 48.dp)
            WpSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = if (target == SearchTarget.STOP) stringResource(R.string.add_stop, Wp.lex("stop", 1)) else Wp.lex("search_hint"),
                focusRequester = focus,
                modifier = Modifier.weight(1f),
            )
        }
        LazyColumn(Modifier.weight(1f)) {
            if (query.isBlank()) {
                item {
                    val cats = listOf(
                        R.string.cat_fuel, R.string.cat_cafe, R.string.cat_food,
                        R.string.cat_pharmacy, R.string.cat_atm, R.string.cat_parking,
                    )
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        cats.forEach { res ->
                            val label = stringResource(res)
                            Text(
                                label,
                                style = WpType.label,
                                color = t.onSurface,
                                modifier = Modifier
                                    .clip(io.github.jeelnadaa.waypoint.core.designsystem.wpShape(t.radiusSmall))
                                    .background(t.surface2)
                                    .border(androidx.compose.foundation.BorderStroke(1.dp, t.line), io.github.jeelnadaa.waypoint.core.designsystem.wpShape(t.radiusSmall))
                                    .clickable(role = Role.Button) { query = label }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
                val saved = state.saved
                if (saved.isNotEmpty()) {
                    item { WpSectionHeader(Wp.lex("saved_places")) }
                    items(saved, key = { "s" + it.id }) { s ->
                        WpListRow(
                            title = s.name, subtitle = s.address,
                            leading = { WpIconTile(io.github.jeelnadaa.waypoint.ui.home.iconFor(s.kind), size = 40.dp) },
                            onClick = { pick(Place("saved:${s.id}", s.name, s.point, s.address)) },
                        )
                    }
                }
                if (state.recents.isNotEmpty()) {
                    item { WpSectionHeader(stringResource(R.string.recent)) }
                    items(state.recents, key = { "r" + it.id }) { p ->
                        WpListRow(title = p.name, subtitle = p.subtitle, leading = { Icon(WpIcons.Clock, null, tint = t.onSurfaceDim) }, onClick = { pick(p) })
                    }
                }
            } else {
                if (searchedOffline) item {
                    Text(
                        stringResource(if (hasOfflineIndex) R.string.search_offline_index_hint else R.string.search_offline_hint),
                        style = WpType.small, color = t.accent, modifier = Modifier.padding(20.dp),
                    )
                }
                if (results.isEmpty()) item { Text(stringResource(R.string.no_results), style = WpType.body, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp)) }
                items(results, key = { it.id }) { p ->
                    WpListRow(
                        title = p.name,
                        subtitle = listOf(p.category, p.subtitle).filter { it.isNotBlank() }.joinToString(" · "),
                        leading = { WpIconTile(if (p.category.isNotBlank()) WpIcons.Pin else WpIcons.Flag, filled = false, size = 40.dp) },
                        trailing = { near?.let { Text(Format.distance(Geo.distance(it, p.point), units), style = WpType.mono(), color = t.onSurface) } },
                        onClick = { pick(p) },
                    )
                }
            }
        }
        Text(stringResource(R.string.search_attribution), style = WpType.small, color = t.onSurfaceDim, modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp))
    }
}
