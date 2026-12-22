package io.github.jeelnadaa.waypoint.ui.search

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpBanner
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSearchField
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.search.PlaceCategory
import io.github.jeelnadaa.waypoint.core.search.SearchResults
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.SearchTarget
import io.github.jeelnadaa.waypoint.ui.home.PlaceRow
import io.github.jeelnadaa.waypoint.ui.icon
import io.github.jeelnadaa.waypoint.ui.label
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import java.text.NumberFormat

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
    var found by remember { mutableStateOf(SearchResults(emptyList(), complete = true)) }
    val focus = remember { FocusRequester() }
    val units = state.settings?.units ?: Units.METRIC
    val near = player?.fix?.point ?: state.visibleArea?.center

    LaunchedEffect(Unit) { if (initialQuery.isBlank()) focus.requestFocus() }
    // 150 ms debounce; collectLatest cancels the previous request when the owner keeps typing.
    LaunchedEffect(state.online) {
        snapshotFlow { query }.debounce(150).distinctUntilChanged().collectLatest { q ->
            if (q.isBlank()) {
                found = SearchResults(emptyList(), complete = true)
                return@collectLatest
            }
            val own = vm.placesRepo.searchLocal(vm.placesRepo.state.first(), q)
            found = SearchResults(own, complete = false)
            // The phone's own places answer first; online results join them a moment later.
            vm.hybridSearch.search(q, near, onlineAllowed = state.online).collect { r ->
                found = r.copy(places = if (r.category != null) r.places else (own + r.places).distinctBy { it.id })
            }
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
                item { PlacesOffer(state, near, vm) }
                item {
                    WpSectionHeader(stringResource(R.string.explore))
                    CategoryGrid { c, label -> if (target == SearchTarget.DESTINATION) vm.showCategory(c) else query = label }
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
                // Without the region's places a home area or a chowk is often not found: say what would find it.
                item { PlacesOffer(state, near, vm) }
                if (found.onlineFailed || !state.online) item {
                    Text(
                        stringResource(if (state.searchAreas.installed.isNotEmpty()) R.string.search_offline_index_hint else R.string.search_offline_hint),
                        style = WpType.small, color = t.accent, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
                if (found.places.isEmpty()) item {
                    Text(stringResource(if (found.complete) R.string.no_results else R.string.searching), style = WpType.body, color = t.onSurfaceDim, modifier = Modifier.padding(20.dp))
                }
                if (found.places.size > 1 && target == SearchTarget.DESTINATION) item {
                    WpListRow(
                        title = stringResource(R.string.show_on_map),
                        leading = { WpIconTile(WpIcons.Map, size = 40.dp) },
                        onClick = { found.category?.let(vm::showCategory) ?: vm.showResults(query, found.places) },
                    )
                }
                items(found.places, key = { it.id }) { p -> PlaceRow(p, near, units) { pick(p) } }
            }
        }
        Text(stringResource(R.string.search_attribution), style = WpType.small, color = t.onSurfaceDim, modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp))
    }
}

/** The kinds of places people look for most, four in a row. */
@Composable
private fun CategoryGrid(onPick: (PlaceCategory, String) -> Unit) {
    val t = Wp.tokens
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PlaceCategory.entries.chunked(4).forEach { row ->
            Row {
                row.forEach { c ->
                    val label = stringResource(c.label())
                    Column(
                        Modifier.weight(1f).clip(wpShape(t.radiusSmall)).clickable(role = Role.Button) { onPick(c, label) }.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        WpIconTile(c.icon(), filled = false, size = 46.dp)
                        Text(label, style = WpType.small, color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Offers the places database of the region the owner is in, until it is on the phone. */
@Composable
private fun PlacesOffer(state: AppUiState, near: GeoPoint?, vm: MainViewModel) {
    val e = near?.let { p -> state.searchAreas.entries.firstOrNull { it.area.contains(p) } } ?: return
    if (e.installed) return
    val size = Formatter.formatShortFileSize(LocalContext.current, e.area.downloadSize)
    val progress = e.progress
    WpBanner(
        icon = WpIcons.Download,
        title = stringResource(R.string.places_offer, e.area.name),
        subtitle = if (progress != null) stringResource(R.string.downloading, (progress * 100).toInt())
        else stringResource(R.string.places_offer_sub, NumberFormat.getIntegerInstance().format(e.area.count), size),
        action = if (progress != null) null else stringResource(R.string.places_offer_get),
        onAction = { vm.installSearchArea(e) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}
