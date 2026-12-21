package io.github.jeelnadaa.waypoint.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.jeelnadaa.waypoint.BuildConfig
import io.github.jeelnadaa.waypoint.WaypointApp
import io.github.jeelnadaa.waypoint.core.data.CameraSnapshot
import io.github.jeelnadaa.waypoint.core.designsystem.WpTokens
import io.github.jeelnadaa.waypoint.core.designsystem.toTokens
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.map.CameraRequest
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Place
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = (app as WaypointApp).graph
    private val _state = MutableStateFlow(AppUiState())
    val state: StateFlow<AppUiState> = _state.asStateFlow()

    private val locationGranted = MutableStateFlow(graph.locationSource.hasPermission())
    private val cameraSnapshots = MutableStateFlow<CameraSnapshot?>(null)
    private var routeJob: Job? = null
    private var tokenCache = mutableMapOf<String, WpTokens>()
    private var requestCounter = 0L
    private var pendingGeoUri: String? = null

    /** Player position + heading. Only collected while the UI is visible, so sensors stop in the background. */
    val player: StateFlow<PlayerState?> = locationGranted
        .flatMapLatest { granted -> if (granted) graph.player.states() else flowOf(null) }
        // Compass noise must not recompose the UI ~16 times a second while standing still.
        .distinctUntilChanged { a, b -> a != null && b != null && PlayerChange.insignificant(a, b) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(3_000), null)

    init {
        viewModelScope.launch {
            val packs = graph.themes.all()
            val settings = graph.settings.settings.first()
            val theme = graph.themes.byId(settings.themeId)
            val tokens = tokensFor(theme)
            _state.update {
                it.copy(
                    ready = true, themes = packs, theme = theme, tokens = tokens, settings = settings,
                    screen = if (settings.themeId == null) Screen.WorldPicker(firstRun = true) else Screen.Map,
                    follow = if (settings.lastCamera == null) FollowMode.FOLLOW else FollowMode.NONE,
                    locationGranted = locationGranted.value,
                )
            }
            // Pre-load the other worlds' fonts so the picker and switching are instant.
            packs.forEach { tokensFor(it) }
            _state.update { s -> s.copy(tokensByTheme = tokenCache.toMap()) }
            pendingGeoUri?.let { uri ->
                if (_state.value.screen == Screen.Map) {
                    pendingGeoUri = null
                    handleGeoIntent(uri)
                }
            }
        }
        graph.settings.settings.onEach { s -> _state.update { it.copy(settings = s) } }.launchIn(viewModelScope)
        graph.places.state.onEach { p ->
            val sorted = p.saved.sortedWith(compareBy<SavedPlace> { it.kind.ordinal }.thenBy { it.name.lowercase() })
            _state.update { it.copy(saved = sorted, recents = p.recents) }
        }.launchIn(viewModelScope)
        cameraSnapshots.filterNotNull().debounce(1_500).onEach { graph.settings.saveCamera(it) }.launchIn(viewModelScope)
        graph.navigation.state.onEach { n -> _state.update { tripSync(it.copy(nav = n), n) } }.launchIn(viewModelScope)
        graph.muted.onEach { m -> _state.update { it.copy(muted = m) } }.launchIn(viewModelScope)
        graph.voicePlayer.speaking.onEach { u -> _state.update { it.copy(subtitle = u) } }.launchIn(viewModelScope)
        graph.settings.settings.onEach { graph.currentUnits = it.units }.launchIn(viewModelScope)
        graph.settings.settings.map { it.fogOnMap }.distinctUntilChanged().onEach { refreshExplored() }.launchIn(viewModelScope)
        viewModelScope.launch { _state.update { it.copy(voices = graph.voices.all()) } }
        graph.packs.state.onEach { p -> _state.update { it.copy(packs = p) } }.launchIn(viewModelScope)
        graph.routingAreas.state.onEach { a -> _state.update { it.copy(routingAreas = a) } }.launchIn(viewModelScope)
        graph.searchAreas.state.onEach { a -> _state.update { it.copy(searchAreas = a) } }.launchIn(viewModelScope)
        combine(
            graph.settings.settings.map { it.mapAppearance }.distinctUntilChanged(),
            player.map { p -> p?.fix?.point?.let { (it.lat * 2).toInt() to (it.lon * 2).toInt() } }.distinctUntilChanged(),
        ) { appearance, _ -> appearance }.onEach { appearance ->
            _state.update { it.copy(mapIsNight = resolveNight(appearance, player.value?.fix?.point)) }
        }.launchIn(viewModelScope)
        graph.packsChanged.onEach { kind -> reloadPacks(kind) }.launchIn(viewModelScope)
        viewModelScope.launch {
            graph.game.init()
            graph.game.progress.collect { p -> _state.update { it.copy(progress = p, exploredCells = graph.game.cells.size) } }
        }
        watchConnectivity()
        if (!BuildConfig.DEBUG) checkForUpdate(silent = true)
    }

    private suspend fun tokensFor(pack: ThemePack): WpTokens = tokenCache[pack.id] ?: withContext(Dispatchers.IO) {
        pack.toTokens(getApplication<Application>().assets)
    }.also { tokenCache[pack.id] = it }

    // --- Navigation between screens ---------------------------------------------------------------

    // --- Downloadable packs --------------------------------------------------------------------------

    fun refreshPacks() { graph.packs.refresh() }
    fun refreshRoutingAreas() { graph.routingAreas.refresh() }
    fun installRoutingArea(entry: io.github.jeelnadaa.waypoint.core.routing.AreaEntry) { graph.routingAreas.install(entry.area) }
    fun removeRoutingArea(id: String) = graph.routingAreas.remove(id)
    fun refreshSearchAreas() { graph.searchAreas.refresh() }
    fun installSearchArea(entry: io.github.jeelnadaa.waypoint.core.search.SearchAreaEntry) { graph.searchAreas.install(entry.area) }
    fun removeSearchArea(id: String) = graph.searchAreas.remove(id)
    fun installPack(entry: io.github.jeelnadaa.waypoint.core.packs.PackEntry) { graph.packs.install(entry.info) }
    fun removePack(kind: io.github.jeelnadaa.waypoint.core.packs.PackKind, id: String) = graph.packs.remove(kind, id)

    private fun reloadPacks(kind: io.github.jeelnadaa.waypoint.core.packs.PackKind) = viewModelScope.launch {
        when (kind) {
            io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE -> _state.update { it.copy(voices = graph.voices.all()) }
            io.github.jeelnadaa.waypoint.core.packs.PackKind.THEME -> {
                val packs = graph.themes.all()
                packs.forEach { tokensFor(it) }
                _state.update { it.copy(themes = packs, tokensByTheme = tokenCache.toMap()) }
            }
        }
    }

    /** The world's own voice is downloaded in the background when it is not on the phone yet. */
    private fun fetchWorldVoice(theme: io.github.jeelnadaa.waypoint.core.themes.ThemePack) {
        val voice = theme.manifest.defaultVoice ?: return
        graph.appScope.launch {
            if (graph.voices.byId(voice) == null) graph.packs.ensure(io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE, voice)
        }
    }

    fun open(screen: Screen) {
        _state.update { it.copy(screen = screen) }
        refreshExplored()
        // The pack list is fetched only where it is shown.
        val p = graph.packs.state.value
        if ((screen == Screen.Voices || screen is Screen.WorldPicker) && (p.entries.isEmpty() || p.catalogError != null) && !p.loading) refreshPacks()
        val r = graph.routingAreas.state.value
        if (screen == Screen.Offline && (r.entries.isEmpty() || r.catalogError != null) && !r.loading) refreshRoutingAreas()
        val sa = graph.searchAreas.state.value
        if (screen == Screen.Offline && (sa.entries.isEmpty() || sa.catalogError != null) && !sa.loading) refreshSearchAreas()
    }

    fun back(): Boolean {
        val s = _state.value
        when {
            s.screen is Screen.WorldPicker && s.screen.firstRun -> return false
            s.screen !is Screen.Map -> {
                _state.update { it.copy(screen = if (it.screen == Screen.Offline || it.screen == Screen.Voices) Screen.Settings else Screen.Map) }
                refreshExplored()
            }
            s.mapMode is MapMode.Trip && s.mapMode.hud -> toggleHud()
            s.mapMode is MapMode.Trip -> endTrip()
            s.mapMode is MapMode.Planning -> {
                routeJob?.cancel()
                val dest = s.mapMode.destination
                _state.update { it.copy(mapMode = if (dest != null) MapMode.PlaceSelected(dest) else MapMode.Browse) }
            }
            s.mapMode is MapMode.PlaceSelected -> _state.update { it.copy(mapMode = MapMode.Browse) }
            else -> return false
        }
        return true
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    // --- Worlds -------------------------------------------------------------------------------------

    fun selectWorld(id: String, finish: Boolean) {
        viewModelScope.launch {
            val pack = graph.themes.byId(id)
            val tokens = tokensFor(pack)
            _state.update { it.copy(theme = pack, tokens = tokens, screen = if (finish) Screen.Map else it.screen) }
            graph.settings.setTheme(pack.id)
            if (_state.value.settings?.voiceFollowsTheme != false) fetchWorldVoice(pack)
        }
    }

    // --- Settings -----------------------------------------------------------------------------------

    fun setUnits(units: Units) = viewModelScope.launch { graph.settings.setUnits(units) }
    fun setVoiceFollows(on: Boolean) = viewModelScope.launch { graph.settings.setVoiceFollowsTheme(on) }
    fun setAutoUpdates(on: Boolean) = viewModelScope.launch { graph.settings.setAutoDownloadUpdates(on) }
    fun setMapAppearance(appearance: io.github.jeelnadaa.waypoint.core.data.MapAppearance) {
        viewModelScope.launch { graph.settings.setMapAppearance(appearance) }
        _state.update { it.copy(mapIsNight = resolveNight(appearance, player.value?.fix?.point)) }
    }
    fun setTrafficEnabled(on: Boolean) {
        viewModelScope.launch { graph.settings.setTrafficEnabled(on) }
        if (on && effectiveTrafficKey(_state.value.settings).isNullOrBlank()) {
            _state.update { it.copy(message = getApplication<Application>().getString(io.github.jeelnadaa.waypoint.R.string.traffic_key_needed)) }
        }
    }
    fun setTrafficApiKey(key: String) = viewModelScope.launch { graph.settings.setTrafficApiKey(key) }

    fun effectiveTrafficKey(settings: io.github.jeelnadaa.waypoint.core.data.Settings?): String? {
        val fromUser = settings?.trafficApiKey?.trim().orEmpty()
        if (fromUser.isNotEmpty()) return fromUser
        return BuildConfig.TOMTOM_TRAFFIC_KEY.trim().takeIf { it.isNotEmpty() }
    }

    private fun resolveNight(
        appearance: io.github.jeelnadaa.waypoint.core.data.MapAppearance,
        point: GeoPoint?,
    ): Boolean = when (appearance) {
        io.github.jeelnadaa.waypoint.core.data.MapAppearance.DAY -> false
        io.github.jeelnadaa.waypoint.core.data.MapAppearance.NIGHT -> true
        io.github.jeelnadaa.waypoint.core.data.MapAppearance.AUTO ->
            io.github.jeelnadaa.waypoint.core.themes.SunTimes.isNight(System.currentTimeMillis(), point)
    }

    /** Handles `geo:` and `google.navigation:` deep links from other apps (defers until app init finishes). */
    fun handleGeoIntent(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        if (!_state.value.ready) {
            pendingGeoUri = uriString
            return
        }
        val target = io.github.jeelnadaa.waypoint.core.model.GeoUriParser.parse(uriString) ?: return
        when (target) {
            is io.github.jeelnadaa.waypoint.core.model.GeoTarget.Point -> {
                val pin = Place(
                    id = "geo:${target.point.lat},${target.point.lon}",
                    name = target.label.orEmpty(),
                    point = target.point,
                    subtitle = "%.5f, %.5f".format(target.point.lat, target.point.lon),
                )
                selectPlace(pin)
                if (target.label.isNullOrBlank()) {
                    viewModelScope.launch {
                        val found = runCatching { graph.photon.reverse(target.point) }.getOrNull() ?: return@launch
                        val named = pin.copy(name = found.name, subtitle = found.subtitle.ifBlank { pin.subtitle })
                        _state.update { s ->
                            val m = s.mapMode as? MapMode.PlaceSelected
                            if (m != null && m.place.id == pin.id) s.copy(mapMode = m.copy(place = named)) else s
                        }
                    }
                }
            }
            is io.github.jeelnadaa.waypoint.core.model.GeoTarget.Query ->
                open(Screen.Search(SearchTarget.DESTINATION, initialQuery = target.query))
        }
    }

    // --- Location & map ------------------------------------------------------------------------------

    fun onLocationPermission(granted: Boolean) {
        locationGranted.value = granted
        _state.update { it.copy(locationGranted = granted) }
    }

    fun onCameraIdle(area: VisibleArea) {
        _state.update { it.copy(visibleArea = area) }
        cameraSnapshots.value = CameraSnapshot(area.center, area.zoom)
        refreshExplored()
    }

    private var exploredJob: Job? = null

    /** Fog shows on the World map, or on the main map when the owner switched it on. */
    private fun fogWanted(s: AppUiState) = s.screen == Screen.WorldMap || s.settings?.fogOnMap == true

    fun refreshExplored() {
        val s = _state.value
        val area = s.visibleArea
        if (!fogWanted(s) || area == null || !graph.game.ready) {
            if (s.explored != null && !fogWanted(s)) _state.update { it.copy(explored = null) }
            return
        }
        exploredJob?.cancel()
        exploredJob = viewModelScope.launch(Dispatchers.Default) {
            // Pad the box a little so panning does not show empty edges.
            val padLat = (area.north - area.south) * 0.25
            val padLon = (area.east - area.west) * 0.25
            val cells = graph.game.cells.within(area.south - padLat, area.west - padLon, area.north + padLat, area.east + padLon)
            _state.update { it.copy(explored = cells) }
        }
    }

    fun setFogOnMap(on: Boolean) = viewModelScope.launch {
        graph.settings.setFogOnMap(on)
        refreshExplored()
    }

    fun onUserGesture() = _state.update { it.copy(follow = FollowMode.NONE) }

    /** Locate button: free -> follow -> heading-up -> follow. */
    fun cycleFollow() = _state.update {
        it.copy(follow = when (it.follow) {
            FollowMode.NONE -> FollowMode.FOLLOW
            FollowMode.FOLLOW -> FollowMode.HEADING_UP
            FollowMode.HEADING_UP -> FollowMode.FOLLOW
        })
    }

    /** Trip screen: back to heading-up following after the driver panned the map. */
    fun recenterTrip() = _state.update { it.copy(follow = FollowMode.HEADING_UP) }

    private fun requestCamera(r: (Long) -> CameraRequest) = _state.update { it.copy(cameraRequest = r(++requestCounter), follow = FollowMode.NONE) }

    fun onMapLongPress(point: GeoPoint) {
        val mode = _state.value.mapMode
        val pin = Place(id = "pin:${point.lat},${point.lon}", name = "", point = point)
        if (mode is MapMode.Planning) {
            addStop(pin)
        } else if (mode !is MapMode.Trip) {
            selectPlace(pin)
        }
        viewModelScope.launch {
            val found = runCatching { graph.photon.reverse(point) }.getOrNull()
            val named = pin.copy(name = found?.name ?: "", subtitle = found?.subtitle ?: "%.5f, %.5f".format(point.lat, point.lon))
            _state.update { s ->
                when (val m = s.mapMode) {
                    is MapMode.PlaceSelected -> if (m.place.id == pin.id) s.copy(mapMode = m.copy(place = named)) else s
                    is MapMode.Planning -> s.copy(mapMode = m.copy(stops = m.stops.map { st -> if (st.place?.id == pin.id) st.copy(place = named) else st }))
                    else -> s
                }
            }
        }
    }

    fun selectPlace(place: Place, savedId: String? = null) {
        _state.update { it.copy(mapMode = MapMode.PlaceSelected(place, savedId), screen = Screen.Map) }
        requestCamera { CameraRequest.Center(place.point, null, it) }
        if (savedId == null && place.name.isNotBlank()) viewModelScope.launch { graph.places.addRecent(place) }
    }

    fun selectSaved(saved: SavedPlace) = selectPlace(
        Place(id = "saved:${saved.id}", name = saved.name, point = saved.point, subtitle = saved.address),
        savedId = saved.id,
    )

    fun savePlace(place: Place, name: String, kind: SavedPlaceKind) = viewModelScope.launch {
        val saved = graph.places.save(name, place, kind)
        _state.update { s -> (s.mapMode as? MapMode.PlaceSelected)?.let { s.copy(mapMode = it.copy(savedId = saved.id)) } ?: s }
    }

    fun renameSaved(id: String, name: String) = viewModelScope.launch { graph.places.rename(id, name) }
    fun deleteSaved(id: String) = viewModelScope.launch { graph.places.delete(id) }

    // --- Route planning ---------------------------------------------------------------------------

    fun planTo(place: Place) {
        val mode = _state.value.settings?.travelMode ?: TravelMode.DRIVE
        _state.update { it.copy(mapMode = MapMode.Planning(listOf(PlanStop(null), PlanStop(place)), mode), screen = Screen.Map) }
        recalculate()
    }

    fun addStop(place: Place) {
        when (val m = _state.value.mapMode) {
            is MapMode.Planning -> {
                if (m.intermediate.size >= ValhallaClient.MAX_STOPS) return
                val stops = m.stops.toMutableList().apply { add(size - 1, PlanStop(place)) }
                _state.update { it.copy(mapMode = m.copy(stops = stops), screen = Screen.Map) }
                recalculate()
            }
            is MapMode.Trip -> {
                val nav = _state.value.nav ?: return
                if (nav.remainingStops.size - 1 >= ValhallaClient.MAX_STOPS) return
                _state.update { it.copy(screen = Screen.Map) }
                viewModelScope.launch {
                    val here = player.value?.fix?.point ?: nav.route.points.firstOrNull() ?: return@launch
                    val updatedRemaining = buildList {
                        addAll(nav.remainingStops.dropLast(1))
                        add(RouteStop(place.point, place.name))
                        add(nav.remainingStops.last())
                    }
                    val routes = runCatching {
                        graph.router.route(listOf(RouteStop(here)) + updatedRemaining, nav.mode, _state.value.settings?.units ?: Units.METRIC)
                    }.getOrNull() ?: return@launch
                    val newRoute = routes.firstOrNull() ?: return@launch
                    graph.navigation.replaceStops(newRoute, updatedRemaining, routes.drop(1))
                    graph.places.addRecent(place)
                }
            }
            else -> return
        }
    }

    fun removeStop(index: Int) = editStops { if (index in 1 until it.lastIndex) it.removeAt(index) }

    fun moveStop(index: Int, delta: Int) = editStops { list ->
        val target = index + delta
        if (index in 1 until list.lastIndex && target in 1 until list.lastIndex) {
            list.add(target, list.removeAt(index))
        }
    }

    /** Moves any stop (start, intermediate, or destination) from [fromIndex] to [toIndex]. */
    fun moveStopTo(fromIndex: Int, toIndex: Int) = editStops { list ->
        if (fromIndex in list.indices && toIndex in list.indices && fromIndex != toIndex) {
            val moved = list.removeAt(fromIndex)
            list.add(toIndex, moved)
            // Start and destination are never pass-through points.
            list[0] = list[0].copy(passThrough = false)
            list[list.lastIndex] = list[list.lastIndex].copy(passThrough = false)
        }
    }

    fun togglePassThrough(index: Int) = editStops { list ->
        if (index in 1 until list.lastIndex) list[index] = list[index].copy(passThrough = !list[index].passThrough)
    }

    fun swapEnds() = editStops { list ->
        val first = list.first()
        list[0] = list.last().copy(passThrough = false)
        list[list.lastIndex] = first.copy(passThrough = false)
    }

    private fun editStops(edit: (MutableList<PlanStop>) -> Unit) {
        val m = _state.value.mapMode as? MapMode.Planning ?: return
        val list = m.stops.toMutableList().also(edit)
        _state.update { it.copy(mapMode = m.copy(stops = list)) }
        recalculate()
    }

    fun setTravelMode(mode: TravelMode) {
        val m = _state.value.mapMode as? MapMode.Planning ?: return
        _state.update { it.copy(mapMode = m.copy(mode = mode)) }
        viewModelScope.launch { graph.settings.setTravelMode(mode) }
        recalculate()
    }

    fun selectRoute(index: Int) {
        when (_state.value.mapMode) {
            is MapMode.Planning -> _state.update { s ->
                val cur = s.mapMode as? MapMode.Planning ?: return@update s
                if (index in cur.routes.indices) s.copy(mapMode = cur.copy(selected = index)) else s
            }
            is MapMode.Trip -> graph.navigation.switchRoute(index)
            else -> Unit
        }
    }

    /** Tap on a rendered shop, POI, landmark, park, peak, or building housenumber on the map. */
    fun onFeatureClick(feature: io.github.jeelnadaa.waypoint.core.map.TappedFeature) {
        val mode = _state.value.mapMode
        if (mode is MapMode.Trip) return // avoid distracting place sheets while actively driving
        val pin = Place(
            id = "poi:${feature.point.lat},${feature.point.lon}:${feature.name}",
            name = feature.name,
            point = feature.point,
            category = feature.category,
            subtitle = "%.5f, %.5f".format(feature.point.lat, feature.point.lon),
        )
        if (mode is MapMode.Planning) {
            addStop(pin)
        } else {
            selectPlace(pin)
        }
        viewModelScope.launch {
            val found = runCatching { graph.photon.reverse(feature.point) }.getOrNull() ?: return@launch
            val enriched = pin.copy(subtitle = found.subtitle.ifBlank { pin.subtitle })
            _state.update { s ->
                when (val m = s.mapMode) {
                    is MapMode.PlaceSelected -> if (m.place.id == pin.id) s.copy(mapMode = m.copy(place = enriched)) else s
                    is MapMode.Planning -> s.copy(mapMode = m.copy(stops = m.stops.map { st -> if (st.place?.id == pin.id) st.copy(place = enriched) else st }))
                    else -> s
                }
            }
        }
    }

    /** Tap on the map: selects an alternative route line if one is close enough at the current zoom. */
    fun onMapClick(point: GeoPoint) {
        val s = _state.value
        val zoom = s.visibleArea?.zoom ?: 14.0
        val metersPerPx = 156_543.03 * kotlin.math.cos(Math.toRadians(point.lat)) / Math.pow(2.0, zoom)
        val tol = (28.0 * metersPerPx).coerceIn(18.0, 2_500.0)
        when (val m = s.mapMode) {
            is MapMode.Planning -> {
                val hit = io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives.nearestAlternativeIndex(point, m.routes, m.selected, tol)
                if (hit != null) selectRoute(hit)
            }
            is MapMode.Trip -> {
                val nav = s.nav ?: return
                val list = listOf(nav.route) + nav.alternatives
                val hit = io.github.jeelnadaa.waypoint.core.nav.RouteAlternatives.nearestAlternativeIndex(point, list, 0, tol)
                if (hit != null) graph.navigation.switchRoute(hit)
            }
            else -> Unit
        }
    }

    fun recalculate() {
        routeJob?.cancel()
        routeJob = viewModelScope.launch {
            val m = _state.value.mapMode as? MapMode.Planning ?: return@launch
            _state.update { it.copy(mapMode = m.copy(loading = true, error = null)) }
            val here = player.value?.fix?.point ?: withContext(Dispatchers.Default) {
                kotlinx.coroutines.withTimeoutOrNull(8_000) { player.filterNotNull().map { it.fix?.point }.filterNotNull().first() }
            }
            val stops = m.stops.map { st ->
                val point = st.place?.point ?: here
                if (point == null) {
                    _state.update { s -> (s.mapMode as? MapMode.Planning)?.let { s.copy(mapMode = it.copy(loading = false, error = WAITING_FOR_GPS)) } ?: s }
                    return@launch
                }
                RouteStop(point, st.place?.name ?: "", st.passThrough)
            }
            val result = runCatching { graph.router.route(stops, m.mode, _state.value.settings?.units ?: Units.METRIC) }
            _state.update { s ->
                val cur = s.mapMode as? MapMode.Planning ?: return@update s
                result.fold(
                    onSuccess = { routes ->
                        s.copy(
                            mapMode = cur.copy(routes = routes, selected = 0, loading = false, error = null),
                            cameraRequest = routes.firstOrNull()?.let { CameraRequest.Fit(it.points, ++requestCounter) } ?: s.cameraRequest,
                            follow = FollowMode.NONE,
                        )
                    },
                    onFailure = { e -> s.copy(mapMode = cur.copy(loading = false, error = e.message ?: e.javaClass.simpleName)) },
                )
            }
        }
    }

    fun startTrip() {
        val m = _state.value.mapMode as? MapMode.Planning ?: return
        val route = m.routes.getOrNull(m.selected) ?: return
        val alternatives = m.routes.filterIndexed { i, _ -> i != m.selected }
        val here = player.value?.fix?.point ?: route.points.first()
        val stops = m.stops.map { RouteStop(it.place?.point ?: here, it.place?.name.orEmpty(), it.passThrough) }
        viewModelScope.launch {
            graph.trips.start(route, stops, m.mode, alternatives)
            _state.update { it.copy(mapMode = MapMode.Trip(m.stops), follow = FollowMode.HEADING_UP) }
        }
    }

    fun endTrip() {
        graph.trips.end()
        _state.update { it.copy(mapMode = MapMode.Browse, follow = FollowMode.FOLLOW) }
    }

    /** A trip started, ended or updated elsewhere (e.g. addStop on Android Auto) keeps the phone trip UI synced. */
    private fun tripSync(s: AppUiState, nav: io.github.jeelnadaa.waypoint.navigation.NavState?): AppUiState {
        if (nav == null) return if (s.mapMode is MapMode.Trip) s.copy(mapMode = MapMode.Browse, follow = FollowMode.FOLLOW) else s
        val existing = s.mapMode as? MapMode.Trip
        val expectedStopCount = nav.remainingStops.size + nav.stopsDone
        val needsStopsSync = existing == null || existing.stops.size - 1 != expectedStopCount
        if (!needsStopsSync) return s
        val doneStops = existing?.stops?.drop(1)?.take(nav.stopsDone).orEmpty().let { kept ->
            if (kept.size == nav.stopsDone) kept else List(nav.stopsDone) { idx -> PlanStop(Place("done#$idx", "", nav.route.points.first())) }
        }
        val activeStops = nav.remainingStops.mapIndexed { i, st -> PlanStop(Place("trip#$i:${st.name}", st.name, st.point), st.passThrough) }
        return s.copy(
            mapMode = MapMode.Trip(listOf(PlanStop(null)) + doneStops + activeStops, hud = existing?.hud ?: false),
            follow = if (existing == null) FollowMode.HEADING_UP else s.follow,
        )
    }

    fun toggleHud() = _state.update { s -> (s.mapMode as? MapMode.Trip)?.let { s.copy(mapMode = it.copy(hud = !it.hud)) } ?: s }

    fun toggleMute() {
        graph.setMuted(!graph.muted.value)
    }

    // --- Voices -------------------------------------------------------------------------------------

    /** The voice to use: the world's own when "voice follows world" is on, else the chosen one (null = phone TTS). */
    suspend fun activeVoicePack(): io.github.jeelnadaa.waypoint.core.voice.VoicePack? {
        val s = _state.value
        return graph.trips.voiceFor(s.settings ?: return null, s.theme)
    }

    fun chooseVoice(id: String) = viewModelScope.launch {
        graph.settings.setVoice(id)
        graph.settings.setVoiceFollowsTheme(false)
    }

    /** Plays a short sample line of a voice (or the phone voice). */
    fun previewVoice(packId: String?) = viewModelScope.launch {
        val pack = graph.voices.byId(packId)
        val d = io.github.jeelnadaa.waypoint.core.voice.VoiceDirector(pack, _state.value.tokens.lexicon, _state.value.settings?.units ?: Units.METRIC)
        d.utteranceFor(io.github.jeelnadaa.waypoint.core.nav.GuidanceEvent(io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType.DEPART))?.let(graph.voicePlayer::say)
    }

    // --- Offline ------------------------------------------------------------------------------------

    val offline get() = graph.offline

    // --- Updates ------------------------------------------------------------------------------------

    fun checkForUpdate(silent: Boolean = false) {
        if (_state.value.update is UpdateUi.Checking || _state.value.update is UpdateUi.Downloading) return
        viewModelScope.launch {
            if (!silent) _state.update { it.copy(update = UpdateUi.Checking) }
            val result = runCatching { graph.updates.check() }
            _state.update { s ->
                s.copy(update = result.fold(
                    onSuccess = { u -> if (u != null) UpdateUi.Available(u) else if (silent) UpdateUi.Idle else UpdateUi.UpToDate },
                    onFailure = { e -> if (silent) UpdateUi.Idle else UpdateUi.Failed(e.message ?: "network error") },
                ))
            }
            val available = _state.value.update as? UpdateUi.Available
            if (available != null && _state.value.settings?.autoDownloadUpdates == true && isUnmeteredNetwork()) downloadUpdate()
        }
    }

    fun downloadUpdate() {
        val u = when (val s = _state.value.update) {
            is UpdateUi.Available -> s.update
            else -> return
        }
        viewModelScope.launch {
            _state.update { it.copy(update = UpdateUi.Downloading(u, 0f)) }
            val result = runCatching {
                graph.updates.download(u, graph.updateFile) { p -> _state.update { it.copy(update = UpdateUi.Downloading(u, p)) } }
            }
            _state.update { it.copy(update = result.fold({ UpdateUi.Ready(u) }, { e -> UpdateUi.Failed(e.message ?: "download failed") })) }
        }
    }

    /** Never interrupts an active trip (SPEC.md §8). */
    fun installUpdate(): Boolean {
        if (_state.value.mapMode is MapMode.Trip) return false
        if (!graph.installer.canInstall()) {
            getApplication<Application>().startActivity(graph.installer.permissionIntent())
            return false
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { graph.installer.install(graph.updateFile) }
                .onFailure { e -> _state.update { it.copy(update = UpdateUi.Failed(e.message ?: "install failed")) } }
        }
        return true
    }

    // --- Connectivity -------------------------------------------------------------------------------

    private fun watchConnectivity() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun online() = cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        _state.update { it.copy(online = online()) }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = _state.update { it.copy(online = true) }
            override fun onLost(network: Network) = _state.update { it.copy(online = online()) }
        }
        try { cm.registerDefaultNetworkCallback(callback) } catch (_: Exception) { }
        addCloseable { try { cm.unregisterNetworkCallback(callback) } catch (_: Exception) { } }
    }

    private fun isUnmeteredNetwork(): Boolean {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
    }

    // --- Search -------------------------------------------------------------------------------------

    val photon get() = graph.photon
    val hybridSearch get() = graph.hybridSearch
    val placesRepo get() = graph.places

    companion object {
        const val WAITING_FOR_GPS = "waiting-for-gps"
    }
}
