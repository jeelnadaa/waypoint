package io.github.jeelnadaa.waypoint

import android.app.Application
import io.github.jeelnadaa.waypoint.core.data.PlacesRepository
import io.github.jeelnadaa.waypoint.core.data.SettingsRepository
import io.github.jeelnadaa.waypoint.core.data.Stores
import io.github.jeelnadaa.waypoint.core.location.CompassSensor
import io.github.jeelnadaa.waypoint.core.location.LocationSource
import io.github.jeelnadaa.waypoint.core.location.PlayerTracker
import io.github.jeelnadaa.waypoint.core.map.OfflineMaps
import io.github.jeelnadaa.waypoint.core.nav.ValhallaClient
import io.github.jeelnadaa.waypoint.core.search.PhotonClient
import io.github.jeelnadaa.waypoint.core.themes.ThemeRepository
import io.github.jeelnadaa.waypoint.core.update.UpdateChecker
import io.github.jeelnadaa.waypoint.core.update.UpdateInstaller
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.voice.VoicePlayer
import io.github.jeelnadaa.waypoint.core.voice.VoiceRepository
import io.github.jeelnadaa.waypoint.navigation.NavigationSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Manual dependency injection: plain constructors, created lazily, no reflection (SPEC.md §13).
 */
class AppGraph(
    private val app: Application,
    private val packsUrl: String = BuildConfig.PACKS_URL,
    private val routingUrl: String = BuildConfig.ROUTING_URL,
    private val searchUrl: String = BuildConfig.SEARCH_URL,
    private val valhallaUrl: String = BuildConfig.VALHALLA_URL,
    private val clock: () -> Long = System::currentTimeMillis,
    detailsUrl: String = BuildConfig.DETAILS_URL,
    trafficUrl: String = "https://api.tomtom.com",
    private val basemapUrl: String = BuildConfig.BASEMAP_URL,
    private val buildingsUrl: String = BuildConfig.BUILDINGS_URL,
) {
    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cache(Cache(File(app.cacheDir, "http"), 50L * 1024 * 1024))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                // Public OSM services ask apps to identify themselves.
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .build()
    }
    val photon by lazy { PhotonClient(BuildConfig.PHOTON_URL, http) }
    val searchAreas: io.github.jeelnadaa.waypoint.core.search.SearchAreaManager by lazy {
        io.github.jeelnadaa.waypoint.core.search.SearchAreaManager(
            io.github.jeelnadaa.waypoint.core.search.SearchAreaCatalog(http, searchUrl),
            io.github.jeelnadaa.waypoint.core.search.SearchAreaInstaller(http, File(app.filesDir, "places")),
            appScope,
        )
    }
    /** Whole countries of base map and buildings, for use without internet. */
    val tiles: io.github.jeelnadaa.waypoint.core.map.OfflineTiles by lazy {
        io.github.jeelnadaa.waypoint.core.map.OfflineTiles(
            io.github.jeelnadaa.waypoint.core.map.TileStore(http, File(app.filesDir, "tiles"), basemapUrl, buildingsUrl), appScope,
        ) { fetchLetters() }
    }

    /** What the map engine asks through: downloaded countries and extra buildings first, then the internet. */
    val mapHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 20 })
            .connectTimeout(8, TimeUnit.SECONDS)
            .addInterceptor(io.github.jeelnadaa.waypoint.core.map.TileServer(http, File(app.filesDir, "letters")) { tiles.state.value })
            .build()
    }

    /** The letters of every name in a downloaded country; asking for them once keeps them. */
    private suspend fun fetchLetters() = kotlinx.coroutines.withContext(Dispatchers.IO) {
        with(io.github.jeelnadaa.waypoint.core.map.TileServer) {
            for (style in LETTER_STYLES) for (from in LETTER_RANGES) runCatching {
                mapHttp.newCall(okhttp3.Request.Builder().url("${BuildConfig.LETTERS_URL}/$style/$from-${from + 255}.pbf").build()).execute().close()
            }
        }
    }

    val hybridSearch by lazy {
        io.github.jeelnadaa.waypoint.core.search.HybridSearch(photon) { searchAreas.state.value.installed }
    }
    /** Opening hours, phone and address of a place (place page). */
    val details by lazy { io.github.jeelnadaa.waypoint.core.search.PlaceDetailsClient(detailsUrl, http) }

    /** Short map links people share (maps.app.goo.gl). */
    val links by lazy { io.github.jeelnadaa.waypoint.core.search.LinkResolver(http) }

    /** Settings that requests read without suspending; kept current by [appScope]. */
    @Volatile var latestSettings: io.github.jeelnadaa.waypoint.core.data.Settings? = null
        private set

    /** Saved, and in force for the very next route request. */
    suspend fun setRouteOptions(o: io.github.jeelnadaa.waypoint.core.model.RouteOptions) {
        settings.setRouteOptions(o)
        latestSettings = latestSettings?.copy(routeOptions = o)
    }

    /** The owner's own key first, else one built into this APK (usually none). */
    fun tomTomKey(s: io.github.jeelnadaa.waypoint.core.data.Settings? = latestSettings): String? =
        s?.trafficApiKey?.trim()?.ifEmpty { null } ?: BuildConfig.TOMTOM_TRAFFIC_KEY.trim().ifEmpty { null }

    val traffic by lazy { io.github.jeelnadaa.waypoint.core.nav.TrafficClient(http, { tomTomKey() }, trafficUrl) }

    val trafficSigns by lazy { io.github.jeelnadaa.waypoint.navigation.TrafficSigns(appScope, traffic::incidents) }

    val valhalla by lazy { ValhallaClient(valhallaUrl, http, options = { latestSettings?.routeOptions ?: io.github.jeelnadaa.waypoint.core.model.RouteOptions() }, traffic = usualTraffic) }

    /** How long the owner's own trips take, and with it the traffic to expect at this hour (SPEC.md §7.5). */
    val ownPace = io.github.jeelnadaa.waypoint.core.nav.OwnPace()
    private val usualTraffic = io.github.jeelnadaa.waypoint.core.nav.UsualTraffic(clock, own = ownPace::speedup)
    suspend fun forgetOwnPace() {
        ownPace.forget()
        settings.setOwnPace("")
    }

    /** Routes with live travel times when a traffic key is set, quickest first. */
    suspend fun route(
        stops: List<io.github.jeelnadaa.waypoint.core.model.RouteStop>,
        mode: io.github.jeelnadaa.waypoint.core.model.TravelMode,
        units: Units,
    ): List<io.github.jeelnadaa.waypoint.core.model.Route> = traffic.apply(router.route(stops, mode, units))

    /** Offline routing regions (tiles from the repo's "routing" release, SPEC.md §7.2). */
    val routingAreas: io.github.jeelnadaa.waypoint.core.routing.RoutingAreaManager by lazy {
        io.github.jeelnadaa.waypoint.core.routing.RoutingAreaManager(
            io.github.jeelnadaa.waypoint.core.routing.RoutingCatalog(http, routingUrl),
            io.github.jeelnadaa.waypoint.core.routing.RoutingAreaInstaller(http, File(app.filesDir, "routing")),
            appScope,
        ).also { m ->
            // A region added, updated or removed: the phone's engine reopens on the next route.
            m.state.map { s -> s.installed.map { it.area.id to it.area.version } }.distinctUntilChanged()
                .onEach { router.reset() }.launchIn(appScope)
        }
    }

    /** Routes on the phone inside downloaded regions, online everywhere else. */
    val router: io.github.jeelnadaa.waypoint.core.routing.HybridRouter by lazy {
        io.github.jeelnadaa.waypoint.core.routing.HybridRouter(
            online = valhalla,
            request = valhalla,
            areas = { routingAreas.state.value.installed },
            engineFor = { area -> io.github.jeelnadaa.waypoint.core.routing.OnDeviceRouter(app, area.tilesPath, area.area.id) },
            onlineAttributes = valhalla,
            traffic = usualTraffic,
        )
    }
    private val packsDir get() = File(app.filesDir, "packs")
    val themes by lazy { ThemeRepository(app.assets, BuildConfig.VERSION_CODE, File(packsDir, "themes")) }
    val settings by lazy { SettingsRepository(Stores.settings(app)) }
    val places by lazy { PlacesRepository(Stores.places(app)) }
    /** Knows which road the vehicle is on, from the downloaded roads. */
    private val roads by lazy {
        io.github.jeelnadaa.waypoint.core.location.RoadKeeper(
            match = { trace, free ->
                val mode = navigation.state.value?.mode?.takeIf { it != io.github.jeelnadaa.waypoint.core.model.TravelMode.WALK } ?: io.github.jeelnadaa.waypoint.core.model.TravelMode.DRIVE
                // The engine may be opening its files or working on a long route: the arrow does not wait for that.
                kotlinx.coroutines.withTimeoutOrNull(400) { appScope.async(Dispatchers.Default) { router.match(trace, mode, free) }.await() }
            },
            trip = {
                navigation.state.value?.let {
                    io.github.jeelnadaa.waypoint.core.location.RoadKeeper.Trip(
                        it.route.points, it.mode != io.github.jeelnadaa.waypoint.core.model.TravelMode.WALK,
                        tunnels = it.route.attributes.tunnels, stops = it.route.stopIndices,
                    )
                }
            },
        )
    }
    /** The map is on a car's screen. */
    @Volatile var inCar = false
    val locationSource by lazy { LocationSource(app, roads) }
    val locationQuality by lazy { io.github.jeelnadaa.waypoint.core.location.LocationQuality(app) }
    val player by lazy {
        PlayerTracker(locationSource, CompassSensor(app)) { inCar || navigation.state.value?.mode?.let { it != io.github.jeelnadaa.waypoint.core.model.TravelMode.WALK } == true }
    }
    val offline by lazy { OfflineMaps(app, BuildConfig.OFFLINE_STYLE_URL) }
    val updates by lazy { UpdateChecker(http, BuildConfig.UPDATE_REPO, BuildConfig.VERSION_CODE) }
    val installer by lazy { UpdateInstaller(app) }
    val updateFile: File get() = File(app.cacheDir, "updates/app-release.apk")

    /** Application-wide scope for work that outlives screens (navigation, rerouting). */
    /** Roundabouts turn clockwise where people drive on the left. The network's country, else the phone's region. */
    val drivesOnLeft: Boolean by lazy {
        val network = runCatching { app.getSystemService(android.telephony.TelephonyManager::class.java).networkCountryIso }.getOrNull()
        io.github.jeelnadaa.waypoint.core.model.DriveSide.isLeft(network?.ifBlank { null } ?: java.util.Locale.getDefault().country)
    }

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        settings.settings.onEach { latestSettings = it }.launchIn(appScope)
        appScope.launch { ownPace.restore(settings.settings.first().ownPace) }
    }

    val voices by lazy { VoiceRepository(app.assets, File(packsDir, "voices")) }
    val packs by lazy {
        io.github.jeelnadaa.waypoint.core.packs.PackManager(
            io.github.jeelnadaa.waypoint.core.packs.PackCatalog(http, packsUrl),
            io.github.jeelnadaa.waypoint.core.packs.PackInstaller(http, packsDir, BuildConfig.VERSION_CODE),
            appScope,
        ) { kind ->
            when (kind) {
                io.github.jeelnadaa.waypoint.core.packs.PackKind.THEME -> themes.invalidate()
                io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE -> voices.invalidate()
            }
            packsChanged.tryEmit(kind)
        }
    }
    /** A world picked in the car: the phone's screens change with it. */
    val worldPicked = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** A world's own voice comes with it, unless the owner chose one. */
    suspend fun useWorld(id: String) {
        val theme = themes.byId(id)
        settings.setTheme(theme.id)
        worldPicked.tryEmit(theme.id)
        fetchVoice()
    }

    /** Another voice, or null for the world's own. Who picks one wants to hear it, so a muted app speaks again. */
    suspend fun useVoice(id: String?) {
        settings.setVoice(id)
        setMuted(false)
        fetchVoice()
    }

    /** Downloads the voice in use when it is not on the phone (yet). Until then the built-in one speaks. */
    suspend fun fetchVoice() {
        val s = settings.settings.first()
        val wanted = s.voiceWith(themes.byId(s.themeId).manifest.defaultVoice) ?: return
        if (wanted == io.github.jeelnadaa.waypoint.core.data.Settings.PHONE_VOICE || voices.byId(wanted) != null) return
        appScope.launch { packs.ensure(io.github.jeelnadaa.waypoint.core.packs.PackKind.VOICE, wanted) }
    }

    /** Fires after a pack was installed or removed, so screens reload worlds or voices. */
    val packsChanged = kotlinx.coroutines.flow.MutableSharedFlow<io.github.jeelnadaa.waypoint.core.packs.PackKind>(extraBufferCapacity = 4)
    val game by lazy { io.github.jeelnadaa.waypoint.game.GameRecorder(File(app.filesDir, "game")) }
    val voicePlayer by lazy { VoicePlayer(app) }
    val navigation by lazy {
        NavigationSession(
            scope = appScope,
            router = ::route,
            quickRouter = { stops, mode, units -> router.route(stops, mode, units, others = false) },
            say = { voicePlayer.say(it) },
            clock = clock,
            game = game,
            attributeLookup = { route -> router.attributes(route) },
            ownPace = ownPace,
            onLearned = { appScope.launch { settings.setOwnPace(ownPace.save()) } },
            trafficLookup = { route -> if (route.mode.motor) traffic.onRoute(route) else null },
        )
    }

    /** Voice mute, shared by phone and car. */
    val muted = kotlinx.coroutines.flow.MutableStateFlow(false)
    fun setMuted(on: Boolean) {
        muted.value = on
        voicePlayer.muted = on
    }

    /** The running trip, kept in case the app is closed in the middle of it. */
    val tripMemory by lazy { io.github.jeelnadaa.waypoint.core.data.TripMemory(File(app.filesDir, "trip.json")) }

    val trips by lazy { io.github.jeelnadaa.waypoint.navigation.TripStarter(app, this) }

    /** Latest units setting, for places that cannot suspend (notifications). */
    @Volatile var currentUnits: Units = Units.METRIC
    fun unitsNow(): Units = currentUnits

    companion object {
        const val USER_AGENT = "Waypoint/${BuildConfig.VERSION_NAME} (Android; personal use; +https://github.com/jeelnadaa/waypoint)"
    }
}
