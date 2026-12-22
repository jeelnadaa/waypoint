package io.github.jeelnadaa.waypoint.car

import android.app.Presentation
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.jeelnadaa.waypoint.core.map.MapMarker
import io.github.jeelnadaa.waypoint.core.map.MapPlace
import io.github.jeelnadaa.waypoint.core.map.MarkerKind
import io.github.jeelnadaa.waypoint.core.map.RouteLines
import io.github.jeelnadaa.waypoint.core.map.VisibleArea
import io.github.jeelnadaa.waypoint.core.map.WaypointMap
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint

/**
 * Draws the world's map on the car screen. The car gives us a Surface; a private VirtualDisplay on it
 * hosts a Presentation with the same MapLibre map composable the phone uses, so themes look identical.
 */
class CarMapSurface(
    private val carContext: CarContext,
    private val host: CarHost,
    private val map: CarMapController,
) : SurfaceCallback {
    private var display: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private var owner: SurfaceOwner? = null
    private var size = Triple(0, 0, 160)

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        val surface = container.surface ?: return
        release()
        size = Triple(container.width, container.height, container.dpi)
        val dm = carContext.getSystemService(DisplayManager::class.java)
        val vd = dm.createVirtualDisplay(
            "waypoint-car-map", container.width, container.height, container.dpi, surface,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        )
        val o = SurfaceOwner()
        val p = Presentation(carContext, vd.display)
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
        val (w, h, dpi) = size
        map.setVisibleArea(visibleArea.left, visibleArea.top, visibleArea.right, visibleArea.bottom, w, h, dpi)
    }

    override fun onStableAreaChanged(stableArea: Rect) = Unit

    override fun onSurfaceDestroyed(container: SurfaceContainer) = release()

    override fun onScroll(distanceX: Float, distanceY: Float) = map.panBy(distanceX, distanceY)

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) = map.scale(scaleFactor)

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
    val follow by map.follow.collectAsStateWithLifecycle()
    val camera by map.camera.collectAsStateWithLifecycle()
    val padding by map.padding.collectAsStateWithLifecycle()
    val preview by map.preview.collectAsStateWithLifecycle()
    val pin by map.pin.collectAsStateWithLifecycle()
    if (world.styleUri.isEmpty()) return
    val t = trip
    val routes = remember(t, preview) {
        if (t != null) RouteLines.trip(t.route, t.guidance, t.alternatives, t.alternativeDeltas, player?.speedMps ?: 0.0) else RouteLines.planning(preview, 0)
    }
    var area by remember { mutableStateOf<VisibleArea?>(null) }
    val places by produceState(emptyList<MapPlace>(), area) { area?.let { value = host.placesOnMap(it) } }
    val markers = buildList {
        val dest = t?.route?.points?.lastOrNull() ?: pin
        if (dest != null) add(MapMarker("car-destination", dest, MarkerKind.DESTINATION))
    }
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
        contentPadding = padding,
        onMapClick = {},
        onMapLongClick = {},
        onCameraIdle = { a ->
            // A small move needs no new query: the last one covered more than the screen.
            val last = area
            if (last == null || kotlin.math.abs(last.zoom - a.zoom) > 0.5 || Geo.distance(last.center, a.center) > Geo.distance(GeoPoint(a.south, a.west), GeoPoint(a.north, a.west)) * 0.25) area = a
        },
        onUserGesture = {},
        onRouteClick = if (t != null) host::switchRoute else null,
        trafficApiKey = world.trafficApiKey,
        places = places,
        turnArrow = if (t != null) RouteLines.turnArrow(t.route, t.guidance) else emptyList(),
        modifier = Modifier.fillMaxSize(),
    )
}
