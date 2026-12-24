package io.github.jeelnadaa.waypoint.car

import android.app.Presentation
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.os.SystemClock
import android.view.MotionEvent
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.jeelnadaa.waypoint.core.map.DriveZoom
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.map.MapMarker
import io.github.jeelnadaa.waypoint.core.map.MapOverlayColors
import io.github.jeelnadaa.waypoint.core.map.MapPlace
import io.github.jeelnadaa.waypoint.core.map.MarkerKind
import io.github.jeelnadaa.waypoint.core.map.PanelPath
import io.github.jeelnadaa.waypoint.core.map.RouteLines
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.map.WaypointMap
import io.github.jeelnadaa.waypoint.core.map.WorldFonts
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.SavedPlace
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.nav.GuidanceState
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draws the world's map on the car screen. The car gives us a Surface; a private VirtualDisplay on it
 * hosts a Presentation with the same MapLibre map composable the phone uses, so themes look identical.
 */
class CarMapSurface(
    private val context: Context,
    private val host: CarHost,
    private val map: CarMapController,
) : SurfaceCallback {
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var owner: SurfaceOwner? = null
    private var size = Triple(0, 0, 160)
    private var visible: Rect? = null

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        val surface = container.surface ?: return
        release()
        size = Triple(container.width, container.height, container.dpi)
        // The car may resize the screen (split view) without telling the free part again.
        visible?.let(::onVisibleAreaChanged)
        val dm = context.getSystemService(DisplayManager::class.java)
        val vd = dm.createVirtualDisplay(
            "waypoint-car-map", container.width, container.height, container.dpi, surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
        val o = SurfaceOwner()
        val p = Presentation(context, vd.display)
        val view = ComposeView(p.context).apply {
            setViewTreeLifecycleOwner(o)
            setViewTreeSavedStateRegistryOwner(o)
            setContent { CarMap(host, map) }
        }
        p.setContentView(view)
        p.window?.decorView?.let { it.setViewTreeLifecycleOwner(o); it.setViewTreeSavedStateRegistryOwner(o) }
        p.show()
        o.resume()
        display = vd
        presentation = p
        owner = o
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        visible = Rect(visibleArea)
        val (w, h, dpi) = size
        if (w == 0 || h == 0) return
        map.setVisibleArea(visibleArea.left, visibleArea.top, visibleArea.right, visibleArea.bottom, w, h, dpi)
    }

    override fun onStableAreaChanged(stableArea: Rect) = Unit

    override fun onSurfaceDestroyed(container: SurfaceContainer) = release()

    override fun onScroll(distanceX: Float, distanceY: Float) = map.panBy(distanceX, distanceY)

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) = map.scale(scaleFactor)

    /** A tap on the car's screen reaches the map like a finger on the phone: tapping another way takes it. */
    override fun onClick(x: Float, y: Float) {
        val view = presentation?.window?.decorView ?: return
        val now = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN to now, MotionEvent.ACTION_UP to now + 40).forEach { (action, at) ->
            val e = MotionEvent.obtain(now, at, action, x, y, 0)
            view.dispatchTouchEvent(e)
            e.recycle()
        }
    }

    fun release() {
        owner?.destroy()
        presentation?.dismiss()
        display?.release()
        owner = null
        presentation = null
        display = null
    }

    /** Lifecycle + saved state for the Compose tree on the car display; lives as long as the surface. */
    private class SurfaceOwner : SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        init {
            saved.performAttach()
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.CREATED
        }

        fun resume() { registry.currentState = Lifecycle.State.RESUMED }
        fun destroy() { registry.currentState = Lifecycle.State.DESTROYED }
    }
}

@Composable
private fun CarMap(host: CarHost, map: CarMapController) {
    val world by host.world.collectAsStateWithLifecycle()
    val player by host.player.collectAsStateWithLifecycle()
    val trip by host.trip.collectAsStateWithLifecycle()
    val saved by host.saved.collectAsStateWithLifecycle()
    val units by host.units.collectAsStateWithLifecycle()
    val incidents by host.incidents.collectAsStateWithLifecycle()
    val follow by map.follow.collectAsStateWithLifecycle()
    val camera by map.camera.collectAsStateWithLifecycle()
    val padding by map.padding.collectAsStateWithLifecycle()
    val preview by map.preview.collectAsStateWithLifecycle()
    val selected by map.selected.collectAsStateWithLifecycle()
    val pin by map.pin.collectAsStateWithLifecycle()
    val zoom by map.zoom.collectAsStateWithLifecycle()
    if (world.styleUri.isEmpty()) return
    // Ways to a new place are shown on their own, also in the middle of a trip.
    val t = trip.takeIf { preview.isEmpty() }
    val speed = player?.speedMps ?: 0.0
    // Not following: the driver looks at the ways, so their labels are spread over them instead of standing at the forks.
    val overview = follow == FollowMode.NONE
    val labels = remember(t?.route?.legs, t?.alternatives, overview) { if (t != null) RouteLines.labelPoints(t.route, t.alternatives, overview, player?.point) else emptyList() }
    val routes = remember(t, preview, selected, units, labels) {
        if (t != null) RouteLines.trip(t.route, t.guidance, t.alternatives, t.alternativeDeltas, speed, units, overview, labels) else RouteLines.planning(preview, selected, units)
    }
    // With a way on the map, traffic belongs to that way alone: other roads and their signs only hide it.
    val ways = if (t != null) (listOf(t.route) + t.alternatives).map { it.points } else preview.map { it.points }
    val signs = remember(incidents, ways) { if (ways.isEmpty()) incidents else RouteLines.incidentsOn(ways, incidents) }
    val turnArrow = remember(t?.route, t?.guidance) { if (t != null) RouteLines.turnArrow(t.route, t.guidance) else emptyList() }
    var area by remember { mutableStateOf<VisibleArea?>(null) }
    val places by produceState(emptyList<MapPlace>(), area) { area?.let { value = host.placesOnMap(it) } }
    val markers = remember(t?.stops, t?.route, pin, saved) { carMarkers(t, pin, saved) }
    LaunchedEffect(camera) { map.handled(camera) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val layout = CarLayout.of(maxWidth, maxHeight, padding, driving = t != null && follow == FollowMode.HEADING_UP)
        WaypointMap(
            styleUri = world.styleUri,
            colors = world.colors,
            player = player,
            road = t?.takeIf { it.guidance?.offRoute != true }?.route?.points,
            routes = routes,
            markers = markers,
            follow = follow,
            cameraRequest = camera,
            initialCenter = player?.point,
            initialZoom = 16.0,
            contentPadding = layout.padding,
            onMapClick = {},
            onMapLongClick = {},
            onCameraIdle = { a ->
                map.rested(a.zoom)
                host.lookAt(a)
                // A small move needs no new query: the last one covered more than the screen.
                val last = area
                if (last == null || abs(last.zoom - a.zoom) > 0.5 || Geo.distance(last.center, a.center) > Geo.distance(GeoPoint(a.south, a.west), GeoPoint(a.north, a.west)) * 0.25) area = a
            },
            onUserGesture = {},
            onRouteClick = if (t != null) host::switchRoute else map::select,
            trafficApiKey = world.trafficApiKey.takeIf { ways.isEmpty() },
            places = places,
            incidents = if (world.trafficApiKey != null) signs else emptyList(),
            turnArrow = turnArrow,
            followZoom = zoom ?: if (t != null && follow == FollowMode.HEADING_UP) DriveZoom.at(speed, t.guidance?.next?.distanceMeters) else null,
            satelliteKey = world.satelliteKey,
            modifier = Modifier.fillMaxSize(),
        )
        if (t != null && !t.arrived) {
            CarSpeed(
                speed, t.guidance, units, world.colors, layout,
                // Above the map's copyright line.
                Modifier.align(Alignment.BottomStart).padding(padding).padding(start = 12.dp, bottom = 40.dp),
            )
        }
    }
}

/** Like on the phone: numbered stops and the goal on a trip, the pin while choosing a way, else the saved places. */
internal fun carMarkers(trip: CarTrip?, pin: GeoPoint?, saved: List<SavedPlace>): List<MapMarker> = when {
    trip != null && trip.stops.isNotEmpty() -> trip.stops.mapIndexed { i, s ->
        MapMarker("car-stop#$i", s.point, if (i == trip.stops.lastIndex) MarkerKind.DESTINATION else MarkerKind.STOP, label = (i + 1).toString())
    }
    trip != null -> listOfNotNull(trip.route.points.lastOrNull()?.let { MapMarker("car-destination", it, MarkerKind.DESTINATION) })
    pin != null -> listOf(MapMarker("car-destination", pin, MarkerKind.DESTINATION))
    else -> saved.map { MapMarker("saved:${it.id}", it.point, MarkerKind.SAVED) }
}

/** Your speed, red above the limit, and the limit where it is known. */
@Composable
private fun CarSpeed(mps: Double, g: GuidanceState?, units: Units, colors: MapOverlayColors, layout: CarLayout, modifier: Modifier) {
    val k = layout.scale
    val perKmh = if (units == Units.METRIC) 1.0 else 0.621371
    val over = g?.isSpeeding == true
    val red = Color(0xFFC5221F)
    // The world's own corners and numbers, like the same sign on the phone.
    val shape = remember(colors.corners, colors.radius) {
        GenericShape { size, _ ->
            addPath(PanelPath.of(colors.corners, RectF(0f, 0f, size.width, size.height), size.height * (if (colors.corners == "pixel") 12f else colors.radius.coerceIn(4f, 20f)) / 64f).asComposePath())
        }
    }
    val context = LocalContext.current
    val font = remember(colors.font) { FontFamily(WorldFonts.of(context.assets, colors.font)) }
    val figures = 26.sp * k * colors.fontScale.coerceIn(0.6f, 1.1f)
    val speed = @Composable {
        Column(
            Modifier.size(64.dp * k).background(if (over) red else Color(colors.surface), shape).border(1.dp, Color(colors.border), shape),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            val ink = if (over) Color.White else Color(colors.onSurface)
            BasicText((mps * 3.6 * perKmh).roundToInt().toString(), style = TextStyle(color = ink, fontSize = figures, fontFamily = font))
            BasicText(stringResource(if (units == Units.METRIC) R.string.car_kmh else R.string.car_mph), style = TextStyle(color = ink, fontSize = 12.sp * k))
        }
    }
    val limit = @Composable {
        g?.speedLimitKmh?.let {
            Box(Modifier.size(60.dp * k).background(Color(0xFFF6F6F6), CircleShape).border(5.dp * k, red, CircleShape), contentAlignment = Alignment.Center) {
                BasicText((it * perKmh).roundToInt().toString(), style = TextStyle(color = Color(0xFF111111), fontSize = 22.sp * k, fontWeight = FontWeight.Bold))
            }
        }
    }
    if (layout.stacked) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) { limit(); speed() }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { speed(); limit() }
    }
}
