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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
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
            io.github.jeelnadaa.waypoint.core.search.SearchAreaInstaller(http, File(app.filesDir, "search")),
            appScope,
        )
    }
    val hybridSearch by lazy {
        io.github.jeelnadaa.waypoint.core.search.HybridSearch(photon) { searchAreas.state.value.installed }
    }
    val valhalla by lazy { ValhallaClient(valhallaUrl, http) }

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
        )
    }
    private val packsDir get() = File(app.filesDir, "packs")
    val themes by lazy { ThemeRepository(app.assets, BuildConfig.VERSION_CODE, File(packsDir, "themes")) }
    val settings by lazy { SettingsRepository(Stores.settings(app)) }
    val places by lazy { PlacesRepository(Stores.places(app)) }
    val locationSource by lazy { LocationSource(app) }
    val player by lazy { PlayerTracker(locationSource, CompassSensor(app)) }
    val offline by lazy { OfflineMaps(app) }
    val updates by lazy { UpdateChecker(http, BuildConfig.UPDATE_REPO, BuildConfig.VERSION_CODE) }
    val installer by lazy { UpdateInstaller(app) }
    val updateFile: File get() = File(app.cacheDir, "updates/app-release.apk")

    /** Application-wide scope for work that outlives screens (navigation, rerouting). */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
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
    /** Fires after a pack was installed or removed, so screens reload worlds or voices. */
    val packsChanged = kotlinx.coroutines.flow.MutableSharedFlow<io.github.jeelnadaa.waypoint.core.packs.PackKind>(extraBufferCapacity = 4)
    val game by lazy { io.github.jeelnadaa.waypoint.game.GameRecorder(File(app.filesDir, "game")) }
    val voicePlayer by lazy { VoicePlayer(app) }
    val navigation by lazy {
        NavigationSession(
            scope = appScope,
            router = { stops, mode, units -> router.route(stops, mode, units) },
            say = { voicePlayer.say(it) },
            clock = clock,
            game = game,
            attributeLookup = { route -> router.attributes(route) },
        )
    }

    /** Voice mute, shared by phone and car. */
    val muted = kotlinx.coroutines.flow.MutableStateFlow(false)
    fun setMuted(on: Boolean) {
        muted.value = on
        voicePlayer.muted = on
    }

    val trips by lazy { io.github.jeelnadaa.waypoint.navigation.TripStarter(app, this) }

    /** Latest units setting, for places that cannot suspend (notifications). */
    @Volatile var currentUnits: Units = Units.METRIC
    fun unitsNow(): Units = currentUnits

    companion object {
        const val USER_AGENT = "Waypoint/${BuildConfig.VERSION_NAME} (Android; personal use; +https://github.com/jeelnadaa/waypoint)"
    }
}
