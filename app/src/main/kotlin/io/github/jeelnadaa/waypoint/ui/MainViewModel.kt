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
import io.github.jeelnadaa.waypoint.core.model.PlusCode
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import io.github.jeelnadaa.waypoint.core.model.RouteStop
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.StopOrder
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.SharedPlace
import io.github.jeelnadaa.waypoint.core.model.TravelMode
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import io.github.jeelnadaa.waypoint.core.search.PlaceAhead
import io.github.jeelnadaa.waypoint.core.search.PlaceCategory
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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
    private var pendingShare: String? = null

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
                    // Like every map app: open where you are. The last view only fills the time until GPS answers.
                    follow = FollowMode.FOLLOW,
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
            if (_state.value.screen == Screen.Map) pendingShare?.let { pendingShare = null; openShared(it) }
        }
        graph.settings.settings.onEach { s -> _state.update { it.copy(settings = s) } }.launchIn(viewModelScope)
        graph.places.state.onEach { p ->
            val sorted = p.saved.sortedWith(compareBy<SavedPlace> { it.kind.ordinal }.thenBy { it.name.lowercase() })
            _state.update { it.copy(saved = sorted, recents = p.recents) }
        }.launchIn(viewModelScope)
        cameraSnapshots.filterNotNull().debounce(1_500).onEach { graph.settings.saveCamera(it) }.launchIn(viewModelScope)
        graph.navigation.state.onEach { n -> _state.update { tripSync(it.copy(nav = n), n) } }.launchIn(viewModelScope)
        graph.trafficSigns.incidents.onEach { i -> _state.update { it.copy(incidents = i) } }.launchIn(viewModelScope)
        graph.locationQuality.changes().onEach { checkPosition() }.launchIn(viewModelScope)
        graph.muted.onEach { m -> _state.update { it.copy(muted = m) } }.launchIn(viewModelScope)
        graph.voicePlayer.phoneCanSpeak.onEach { c -> _state.update { it.copy(phoneCanSpeak = c) } }.launchIn(viewModelScope)
        graph.voicePlayer.speaking.onEach { u -> _state.update { it.copy(subtitle = u) } }.launchIn(viewModelScope)
        graph.settings.settings.onEach { graph.currentUnits = it.units }.launchIn(viewModelScope)
        graph.settings.settings.map { it.fogOnMap }.distinctUntilChanged().onEach { refreshExplored() }.launchIn(viewModelScope)
        viewModelScope.launch { _state.update { it.copy(voices = graph.voices.all()) } }
        graph.packs.state.onEach { p -> _state.update { it.copy(packs = p) } }.launchIn(viewModelScope)
        graph.routingAreas.state.onEach { a -> _state.update { it.copy(routingAreas = a) } }.launchIn(viewModelScope)
        graph.tiles.state.onEach { t -> _state.update { it.copy(tiles = t) } }.launchIn(viewModelScope)
        graph.searchAreas.state.onEach { a -> _state.update { it.copy(searchAreas = a) } }.launchIn(viewModelScope)
        combine(
            graph.settings.settings.map { it.mapAppearance }.distinctUntilChanged(),
            // Dusk can come in the middle of a trip.
            player.map { p -> io.github.jeelnadaa.waypoint.core.themes.SunTimes.isNight(System.currentTimeMillis(), p?.fix?.point) }.distinctUntilChanged(),
        ) { appearance, _ -> appearance }.onEach { appearance ->
            _state.update { it.copy(mapIsNight = resolveNight(appearance, player.value?.fix?.point)) }
        }.launchIn(viewModelScope)
        graph.packsChanged.onEach { kind -> reloadPacks(kind) }.launchIn(viewModelScope)
        graph.worldPicked.onEach { id -> if (_state.value.ready && _state.value.theme?.id != id) selectWorld(id, finish = false) }.launchIn(viewModelScope)
        viewModelScope.launch {
            graph.game.init()
            graph.game.progress.collect { p -> _state.update { it.copy(progress = p, exploredCells = graph.game.cells.size) } }
        }
        watchConnectivity()
        viewModelScope.launch {
            val open = withContext(Dispatchers.IO) { graph.tripMemory.load() }
            if (open != null && !graph.navigation.active) _state.update { it.copy(openTrip = open) }
        }
        _state.map { s -> Pair(s.saved.map { it.kind }.toSet(), s.tokens.lexicon) }.distinctUntilChanged()
            .onEach { withContext(Dispatchers.IO) { AppShortcuts.publish(getApplication(), _state.value.saved, it.second) } }.launchIn(viewModelScope)
        if (!BuildConfig.DEBUG) { checkForUpdate(silent = true); updatePacks(); checkData() }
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
    fun refreshTiles() = graph.tiles.refresh(now = true)
    fun downloadTiles(files: List<io.github.jeelnadaa.waypoint.core.map.TileFile>) = graph.tiles.download(files)
    fun stopTiles() = graph.tiles.stop()
    fun removeOfflineMap(id: String) = graph.tiles.removeMap(id)
    fun removeBuildings() = graph.tiles.removeBuildings()

    /** Map, buildings, roads and places of a country: whatever of it is not on the phone yet. */
    fun downloadCountry(id: String) {
        graph.tiles.download(io.github.jeelnadaa.waypoint.ui.settings.OfflineCountry.files(graph.tiles.state.value, id))
        graph.routingAreas.state.value.entries.firstOrNull { it.area.id == id && it.progress == null && (!it.installed || it.updateAvailable) }?.let(::installRoutingArea)
        graph.searchAreas.state.value.entries.firstOrNull { it.area.id == id && it.progress == null && (!it.installed || it.updateAvailable) }?.let(::installSearchArea)
    }

    private var dataCheckedAt = 0L

    /** Asks for the newest lists of maps, buildings, roads, places, worlds and voices; not more than once an hour unless [now]. */
    fun checkData(now: Boolean = false) {
        val time = android.os.SystemClock.elapsedRealtime()
        if (!now && dataCheckedAt != 0L && time - dataCheckedAt < CHECK_DATA_MS) return
        dataCheckedAt = time
        refreshTiles()
        refreshRoutingAreas()
        refreshSearchAreas()
        refreshPacks()
    }

    /** Brings everything that was downloaded up to date, in both editions: this is data, not the app. */
    fun updateData() {
        graph.tiles.state.value.updates.takeIf { it.isNotEmpty() }?.let(graph.tiles::download)
        graph.routingAreas.state.value.entries.filter { it.updateAvailable && it.progress == null }.forEach(::installRoutingArea)
        graph.searchAreas.state.value.entries.filter { it.updateAvailable && it.progress == null }.forEach(::installSearchArea)
        graph.packs.state.value.entries.filter { it.updateAvailable && it.progress == null }.forEach(::installPack)
    }

    /** From a banner: on mobile data first to the screen that says what it costs. */
    fun updateDataFromBanner() = if (onMeteredNetwork()) open(Screen.Offline) else updateData()

    fun updateDataLater() { viewModelScope.launch { graph.settings.setUpdatesLater(_state.value.dataUpdates.maps.key) } }

    /** Free room for downloads, and whether the connection costs money. */
    fun freeBytes(): Long = getApplication<Application>().filesDir.usableSpace
    fun onMeteredNetwork(): Boolean = _state.value.online && !isUnmeteredNetwork()

    fun installPack(entry: io.github.jeelnadaa.waypoint.core.packs.PackEntry) { graph.packs.install(entry.info) }
    fun removePack(kind: io.github.jeelnadaa.waypoint.core.packs.PackKind, id: String) {
        graph.packs.remove(kind, id)
        // The voice in use is gone: the world's own takes over instead of a choice that points nowhere.
        if (kind == io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE && _state.value.settings?.voiceId == id) viewModelScope.launch { graph.settings.setVoice(null) }
    }

    private fun reloadPacks(kind: io.github.jeelnadaa.waypoint.core.packs.PackKind) = viewModelScope.launch {
        when (kind) {
            io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE -> _state.update { it.copy(voices = graph.voices.all()) }
            io.github.jeelnadaa.waypoint.core.packs.PackKind.THEME -> {
                val packs = graph.themes.all()
                tokenCache.clear() // an update may have brought new colours
                packs.forEach { tokensFor(it) }
                _state.update { s ->
                    val now = packs.firstOrNull { it.id == s.theme?.id }
                    s.copy(themes = packs, tokensByTheme = tokenCache.toMap(), theme = now ?: s.theme, tokens = now?.let { tokenCache[it.id] } ?: s.tokens)
                }
            }
        }
    }

    fun open(screen: Screen) {
        _state.update { it.copy(screen = screen) }
        refreshExplored()
        val p = graph.packs.state.value
        if ((screen == Screen.Voices || screen is Screen.WorldPicker || screen == Screen.Settings) && (p.entries.isEmpty() || p.catalogError != null) && !p.loading) refreshPacks()
        val sa = graph.searchAreas.state.value
        if (screen is Screen.Search && (sa.entries.isEmpty() || sa.catalogError != null) && !sa.loading) refreshSearchAreas()
        // What is on the phone says nothing about what is new: here the lists are always asked for again.
        if (screen == Screen.Offline) checkData(now = true)
        if (screen == Screen.Settings) checkData()
    }

    fun back(): Boolean {
        val s = _state.value
        when {
            s.calibration != null && s.screen == Screen.Map -> closeCalibration()
            s.quickOpen -> showQuick(false)
            s.stopsOpen && s.screen == Screen.Map -> showStops(false)
            s.screen is Screen.WorldPicker && s.screen.firstRun -> return false
            s.screen !is Screen.Map -> {
                _state.update { it.copy(screen = if (it.screen == Screen.Offline || it.screen == Screen.Voices || it.screen is Screen.WorldPicker) Screen.Settings else Screen.Map) }
                refreshExplored()
            }
            s.mapMode is MapMode.Trip && s.mapMode.hud -> toggleHud()
            s.mapMode is MapMode.Trip -> endTrip()
            s.mapMode is MapMode.Planning && s.mapMode.choosing != null -> chooseOnMap(null)
            s.mapMode is MapMode.Planning -> {
                routeJob?.cancel()
                val dest = s.mapMode.destination
                _state.update { it.copy(mapMode = if (dest != null) MapMode.PlaceSelected(dest) else MapMode.Browse) }
            }
            s.mapMode is MapMode.PlaceSelected -> _state.update { it.copy(mapMode = s.mapMode.from ?: MapMode.Browse, details = null) }
            s.mapMode is MapMode.Results -> _state.update { it.copy(mapMode = MapMode.Browse) }
            else -> return false
        }
        return true
    }

    fun showQuick(on: Boolean) {
        _state.update { it.copy(quickOpen = on) }
        val p = graph.packs.state.value
        if (on && (p.entries.isEmpty() || p.catalogError != null) && !p.loading) refreshPacks()
    }

    private var calibrationJob: Job? = null

    /** Forgets what the GPS and the compass said so far and finds the position again; a trip is matched to the road anew. */
    fun recalibrate() {
        calibrationJob?.cancel()
        _state.update { it.copy(calibration = Calibration.RUNNING, quickOpen = false, screen = Screen.Map, follow = if (it.follow == FollowMode.NONE) FollowMode.FOLLOW else it.follow) }
        calibrationJob = viewModelScope.launch {
            val old = player.value?.fix
            graph.navigation.rematch()
            graph.locationSource.recalibrate()
            val good = kotlinx.coroutines.withTimeoutOrNull(CALIBRATION_MS) {
                player.filterNotNull().first { p -> p.fix.let { it != null && it.timeMs != old?.timeMs && it.accuracyMeters <= Calibration.GOOD_M } }
            }
            _state.update { if (it.calibration == null) it else it.copy(calibration = if (good != null) Calibration.DONE else Calibration.WEAK) }
        }
    }

    fun closeCalibration() {
        calibrationJob?.cancel()
        _state.update { it.copy(calibration = null) }
    }

    /** The world or voice tapped last while it was still downloading: it comes on as soon as it is here. */
    private var wantedPack: String? = null

    /** Downloads a world or voice and switches to it, also in the middle of a trip. */
    fun getAndUse(entry: io.github.jeelnadaa.waypoint.core.packs.PackEntry) {
        wantedPack = entry.info.key
        viewModelScope.launch {
            graph.packs.install(entry.info).join()
            if (wantedPack != entry.info.key || graph.packs.state.value.find(entry.info.kind, entry.info.id)?.installed != true) return@launch
            wantedPack = null
            when (entry.info.kind) {
                io.github.jeelnadaa.waypoint.core.packs.PackKind.THEME -> selectWorld(entry.info.id, finish = false)
                io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE -> chooseVoice(entry.info.id)
            }
        }
    }

    /** Worlds and voices already on the phone get their new versions by themselves on Wi-Fi. */
    private fun updatePacks() = viewModelScope.launch {
        if (graph.settings.settings.first().autoDownloadUpdates && isUnmeteredNetwork()) graph.packs.updateInstalled()
    }

    // --- Trip: stops, going on, the small window -------------------------------------------------------

    fun showStops(on: Boolean) = _state.update { it.copy(stopsOpen = on) }

    fun removeTripStop(stop: RouteStop) = changeTrip { here, units -> graph.trips.removeStop(stop, here, units) }

    fun moveTripStop(stop: RouteStop, by: Int) = changeTrip { here, units -> graph.trips.moveStop(stop, by, here, units) }

    private fun changeTrip(change: suspend (GeoPoint?, Units) -> String?) {
        if (_state.value.stopsBusy) return
        _state.update { it.copy(stopsBusy = true) }
        viewModelScope.launch {
            try {
                val problem = change(player.value?.fix?.point, _state.value.settings?.units ?: Units.METRIC)
                if (!problem.isNullOrEmpty()) say(io.github.jeelnadaa.waypoint.R.string.stops_failed, problem)
            } finally {
                _state.update { it.copy(stopsBusy = false) }
            }
        }
    }

    /** Goes on with a trip that was cut short, from where the phone is now. */
    fun resumeTrip() {
        val open = _state.value.openTrip ?: return
        val stops = listOf(PlanStop(null)) + open.routeStops.mapIndexed { i, s -> PlanStop(Place("trip#$i:${s.name}", s.name, s.point), s.passThrough) }
        _state.update { it.copy(openTrip = null, mapMode = MapMode.Planning(stops, open.mode), screen = Screen.Map) }
        recalculate()
        val route = routeJob
        viewModelScope.launch {
            route?.join()
            // Changed by hand or without a route meanwhile: then it is an ordinary plan.
            val m = _state.value.mapMode as? MapMode.Planning ?: return@launch
            if (m.stops == stops && m.routes.isNotEmpty() && m.error == null) startTrip()
        }
    }

    fun forgetTrip() {
        _state.update { it.copy(openTrip = null) }
        viewModelScope.launch(Dispatchers.IO) { graph.tripMemory.clear() }
    }

    fun setFloating(on: Boolean) = _state.update { it.copy(floating = on) }

    fun setFloatingTrip(on: Boolean) = viewModelScope.launch { graph.settings.setFloatingTrip(on) }

    // --- Backup of saved places ---------------------------------------------------------------------------

    fun exportPlaces(to: android.net.Uri) = viewModelScope.launch {
        val saved = graph.places.saved.first()
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openOutputStream(to, "wt")!!.use { it.write(io.github.jeelnadaa.waypoint.core.data.PlacesBackup.write(saved).encodeToByteArray()) }
            }.isSuccess
        }
        say(if (ok) io.github.jeelnadaa.waypoint.R.string.backup_done else io.github.jeelnadaa.waypoint.R.string.backup_failed)
    }

    fun importPlaces(from: android.net.Uri) = viewModelScope.launch {
        val incoming = withContext(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openInputStream(from)!!.use { s ->
                    // Real files are a few hundred kilobytes; a film picked by mistake must not fill the memory.
                    val bytes = s.readNBytesUpTo(MAX_BACKUP_BYTES)
                    io.github.jeelnadaa.waypoint.core.data.PlacesBackup.read(bytes.decodeToString())
                }
            }.getOrNull()
        }
        if (incoming == null) say(io.github.jeelnadaa.waypoint.R.string.restore_unknown)
        else say(io.github.jeelnadaa.waypoint.R.string.restore_done, graph.places.addAll(incoming))
    }

    private fun java.io.InputStream.readNBytesUpTo(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (out.size() < max) {
            val n = read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    // --- Worlds -------------------------------------------------------------------------------------

    fun selectWorld(id: String, finish: Boolean) {
        wantedPack = null
        viewModelScope.launch {
            val pack = graph.themes.byId(id)
            val tokens = tokensFor(pack)
            _state.update { it.copy(theme = pack, tokens = tokens, screen = if (finish) Screen.Map else it.screen) }
            graph.settings.setTheme(pack.id)
            graph.fetchVoice()
        }
    }

    // --- Settings -----------------------------------------------------------------------------------

    fun setUnits(units: Units) = viewModelScope.launch { graph.settings.setUnits(units) }
    fun setAutoUpdates(on: Boolean) = viewModelScope.launch { graph.settings.setAutoDownloadUpdates(on) }
    fun setMapAppearance(appearance: io.github.jeelnadaa.waypoint.core.data.MapAppearance) {
        viewModelScope.launch { graph.settings.setMapAppearance(appearance) }
        _state.update { it.copy(mapIsNight = resolveNight(appearance, player.value?.fix?.point)) }
    }
    fun setSatellite(on: Boolean) {
        viewModelScope.launch { graph.settings.setSatellite(on) }
        if (on && graph.tomTomKey() == null) needKey()
    }

    fun setRouteOptions(o: io.github.jeelnadaa.waypoint.core.model.RouteOptions) {
        _state.update { s -> s.copy(settings = s.settings?.copy(routeOptions = o)) }
        viewModelScope.launch {
            graph.setRouteOptions(o)
            recalculate()
        }
    }

    private fun needKey() = _state.update { it.copy(message = getApplication<Application>().getString(io.github.jeelnadaa.waypoint.R.string.traffic_key_needed)) }

    fun setTrafficEnabled(on: Boolean) {
        viewModelScope.launch { graph.settings.setTrafficEnabled(on) }
        graph.trafficSigns.clear()
        if (on && graph.tomTomKey() == null) needKey()
    }
    fun setTrafficApiKey(key: String) = viewModelScope.launch { graph.settings.setTrafficApiKey(key) }

    fun effectiveTrafficKey(settings: io.github.jeelnadaa.waypoint.core.data.Settings?): String? = graph.tomTomKey(settings)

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
        if (uriString.startsWith("http", ignoreCase = true)) return openShared(uriString)
        if (!_state.value.ready) {
            pendingGeoUri = uriString
            return
        }
        AppShortcuts.parse(uriString)?.let { return openShortcut(it) }
        val target = io.github.jeelnadaa.waypoint.core.model.GeoUriParser.parse(uriString) ?: return
        when (target) {
            is io.github.jeelnadaa.waypoint.core.model.GeoTarget.Point -> {
                val pin = Place(
                    id = "geo:${target.point.lat},${target.point.lon}",
                    name = target.label.orEmpty(),
                    point = target.point,
                )
                selectPlace(pin)
            }
            is io.github.jeelnadaa.waypoint.core.model.GeoTarget.Query ->
                open(Screen.Search(SearchTarget.DESTINATION, initialQuery = target.query))
        }
    }

    /** From the app icon: nothing that is running is thrown away for it. */
    private fun openShortcut(target: AppShortcuts.Target) {
        if (graph.navigation.active) return
        viewModelScope.launch {
            _state.update { it.copy(screen = Screen.Map) }
            when (target) {
                is AppShortcuts.Target.Go -> graph.places.saved.first().firstOrNull { it.kind == target.kind }?.let { planTo(placeOf(it)) }
                is AppShortcuts.Target.Find -> showCategory(target.category)
            }
        }
    }

    private var sharedJob: Job? = null

    /** Text or a link shared from another app: a map link, coordinates, a Plus Code, or just words. */
    fun openShared(text: String?) {
        val raw = text?.trim().orEmpty()
        if (raw.isEmpty()) return
        if (!_state.value.ready) {
            pendingShare = raw
            return
        }
        sharedJob?.cancel()
        sharedJob = viewModelScope.launch {
            val shared = SharedPlace.parse(raw)
            if (shared is SharedPlace.Link) say(io.github.jeelnadaa.waypoint.R.string.link_opening)
            when (val found = placeFrom(shared)) {
                is Found.At -> {
                    val driving = _state.value.nav?.let { it.guidance?.arrived != true } == true
                    if (driving) {
                        addStop(found.place)
                    } else {
                        if (_state.value.nav != null) endTrip()
                        dismissMessage()
                        selectPlace(found.place)
                        _state.update { it.copy(screen = Screen.Map) }
                    }
                }
                is Found.Words -> {
                    dismissMessage()
                    openSearch(found.query)
                }
                null -> if (shared == null && "://" !in raw) openSearch(raw.lines().first().take(100)) else say(io.github.jeelnadaa.waypoint.R.string.link_failed)
            }
        }
    }

    private fun openSearch(query: String) = open(Screen.Search(if (_state.value.nav != null) SearchTarget.STOP else SearchTarget.DESTINATION, query))

    private fun say(text: Int, vararg args: Any) = _state.update { it.copy(message = getApplication<Application>().getString(text, *args)) }

    sealed interface Found {
        data class At(val place: Place) : Found
        data class Words(val query: String) : Found
    }

    /** The place a pasted text means; null when it is ordinary words or cannot be found out. */
    suspend fun placeFrom(shared: SharedPlace?): Found? = when (shared) {
        null -> null
        is SharedPlace.At -> pin(shared.point, shared.label)
        is SharedPlace.Named -> Found.Words(shared.query)
        is SharedPlace.Link -> graph.links.resolve(shared)?.takeIf { it !is SharedPlace.Link }?.let { placeFrom(it) }
        is SharedPlace.ShortCode -> {
            val here = player.value?.fix?.point ?: _state.value.visibleArea?.center
            // Without its town a short code could be anywhere: better nothing than the wrong place.
            val near = if (shared.area.isBlank()) here else graph.hybridSearch.locate(shared.area, here, _state.value.online)
            PlusCode.decode(shared.code, near)?.let { pin(it, shared.code) }
        }
    }

    private fun pin(p: GeoPoint, label: String) = Found.At(
        Place(id = "geo:${p.lat},${p.lon}", name = label.ifBlank { getApplication<Application>().getString(io.github.jeelnadaa.waypoint.R.string.shared_pin) }, point = p),
    )

    // --- Location & map ------------------------------------------------------------------------------

    fun onLocationPermission(granted: Boolean) {
        locationGranted.value = granted
        _state.update { it.copy(locationGranted = granted) }
        checkPosition()
    }

    private var positionJob: Job? = null

    /** Looks for phone settings that spoil the position: when the app comes to the front and when one is changed. */
    fun checkPosition() {
        positionJob?.cancel()
        positionJob = viewModelScope.launch {
            val problem = graph.locationQuality.problem()
            _state.update { it.copy(positionProblem = problem) }
        }
    }

    fun forgetOwnPace() {
        viewModelScope.launch { graph.forgetOwnPace() }
    }

    fun keepGpsAlone() {
        viewModelScope.launch { graph.settings.setGpsAlone(true) }
    }

    fun onCameraIdle(area: VisibleArea) {
        _state.update { it.copy(visibleArea = area) }
        cameraSnapshots.value = CameraSnapshot(area.center, area.zoom)
        refreshExplored()
        refreshPlaces(area)
        refreshIncidents(area)
    }

    private var placesJob: Job? = null
    private var placesBox: VisibleArea? = null
    /** What the map shows from the database, by id, so a tap opens the full record. */
    private var shownPlaces: Map<String, Place> = emptyMap()

    private fun padded(a: VisibleArea, by: Double): VisibleArea {
        val lat = (a.north - a.south) * by
        val lon = (a.east - a.west) * by
        return a.copy(south = a.south - lat, west = a.west - lon, north = a.north + lat, east = a.east + lon)
    }

    private fun VisibleArea.covers(a: VisibleArea) = a.south >= south && a.north <= north && a.west >= west && a.east <= east

    /** Loads a little more than the screen, so driving and small pans need no new query. */
    private fun refreshPlaces(area: VisibleArea) {
        val have = placesBox
        if (have != null && have.covers(area) && kotlin.math.abs(have.zoom - area.zoom) < 0.5) return
        val box = padded(area, 0.35)
        placesBox = box
        placesJob?.cancel()
        placesJob = viewModelScope.launch {
            val found = graph.hybridSearch.onMap(io.github.jeelnadaa.waypoint.core.search.GeoBox(box.south, box.west, box.north, box.east), area.zoom)
            shownPlaces = found.associate { it.place.id to it.place }
            _state.update { s -> s.copy(mapPlaces = found.map { it.place.toMapPlace(it.rank) }) }
        }
    }

    private fun refreshIncidents(area: VisibleArea) {
        if (_state.value.settings?.trafficEnabled == true && graph.tomTomKey() != null) graph.trafficSigns.lookAt(area)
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
            placeInPlan(pin)
        } else if (mode !is MapMode.Trip) {
            selectPlace(pin)
        }
        viewModelScope.launch {
            val found = runCatching { graph.photon.reverse(point) }.getOrNull()
            val named = pin.copy(name = found?.name ?: "", subtitle = found?.subtitle.orEmpty(), osm = found?.osm ?: 0, category = found?.category.orEmpty(), icon = found?.icon.orEmpty())
            _state.update { s ->
                when (val m = s.mapMode) {
                    is MapMode.PlaceSelected -> if (m.place.id == pin.id) s.copy(mapMode = m.copy(place = named)) else s
                    is MapMode.Planning -> s.copy(mapMode = m.copy(stops = m.stops.map { st -> if (st.place?.id == pin.id) st.copy(place = named) else st }))
                    else -> s
                }
            }
        }
    }

    private var detailsJob: Job? = null

    fun selectPlace(place: Place, savedId: String? = null) {
        _state.update { s ->
            val from = s.mapMode as? MapMode.Results ?: (s.mapMode as? MapMode.PlaceSelected)?.from
            s.copy(mapMode = MapMode.PlaceSelected(place, savedId, from), screen = Screen.Map, details = null)
        }
        requestCamera { CameraRequest.Center(place.point, null, it) }
        // Fills the page in as answers arrive: the phone's own database, then the address, then opening hours.
        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            var p = place
            fun show(next: Place) {
                p = next
                _state.update { s ->
                    val m = s.mapMode as? MapMode.PlaceSelected
                    if (m?.place?.id == place.id) s.copy(mapMode = m.copy(place = next)) else s
                }
            }
            if (p.name.isNotBlank()) show(graph.hybridSearch.enrich(p))
            if (p.subtitle.isBlank() && !p.id.startsWith("pin:")) runCatching { graph.photon.reverse(p.point) }.getOrNull()?.let { found ->
                show(p.copy(
                    name = p.name.ifBlank { found.name },
                    subtitle = listOf(found.name.takeIf { p.name.isNotBlank() && it != p.name }.orEmpty(), found.subtitle).filter { it.isNotBlank() }.joinToString(", "),
                ))
            }
            if (p.osm != 0L) {
                val details = runCatching { graph.details.lookup(p.osm) }.getOrNull() ?: return@launch
                _state.update { s -> if ((s.mapMode as? MapMode.PlaceSelected)?.place?.id == place.id) s.copy(details = details) else s }
            }
        }
        if (savedId == null && place.name.isNotBlank()) viewModelScope.launch { graph.places.addRecent(place) }
    }

    fun selectSaved(saved: SavedPlace) = selectPlace(placeOf(saved), savedId = saved.id)

    fun placeOf(saved: SavedPlace) = Place(id = "saved:${saved.id}", name = nameOf(saved), point = saved.point, subtitle = saved.address)

    private fun nameOf(s: SavedPlace) = if (s.kind == SavedPlaceKind.PARKED) getApplication<Application>().getString(io.github.jeelnadaa.waypoint.R.string.parked_car) else s.name

    // --- Results on the map ------------------------------------------------------------------------

    private var resultsJob: Job? = null

    /** All places of a kind around the player (or around the middle of the map without a position). */
    fun showCategory(category: PlaceCategory, area: Place? = null) {
        val near = area?.point ?: player.value?.fix?.point ?: _state.value.visibleArea?.center ?: _state.value.settings?.lastCamera?.center ?: return
        loadCategory(category, near, fit = true, area = area)
    }

    /** The same search again where the map is now. */
    fun searchHere() {
        val m = _state.value.mapMode as? MapMode.Results ?: return
        val center = _state.value.visibleArea?.center ?: return
        if (m.category != null) loadCategory(m.category, center, fit = false) else open(Screen.Search(SearchTarget.DESTINATION, m.query))
    }

    private fun loadCategory(category: PlaceCategory, near: GeoPoint, fit: Boolean, area: Place? = null) {
        _state.update { it.copy(screen = Screen.Map, mapMode = MapMode.Results(category = category, near = near, loading = true, area = area)) }
        resultsJob?.cancel()
        resultsJob = viewModelScope.launch {
            val r = graph.hybridSearch.nearby(category, near, onlineAllowed = _state.value.online)
            _state.update { s ->
                val m = s.mapMode as? MapMode.Results
                if (m?.category == category) s.copy(mapMode = m.copy(places = r.places, loading = false, failed = r.onlineFailed)) else s
            }
            loadHours(r.places)
            if (fit && r.places.isNotEmpty()) requestCamera { CameraRequest.Fit(listOf(near) + r.places.take(10).map { it.point }, it) }
        }
    }

    /** Opening hours for the whole list in one request. Nothing is shown where they are not known. */
    private fun loadHours(places: List<Place>) {
        val ids = places.map { it.osm }.filter { it != 0L }
        if (ids.isEmpty() || !_state.value.online) return
        viewModelScope.launch {
            val hours = runCatching { graph.details.hours(ids) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return@launch
            _state.update { s ->
                val m = s.mapMode as? MapMode.Results
                if (m != null && m.places == places) s.copy(mapMode = m.copy(hours = places.mapNotNull { p -> hours[p.osm]?.let { p.id to it } }.toMap())) else s
            }
        }
    }

    fun setOpenOnly(on: Boolean) = _state.update { s -> (s.mapMode as? MapMode.Results)?.let { s.copy(mapMode = it.copy(openOnly = on)) } ?: s }

    /** Places of a kind on the way of the trip or the plan, in driving order; null without a route. */
    suspend fun placesAhead(category: PlaceCategory): List<PlaceAhead>? {
        val s = _state.value
        val nav = s.nav
        val (points, from) = when (val m = s.mapMode) {
            is MapMode.Trip -> (nav?.route?.points ?: return null) to (nav.guidance?.progress?.distanceAlong ?: 0.0)
            is MapMode.Planning -> (m.routes.getOrNull(m.selected)?.points ?: return null) to 0.0
            else -> return null
        }
        if (points.size < 2) return null
        return graph.hybridSearch.along(category, RoadLine(points), from, s.online)
    }

    fun showResults(query: String, places: List<Place>) {
        val near = _state.value.visibleArea?.center ?: places.first().point
        _state.update { it.copy(screen = Screen.Map, mapMode = MapMode.Results(query = query, near = near, places = places)) }
        requestCamera { CameraRequest.Fit(places.map { it.point }, it) }
        loadHours(places)
    }

    fun savePlace(place: Place, name: String, kind: SavedPlaceKind) = viewModelScope.launch {
        val saved = graph.places.save(name, place, kind)
        _state.update { s -> (s.mapMode as? MapMode.PlaceSelected)?.let { s.copy(mapMode = it.copy(savedId = saved.id)) } ?: s }
    }

    fun renameSaved(id: String, name: String) = viewModelScope.launch { graph.places.rename(id, name) }
    fun deleteSaved(id: String) = viewModelScope.launch { graph.places.delete(id) }

    // --- Route planning ---------------------------------------------------------------------------

    fun planTo(place: Place) {
        // Back to the parked car is a walk.
        val parked = _state.value.saved.any { it.kind == SavedPlaceKind.PARKED && place.id == "saved:${it.id}" }
        val mode = if (parked) TravelMode.WALK else _state.value.settings?.travelMode ?: TravelMode.DRIVE
        _state.update { it.copy(mapMode = MapMode.Planning(listOf(PlanStop(null), PlanStop(place)), mode), screen = Screen.Map) }
        recalculate()
    }

    /** How far it is from [from] to [to] by road and in a straight line; [to] null = still to be picked on the map. */
    fun planBetween(from: Place, to: Place?) {
        val mode = _state.value.settings?.travelMode ?: TravelMode.DRIVE
        _state.update { it.copy(mapMode = MapMode.Planning(listOf(PlanStop(from), PlanStop(to)), mode, choosing = if (to == null) 1 else null), screen = Screen.Map) }
        recalculate()
    }

    /** Another place for line [row] of the plan; null = the phone's own position. */
    fun setPlanRow(row: Int, place: Place?) {
        _state.update { it.copy(screen = Screen.Map) }
        editStops { list -> if (row in list.indices) list[row] = list[row].copy(place = place) }
        if (place != null && place.name.isNotBlank() && !place.id.startsWith("saved:")) viewModelScope.launch { graph.places.addRecent(place) }
    }

    /** The next tap on the map answers line [row] of the plan ([MapMode.Planning.NEW_STOP]: a new stop); null = never mind. */
    fun chooseOnMap(row: Int?) = _state.update { s ->
        val m = s.mapMode as? MapMode.Planning ?: return@update s
        s.copy(mapMode = m.copy(choosing = row), screen = Screen.Map, follow = FollowMode.NONE)
    }

    private fun placeInPlan(place: Place) {
        val row = (_state.value.mapMode as? MapMode.Planning)?.choosing
        if (row != null) chooseOnMap(null)
        if (row == null || row == MapMode.Planning.NEW_STOP) addStop(place) else setPlanRow(row, place)
    }

    /** [onTheWay]: put it where it costs the least extra way instead of last before the destination. A trip always does. */
    fun addStop(place: Place, onTheWay: Boolean = false) {
        when (val m = _state.value.mapMode) {
            is MapMode.Planning -> {
                if (m.intermediate.size >= ValhallaClient.MAX_STOPS) return
                val at = if (onTheWay) pointsOf(m.stops)?.let { StopOrder.insertAt(it, place.point) } else null
                val stops = m.stops.toMutableList().apply { add(at ?: (size - 1), PlanStop(place)) }
                _state.update { it.copy(mapMode = m.copy(stops = stops), screen = Screen.Map) }
                recalculate()
            }
            is MapMode.Trip -> {
                _state.update { it.copy(screen = Screen.Map) }
                viewModelScope.launch {
                    val name = place.name.ifBlank { getApplication<Application>().getString(io.github.jeelnadaa.waypoint.R.string.dropped_pin) }
                    val problem = graph.trips.addStop(place, player.value?.fix?.point, _state.value.settings?.units ?: Units.METRIC)
                    if (problem == null) say(io.github.jeelnadaa.waypoint.R.string.shared_stop_added, name)
                    else say(io.github.jeelnadaa.waypoint.R.string.stop_failed, name, problem)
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

    /** Where a plan's stops are; null while "your position" is unknown. */
    private fun pointsOf(stops: List<PlanStop>): List<GeoPoint>? = stops.map { it.place?.point ?: player.value?.fix?.point ?: return null }

    fun canImproveOrder(stops: List<PlanStop>): Boolean = pointsOf(stops)?.let { StopOrder.best(it) != it.indices.toList() } == true

    /** Puts the stops between start and destination in the shortest order. */
    fun improveOrder() = editStops { list ->
        val order = pointsOf(list)?.let(StopOrder::best) ?: return@editStops
        val sorted = order.map(list::get)
        list.clear()
        list += sorted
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
        if (feature.incident) {
            _state.update { it.copy(message = feature.name) }
            return
        }
        if (mode is MapMode.Trip) return // no place pages while driving
        val results = (mode as? MapMode.Results ?: (mode as? MapMode.PlaceSelected)?.from)?.places.orEmpty()
        val place = feature.placeId?.let { id -> results.firstOrNull { it.id == id } ?: shownPlaces[id] } ?: Place(
            id = "poi:${feature.point.lat},${feature.point.lon}:${feature.name}",
            name = feature.name, point = feature.point, category = feature.category, icon = feature.icon.ifEmpty { io.github.jeelnadaa.waypoint.core.search.PlaceBadges.of(feature.category) }, osm = feature.osm,
        )
        if (mode is MapMode.Planning) placeInPlan(place) else selectPlace(place)
    }

    /** Tap on the map: selects an alternative route line if one is close enough at the current zoom. */
    fun onMapClick(point: GeoPoint) {
        val s = _state.value
        val zoom = s.visibleArea?.zoom ?: 14.0
        val metersPerPx = 156_543.03 * kotlin.math.cos(Math.toRadians(point.lat)) / Math.pow(2.0, zoom)
        val tol = (28.0 * metersPerPx).coerceIn(18.0, 2_500.0)
        when (val m = s.mapMode) {
            is MapMode.Planning -> if (m.choosing != null) onMapLongPress(point) else {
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
            // Between two chosen places the phone's own position does not matter.
            val here = if (m.stops.none { it.place == null }) null else player.value?.fix?.point ?: withContext(Dispatchers.Default) {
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
            val result = runCatching { graph.route(stops, m.mode, _state.value.settings?.units ?: Units.METRIC) }
            // The plan changed meanwhile: a newer request is already on its way.
            kotlin.coroutines.coroutineContext.ensureActive()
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
            _state.update { it.copy(mapMode = MapMode.Trip(m.stops), follow = FollowMode.HEADING_UP, openTrip = null, stopsOpen = false) }
        }
    }

    fun endTrip() {
        graph.trips.end()
        _state.update { it.copy(mapMode = MapMode.Browse, follow = FollowMode.FOLLOW) }
    }

    /** A trip started, ended or updated elsewhere (e.g. addStop on Android Auto) keeps the phone trip UI synced. */
    private fun tripSync(before: AppUiState, nav: io.github.jeelnadaa.waypoint.navigation.NavState?): AppUiState {
        val s = if (nav != null && before.openTrip != null) before.copy(openTrip = null) else before // continued in the car
        if (nav == null) return if (s.mapMode is MapMode.Trip) s.copy(mapMode = MapMode.Browse, follow = FollowMode.FOLLOW, stopsOpen = false) else s
        val existing = s.mapMode as? MapMode.Trip
        val expectedStopCount = nav.remainingStops.size + nav.stopsDone
        val needsStopsSync = existing == null || existing.stops.size - 1 != expectedStopCount ||
            existing.stops.drop(1 + nav.stopsDone).map { it.place?.point } != nav.remainingStops.map { it.point }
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

    /** Uses a voice (null = the world's own) from now on, also in the middle of a trip, and lets it say hello. */
    fun chooseVoice(id: String?) = viewModelScope.launch {
        wantedPack = null
        graph.useVoice(id)
        previewVoice(id ?: _state.value.theme?.manifest?.defaultVoice)
    }

    /** Plays a short sample line of a voice pack, or of the phone's voice. A pack that is not here (yet) stays silent. */
    fun previewVoice(id: String?) = viewModelScope.launch {
        val pack = graph.voices.byId(id)
        if (pack == null && id != io.github.jeelnadaa.waypoint.core.data.Settings.PHONE_VOICE) return@launch
        val d = io.github.jeelnadaa.waypoint.core.voice.VoiceDirector(pack, _state.value.tokens.lexicon, _state.value.settings?.units ?: Units.METRIC)
        d.utteranceFor(io.github.jeelnadaa.waypoint.core.nav.GuidanceEvent(io.github.jeelnadaa.waypoint.core.nav.GuidanceEventType.DEPART))?.let(graph.voicePlayer::sample)
    }

    // --- Offline ------------------------------------------------------------------------------------

    val offline get() = graph.offline

    // --- Updates ------------------------------------------------------------------------------------

    fun checkForUpdate(silent: Boolean = false) {
        if (!_state.value.selfUpdate) return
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

    val drivesOnLeft: Boolean get() = graph.drivesOnLeft

    companion object {
        const val WAITING_FOR_GPS = "waiting-for-gps"
        private const val CHECK_DATA_MS = 3_600_000L
        private const val CALIBRATION_MS = 15_000L
        private const val MAX_BACKUP_BYTES = 20_000_000
    }
}

fun Place.toMapPlace(rank: Int = 100) = io.github.jeelnadaa.waypoint.core.map.MapPlace(id, name, icon, point, rank)
