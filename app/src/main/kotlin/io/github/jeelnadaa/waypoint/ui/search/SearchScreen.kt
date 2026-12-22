package io.github.jeelnadaa.waypoint.ui.search

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.SharedPlace
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.search.PlaceAhead
import io.github.jeelnadaa.waypoint.core.search.PlaceCategory
import io.github.jeelnadaa.waypoint.core.search.SearchResults
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.SearchTarget
import io.github.jeelnadaa.waypoint.ui.home.PlaceRow
import io.github.jeelnadaa.waypoint.ui.home.displayName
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
    /** The line of the plan to change. */
    row: Int = 0,
    /** The place a distance is measured from. */
    from: Place? = null,
    /** Places of a kind on the way of the trip or plan. */
    onTheWay: suspend (PlaceCategory) -> List<PlaceAhead>? = vm::placesAhead,
) {
    val t = Wp.tokens
    var query by remember(initialQuery) { mutableStateOf(initialQuery) }
    var found by remember { mutableStateOf(SearchResults(emptyList(), complete = true)) }
    var ahead by remember { mutableStateOf<Map<String, PlaceAhead>>(emptyMap()) }
    val focus = remember { FocusRequester() }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { query = it }
    }
    val units = state.settings?.units ?: Units.METRIC
    val near = player?.fix?.point ?: state.visibleArea?.center

    // While driving the big buttons matter, not the keyboard.
    LaunchedEffect(Unit) { if (initialQuery.isBlank() && state.mapMode !is MapMode.Trip) focus.requestFocus() }
    // 150 ms debounce; collectLatest cancels the previous request when the owner keeps typing.
    LaunchedEffect(state.online) {
        snapshotFlow { query }.debounce(150).distinctUntilChanged().collectLatest { q ->
            ahead = emptyMap()
            if (q.isBlank()) {
                found = SearchResults(emptyList(), complete = true)
                return@collectLatest
            }
            // A pasted map link, coordinates or a Plus Code.
            var text = q
            SharedPlace.parse(q)?.let { shared ->
                found = SearchResults(emptyList(), complete = false)
                when (val f = vm.placeFrom(shared)) {
                    is MainViewModel.Found.At -> {
                        found = SearchResults(listOf(f.place), complete = true)
                        return@collectLatest
                    }
                    is MainViewModel.Found.Words -> text = f.query
                    null -> {
                        found = SearchResults(emptyList(), complete = true)
                        return@collectLatest
                    }
                }
            }
            // A stop of a kind ("petrol pump"): what lies on the way, in driving order.
            if (target == SearchTarget.STOP) PlaceCategory.parse(text)?.takeIf { it.area == null }?.let { asked ->
                found = SearchResults(emptyList(), complete = false)
                val way = onTheWay(asked.category).orEmpty()
                if (way.isNotEmpty()) {
                    ahead = way.associateBy { it.place.id }
                    found = SearchResults(way.map { it.place }, complete = true, category = asked.category)
                    return@collectLatest
                }
            }
            val own = vm.placesRepo.searchLocal(vm.placesRepo.state.first(), text)
            found = SearchResults(own, complete = false)
            // The phone's own places answer first; online results join them a moment later.
            vm.hybridSearch.search(text, near, onlineAllowed = state.online).collect { r ->
                found = r.copy(places = if (r.category != null) r.places else (own + r.places).distinctBy { it.id })
            }
        }
    }

    fun pick(place: Place) = when (target) {
        SearchTarget.DESTINATION -> vm.selectPlace(place)
        SearchTarget.STOP -> vm.addStop(place, onTheWay = place.id in ahead)
        SearchTarget.ROW -> vm.setPlanRow(row, place)
        SearchTarget.DISTANCE -> vm.planBetween(from ?: place, place)
    }

    /** "Fuel station" and enter: all of them on the map, like the row in the list. */
    fun showAll() {
        if (target != SearchTarget.DESTINATION) return
        val c = found.category
        when {
            c != null -> vm.showCategory(c, found.area)
            found.places.size > 1 -> vm.showResults(query, found.places)
            found.places.size == 1 -> pick(found.places.first())
        }
    }

    Column(Modifier.fillMaxSize().background(t.surface).statusBarsPadding().imePadding()) {
        Row(Modifier.padding(start = 4.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WpIconButton(WpIcons.Back, stringResource(R.string.cancel), { vm.open(Screen.Map) }, size = 48.dp)
            WpSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = when (target) {
                    SearchTarget.DESTINATION -> Wp.lex("search_hint")
                    SearchTarget.STOP -> stringResource(R.string.add_stop, Wp.lex("stop", 1))
                    SearchTarget.ROW -> stringResource(if (row == 0) R.string.choose_start else R.string.choose_place)
                    SearchTarget.DISTANCE -> stringResource(R.string.distance_to)
                },
                focusRequester = focus,
                modifier = Modifier.weight(1f),
                onSearch = ::showAll,
            )
            if (query.isEmpty()) WpIconButton(WpIcons.Mic, stringResource(R.string.speak_to_search), {
                try {
                    speech.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM))
                } catch (_: ActivityNotFoundException) {
                    focus.requestFocus() // no speech service on this phone: the keyboard has its own microphone
                }
            }, size = 52.dp)
        }
        LazyColumn(Modifier.weight(1f)) {
            if (query.isBlank()) {
                if (target == SearchTarget.ROW || target == SearchTarget.DISTANCE) item {
                    WpListRow(
                        title = stringResource(R.string.your_position), leading = { WpIconTile(WpIcons.Locate, size = 40.dp) },
                        onClick = { if (target == SearchTarget.ROW) vm.setPlanRow(row, null) else player?.fix?.point?.let { vm.planBetween(from!!, null); vm.chooseOnMap(null) } },
                    )
                }
                if (target != SearchTarget.DESTINATION && state.mapMode !is MapMode.Trip) item {
                    WpListRow(
                        title = stringResource(R.string.choose_on_map), leading = { WpIconTile(WpIcons.Map, size = 40.dp) },
                        onClick = {
                            when (target) {
                                SearchTarget.DISTANCE -> vm.planBetween(from!!, null)
                                SearchTarget.ROW -> vm.chooseOnMap(row)
                                else -> vm.chooseOnMap(MapMode.Planning.NEW_STOP)
                            }
                        },
                    )
                }
                item { PlacesOffer(state, near, vm) }
                item {
                    WpSectionHeader(stringResource(R.string.explore))
                    CategoryGrid { c, label -> if (target == SearchTarget.DESTINATION) vm.showCategory(c) else query = label }
                }
                val saved = state.saved
                if (saved.isNotEmpty()) {
                    item { WpSectionHeader(Wp.lex("saved_places")) }
                    items(saved, key = { "s" + it.id }) { s ->
                        val name = displayName(s)
                        WpListRow(
                            title = name, subtitle = s.address,
                            leading = { WpIconTile(io.github.jeelnadaa.waypoint.ui.home.iconFor(s.kind), size = 40.dp) },
                            onClick = { if (target == SearchTarget.DESTINATION) vm.selectSaved(s) else pick(Place("saved:${s.id}", name, s.point, s.address)) },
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
                if (ahead.isEmpty() && (found.onlineFailed || !state.online)) item {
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
                        onClick = ::showAll,
                    )
                }
                if (ahead.isNotEmpty()) item { WpSectionHeader(stringResource(R.string.on_your_way)) }
                items(found.places, key = { it.id }) { p ->
                    val a = ahead[p.id]
                    val note = a?.let { stringResource(if (it.off < 60) R.string.ahead_on else R.string.ahead_off, Format.distance(it.ahead, units), Format.distance(it.off, units)) }
                    PlaceRow(p, near.takeIf { a == null }, units, note = note) { pick(p) }
                }
            }
        }
        Text(stringResource(R.string.search_attribution), style = WpType.small, color = t.onSurfaceDim, modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp))
    }
}

/** The kinds of places people look for most, four in a row. */
@Composable
private fun CategoryGrid(onPick: (PlaceCategory, String) -> Unit) {
    val t = Wp.tokens
    var all by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        PlaceCategory.entries.take(if (all) PlaceCategory.entries.size else 12).chunked(4).forEach { row ->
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
        if (!all) WpListRow(stringResource(R.string.more_kinds), leading = { Icon(WpIcons.Plus, null, tint = t.accent) }, onClick = { all = true })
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
