package io.github.jeelnadaa.waypoint.core.map

import android.annotation.SuppressLint
import android.graphics.PixelFormat
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.RoadLine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * The map. The style (land, roads, labels) comes from the theme pack; the route, markers and the
 * player arrow are drawn on top by [MapOverlays]. The arrow animates every frame toward the latest
 * position and heading, so turning the phone moves it smoothly even when standing still.
 */
@SuppressLint("ClickableViewAccessibility")
@Composable
fun WaypointMap(
    styleUri: String,
    colors: MapOverlayColors,
    player: PlayerMarker?,
    routes: List<MapRoute>,
    markers: List<MapMarker>,
    follow: FollowMode,
    /** Fog of war with explored ground glowing through; null = no fog. */
    explored: List<GeoPoint>? = null,
    cameraRequest: CameraRequest?,
    initialCenter: GeoPoint?,
    initialZoom: Double,
    contentPadding: PaddingValues,
    onMapClick: (GeoPoint) -> Unit,
    onMapLongClick: (GeoPoint) -> Unit,
    onCameraIdle: (VisibleArea) -> Unit,
    onUserGesture: () -> Unit,
    modifier: Modifier = Modifier,
    onRouteClick: ((Int) -> Unit)? = null,
    onFeatureClick: ((TappedFeature) -> Unit)? = null,
    trafficApiKey: String? = null,
    /** Places from the downloaded database for the visible area, and search results (always drawn, larger). */
    places: List<MapPlace> = emptyList(),
    results: List<MapPlace> = emptyList(),
    incidents: List<io.github.jeelnadaa.waypoint.core.model.TrafficIncident> = emptyList(),
    /** The next turn, painted on the road. */
    turnArrow: List<GeoPoint> = emptyList(),
    /** Zoom the camera eases to while following (closer when slow or near a turn); null keeps the user's zoom. */
    followZoom: Double? = null,
    /** Satellite photos under the roads and names; needs the TomTom key. */
    satelliteKey: String? = null,
    /** The route being driven: the arrow glides along it. Null off route and without a trip. */
    road: List<GeoPoint>? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            contentDescription = "Map"
            // A new size (small window and back, a car's screen) comes with an empty surface, and a map at rest draws nothing.
            // The engine also asks only once how large its surface is, sometimes before Android has made it larger:
            // the map would stay small and be stretched over the screen. So it is told again when the window has settled.
            // Not when the map first appears (a car's screen): its size is right then, and being told again blanks it.
            // It then draws six more frames at the old size (measured), so a map at rest is kept drawing until it is sharp.
            var frames = 0
            addOnDidFinishRenderingFrameListener { _, _, _ -> if (frames > 0) { frames--; getMapAsync { it.triggerRepaint() } } }
            addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
                if (r - l != or - ol || b - t != ob - ot) for (wait in REDRAW_AFTER_MS) v.postDelayed({
                    if (!isDestroyed) {
                        frames = SETTLE_FRAMES
                        redrawAtFullSize(resized = or > ol && ob > ot)
                    }
                }, wait)
            }
        }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var overlays by remember { mutableStateOf<MapOverlays?>(null) }
    // Remembered outside LaunchedEffect(overlays, map) so theme/day-night switches never re-fly the camera.
    var appliedFollow by remember { mutableStateOf(FollowMode.NONE) }
    // Nothing is drawn yet: the camera starts where it belongs. Easing there would load streets for views nobody sees.
    var fresh by remember { mutableStateOf(true) }
    val currentPlayer by rememberUpdatedState(player)
    val currentRoutes by rememberUpdatedState(routes)
    val driven = player?.road ?: road
    val currentRoad by rememberUpdatedState(driven)
    val currentTripRoad by rememberUpdatedState(road)
    // Outlives a change of world, so the arrow keeps gliding through it.
    val glide = remember { PlayerGlide() }
    val currentFollow by rememberUpdatedState(follow)
    val cameraRested = remember { kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED) }
    val currentFollowZoom by rememberUpdatedState(followZoom)
    val onClick by rememberUpdatedState(onMapClick)
    val onLongClick by rememberUpdatedState(onMapLongClick)
    val onIdle by rememberUpdatedState(onCameraIdle)
    val onGesture by rememberUpdatedState(onUserGesture)
    val onRoute by rememberUpdatedState(onRouteClick)
    val onFeature by rememberUpdatedState(onFeatureClick)

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)

    LaunchedEffect(mapView) {
        val m = suspendCancellableCoroutine { cont -> mapView.getMapAsync { cont.resume(it) } }
        m.uiSettings.apply {
            isCompassEnabled = false
            isLogoEnabled = false
            isAttributionEnabled = true
            isRotateGesturesEnabled = true
            isTiltGesturesEnabled = true
        }
        val start = initialCenter ?: GeoPoint(20.0, 0.0)
        m.moveCamera(CameraUpdateFactory.newCameraPosition(
            currentPlayer?.takeIf { currentFollow != FollowMode.NONE }?.let { FollowCamera.start(it, currentFollow, currentFollowZoom) }
                ?: CameraPosition.Builder().target(LatLng(start.lat, start.lon)).zoom(if (initialCenter == null) 2.0 else initialZoom).build(),
        ))
        m.addOnMapClickListener { latLng ->
            val pt = m.projection.toScreenLocation(latLng)
            val pad = 18f * density.density
            val box = android.graphics.RectF(pt.x - pad, pt.y - pad, pt.x + pad, pt.y + pad)
            val routeCb = onRoute
            if (routeCb != null) {
                val hit = m.queryRenderedFeatures(box, MapOverlays.LYR_ROUTE_CALLOUTS, MapOverlays.LYR_ROUTE_ALT)
                    .firstOrNull {
                        it.hasProperty("routeIndex") &&
                            it.getBooleanProperty("primary") != true &&
                            it.getBooleanProperty("futureLeg") != true &&
                            it.getNumberProperty("routeIndex").toInt() >= 0
                    }
                val idx = hit?.getNumberProperty("routeIndex")?.toInt()
                if (idx != null) {
                    routeCb(idx)
                    return@addOnMapClickListener true
                }
            }
            val featureCb = onFeature
            if (featureCb != null) {
                val tappable = m.style?.layers.orEmpty().map { it.id }.filter { TrafficConfig.isTappable(it) || it == MapOverlays.LYR_INCIDENTS }
                val tapped = (if (tappable.isEmpty()) emptyList() else m.queryRenderedFeatures(box, *tappable.toTypedArray()))
                    .firstOrNull { f ->
                        f.hasProperty("name:en") || f.hasProperty("name") || f.hasProperty("housenumber")
                    }
                if (tapped != null) {
                    val rawName = when {
                        tapped.hasProperty("name:en") -> tapped.getStringProperty("name:en")
                        tapped.hasProperty("name") -> tapped.getStringProperty("name")
                        tapped.hasProperty("housenumber") -> tapped.getStringProperty("housenumber")
                        else -> ""
                    }.orEmpty().trim()
                    if (rawName.isNotEmpty()) {
                        val rawCat = (if (tapped.hasProperty("subclass")) tapped.getStringProperty("subclass") else null)
                            ?.takeIf { it.isNotBlank() }
                            ?: (if (tapped.hasProperty("class")) tapped.getStringProperty("class") else null).orEmpty()
                        val cat = rawCat.replace('_', ' ').replaceFirstChar { it.uppercase() }
                        val geom = tapped.geometry() as? org.maplibre.geojson.Point
                        val target = if (geom != null) GeoPoint(geom.latitude(), geom.longitude().wrapLon()) else GeoPoint(latLng.latitude, latLng.longitude.wrapLon())
                        fun text(key: String) = if (tapped.hasProperty(key)) tapped.getStringProperty(key).orEmpty() else ""
                        val placeId = text("wpId").ifEmpty { null }
                        val icon = text("icon")
                        // The tiles number their places by OpenStreetMap id: that is how the place page finds opening hours.
                        val osm = if (placeId == null && icon.isEmpty()) tapped.id()?.toDoubleOrNull()?.toLong() ?: 0L else 0L
                        featureCb(TappedFeature(rawName, cat, target, osm, icon, placeId, incident = tapped.hasProperty("incident")))
                        return@addOnMapClickListener true
                    }
                }
            }
            onClick(GeoPoint(latLng.latitude, latLng.longitude.wrapLon()))
            false
        }
        m.addOnMapLongClickListener { onLongClick(GeoPoint(it.latitude, it.longitude.wrapLon())); true }
        m.addOnCameraMoveStartedListener { reason ->
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onGesture()
        }
        m.addOnCameraIdleListener { cameraRested.trySend(Unit) }
        map = m
    }

    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        for (rest in cameraRested) {
            val pos = m.cameraPosition
            val target = pos.target ?: continue
            val b = m.projection.visibleRegion.latLngBounds
            onIdle(VisibleArea(GeoPoint(target.latitude, target.longitude.wrapLon()), pos.zoom,
                b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast))
            // Following moves the camera every frame, and every move ends in "idle": twice a second is plenty then.
            // The last one waits in the channel, so where the camera came to rest is never missed.
            if (currentFollow != FollowMode.NONE) kotlinx.coroutines.delay(500)
        }
    }

    LaunchedEffect(map, contentPadding) {
        val m = map ?: return@LaunchedEffect
        with(density) {
            val l = contentPadding.calculateStartPadding(layoutDirection).roundToPx()
            val t = contentPadding.calculateTopPadding().roundToPx()
            val r = contentPadding.calculateEndPadding(layoutDirection).roundToPx()
            val b = contentPadding.calculateBottomPadding().roundToPx()
            m.setPadding(l, t, r, b)
            m.uiSettings.setAttributionMargins(l + 12, 0, 0, b + 8)
        }
    }

    LaunchedEffect(map, styleUri, colors, satelliteKey) {
        val m = map ?: return@LaunchedEffect
        overlays = null
        val style = suspendCancellableCoroutine<Style> { cont -> m.setStyle(Style.Builder().fromUri(styleUri)) { cont.resume(it) } }
        satelliteKey?.let { Satellite.addTo(style, it) }
        overlays = MapOverlays(style, colors, density.density, WorldFonts.of(context.assets, colors.font))
    }

    LaunchedEffect(overlays, routes) { overlays?.setRoutes(routes) }
    LaunchedEffect(overlays, markers) { overlays?.setMarkers(markers) }
    LaunchedEffect(overlays, explored) { overlays?.setFog(explored) }
    LaunchedEffect(overlays, trafficApiKey) { overlays?.setTraffic(trafficApiKey) }
    LaunchedEffect(overlays, places, results) { overlays?.setPlaces(places, results) }
    LaunchedEffect(overlays, incidents) { overlays?.setIncidents(incidents) }
    LaunchedEffect(overlays, turnArrow) { overlays?.setTurnArrow(turnArrow) }

    LaunchedEffect(map, cameraRequest?.token) {
        val m = map ?: return@LaunchedEffect
        when (val r = cameraRequest) {
            is CameraRequest.Center -> m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(r.point.lat, r.point.lon)).zoom(r.zoom ?: max(m.cameraPosition.zoom, 15.0)).build(),
                ), 600,
            )
            is CameraRequest.Fit -> if (r.points.size >= 2) {
                val side = contentPadding.calculateStartPadding(layoutDirection) + contentPadding.calculateEndPadding(layoutDirection)
                val high = contentPadding.calculateTopPadding() + contentPadding.calculateBottomPadding()
                FitCamera.of(r.points, mapView.width / density.density.toDouble() - side.value, mapView.height / density.density.toDouble() - high.value)?.let { (at, zoom) ->
                    m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(at.lat, at.lon)).zoom(zoom).bearing(0.0).tilt(0.0).build()), 700)
                }
            } else if (r.points.size == 1) {
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(r.points[0].lat, r.points[0].lon), 15.0), 600)
            }
            is CameraRequest.PanBy -> m.scrollBy(-r.dxPx, -r.dyPx)
            // A pinch comes as many small steps: each one counts at once, an animation would swallow them.
            is CameraRequest.ZoomBy -> if (abs(r.delta) < 0.5) m.moveCamera(CameraUpdateFactory.zoomBy(r.delta)) else m.animateCamera(CameraUpdateFactory.zoomBy(r.delta), 250)
            null -> Unit
        }
    }

    // Player arrow and following camera, moved together on every frame until nothing changes any more.
    LaunchedEffect(overlays, map) {
        val o = overlays ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        var entry = 1.0
        var entryFrom: CameraPosition? = null
        var lastFrame = 0L
        var offLine: RoadLine? = null
        while (true) {
            val target = currentPlayer
            val road = currentRoad
            val mode = currentFollow
            val zoomWanted = currentFollowZoom
            if (target == null) {
                fresh = false
                o.setPlayer(null)
                o.setRouteHead(emptyList(), null)
                snapshotFlow { currentPlayer }.first { it != null }
                continue
            }
            glide.retarget(target, road, lateS = if (target.atMs > 0) (android.os.SystemClock.elapsedRealtime() - target.atMs) / 1000.0 else 0.0)
            if (mode == FollowMode.NONE) appliedFollow = FollowMode.NONE
            if (mode != appliedFollow) {
                // Recenter: ease to the player at street zoom, north-up and flat (FOLLOW) or turned to the heading and
                // tilted (HEADING_UP), while the arrow keeps moving. From far away, fly there first.
                if (fresh) m.moveCamera(CameraUpdateFactory.newCameraPosition(FollowCamera.start(target, mode, zoomWanted)))
                val at = m.cameraPosition.target
                val far = !fresh && (at == null || Geo.distance(GeoPoint(at.latitude.coerceIn(-90.0, 90.0), at.longitude.wrapLon()), target.point) > FAR_M || m.cameraPosition.zoom < 12)
                if (far) {
                    withContext(NonCancellable) { m.animateTo(FollowCamera.position(target.point, target.headingDeg, mode), FollowCamera.ENTRY_MS) }
                    lastFrame = 0L
                }
                entry = if (far || fresh) 1.0 else 0.0
                entryFrom = m.cameraPosition
                appliedFollow = mode
            }
            fresh = false
            var zoomSettled = false
            do {
                val now = withFrameNanos { it }
                val dt = (if (lastFrame == 0L) 0.0 else (now - lastFrame) / 1e9).coerceIn(0.0, 0.5)
                lastFrame = now
                val shown = glide.frame(dt) ?: break
                o.setPlayer(shown)
                val head = currentRoutes.firstOrNull { it.primary }?.head
                val tripRoad = currentTripRoad
                val line = glide.onLine?.takeIf { it.first.points === tripRoad } ?: tripRoad?.takeIf { head != null }?.let { points -> offLine?.takeIf { it.points === points } ?: RoadLine(points).also { offLine = it } }?.let { it to head!!.from }
                o.setRouteHead(if (head == null || line == null) emptyList() else line.first.slice(line.second, head.to), head?.jam)
                val following = currentFollow
                if (following != FollowMode.NONE && following == appliedFollow) {
                    // Orientation is always the mode's own; the zoom eases toward [followZoom], or stays the user's.
                    val zoom = m.cameraPosition.zoom
                    val want = currentFollowZoom
                    zoomSettled = want == null || abs(want - zoom) <= 0.01
                    val to = FollowCamera.position(shown.point, shown.headingDeg, following)
                    if (entry < 1.0) {
                        entry = (entry + dt * 1000 / FollowCamera.ENTRY_MS).coerceAtMost(1.0)
                        m.moveCamera(CameraUpdateFactory.newCameraPosition(FollowCamera.between(entryFrom!!, to, entry, want)))
                    } else {
                        val next = if (want == null || zoomSettled) zoom else zoom + (want - zoom) * (1 - exp(-dt / ZOOM_TIME_CONSTANT_S))
                        m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(to).zoom(next).build()))
                    }
                } else {
                    zoomSettled = true
                    entry = 1.0
                }
                val changed = currentRoad !== road || currentFollow != mode || currentPlayer.let { it !== target && (it == null || !PlayerDeadband.same(it, target)) }
            } while (!changed && !(glide.settled && zoomSettled && entry >= 1.0))
            // At rest: no frames until something real changes.
            if (glide.settled && zoomSettled && entry >= 1.0) {
                snapshotFlow { Follow(currentPlayer, currentRoad, currentFollow, currentFollowZoom) }.first {
                    it.road !== road || it.mode != mode || it.zoom != zoomWanted || it.player == null || !PlayerDeadband.same(it.player, target)
                }
                lastFrame = 0L
            }
        }
    }
}

private fun MapView.redrawAtFullSize(resized: Boolean) {
    val surface = (0 until childCount).map(::getChildAt).filterIsInstance<SurfaceView>().firstOrNull()
    if (resized && surface is SurfaceHolder.Callback && surface.width > 0 && surface.holder.surface.isValid) surface.surfaceChanged(surface.holder, PixelFormat.RGBA_8888, surface.width, surface.height)
    getMapAsync { it.triggerRepaint() }
}

private val REDRAW_AFTER_MS = listOf(0L, 400L, 1_500L)
private const val SETTLE_FRAMES = 12

private class Follow(val player: PlayerMarker?, val road: List<GeoPoint>?, val mode: FollowMode, val zoom: Double?)

/** Photos between the ground and the roads: roads become see-through, blocks and terrain shading go. */
internal object Satellite {
    fun addTo(style: Style, key: String) {
        val tiles = org.maplibre.android.style.sources.TileSet("2.1.0", TrafficConfig.satelliteUrl(key)).apply { maxZoom = 19f }
        style.addSource(org.maplibre.android.style.sources.RasterSource("wp-satellite", tiles, 256))
        val firstRoad = style.layers.firstOrNull { it is org.maplibre.android.style.layers.LineLayer && (it.id.startsWith("tunnel") || it.id.startsWith("road-")) }
        val photos = org.maplibre.android.style.layers.RasterLayer("wp-satellite", "wp-satellite")
        if (firstRoad != null) style.addLayerBelow(photos, firstRoad.id) else style.addLayer(photos)
        style.layers.forEach { l ->
            when {
                l is org.maplibre.android.style.layers.FillExtrusionLayer -> style.removeLayer(l)
                l is org.maplibre.android.style.layers.LineLayer && (l.id.startsWith("road-") || l.id.startsWith("bridge-") || l.id.startsWith("path") || l.id.startsWith("tunnel")) ->
                    l.setProperties(org.maplibre.android.style.layers.PropertyFactory.lineOpacity(if (l.id.endsWith("-casing")) 0f else 0.38f))
            }
        }
    }
}

/** How close the camera sits while driving: a wide view at speed, close in for the turn. */
object DriveZoom {
    private val STEPS = listOf(10.0 to 17.6, 35.0 to 17.2, 60.0 to 16.6, 90.0 to 15.9, 120.0 to 15.3)

    fun at(speedMps: Double, metersToTurn: Double?): Double {
        // In between the steps, so holding a speed near one of them does not pump the zoom in and out.
        val kmh = (speedMps * 3.6).coerceIn(STEPS.first().first, STEPS.last().first)
        val i = STEPS.indexOfLast { it.first <= kmh }.coerceAtMost(STEPS.size - 2)
        val (k0, z0) = STEPS[i]
        val (k1, z1) = STEPS[i + 1]
        val cruising = z0 + (z1 - z0) * (kmh - k0) / (k1 - k0)
        // Start closing in about 12 seconds before the turn.
        val near = metersToTurn != null && metersToTurn < maxOf(120.0, speedMps * 12)
        return if (near) maxOf(cruising, 17.4) else cruising
    }
}

/** Where the camera goes when following starts (the recenter button). */
internal object FollowCamera {
    const val FOLLOW_ZOOM = 17.0
    const val HEADING_UP_ZOOM = 17.5
    const val HEADING_UP_TILT = 45.0
    const val ENTRY_MS = 650

    fun position(point: GeoPoint, headingDeg: Double, mode: FollowMode): CameraPosition = CameraPosition.Builder()
        .target(LatLng(point.lat, point.lon))
        .zoom(if (mode == FollowMode.HEADING_UP) HEADING_UP_ZOOM else FOLLOW_ZOOM)
        .bearing(if (mode == FollowMode.HEADING_UP) headingDeg else 0.0)
        .tilt(if (mode == FollowMode.HEADING_UP) HEADING_UP_TILT else 0.0)
        .build()

    /** Where a map that opens while following begins: already there, with the zoom it would ease to. */
    fun start(player: PlayerMarker, mode: FollowMode, zoom: Double?): CameraPosition =
        position(player.point, player.headingDeg, mode).let { if (zoom == null) it else CameraPosition.Builder(it).zoom(zoom).build() }

    /** The way from one camera to another, [t] of 0..1, gentle at both ends. */
    fun between(from: CameraPosition, to: CameraPosition, t: Double, zoom: Double?): CameraPosition {
        val e = t * t * (3 - 2 * t)
        val a = from.target ?: return to
        val b = to.target ?: return to
        return CameraPosition.Builder()
            .target(LatLng(a.latitude + (b.latitude - a.latitude) * e, a.longitude + (b.longitude - a.longitude) * e))
            .zoom(from.zoom + ((zoom ?: to.zoom) - from.zoom) * e)
            .bearing(Geo.normalizeDegrees(from.bearing + Geo.angleDelta(from.bearing, to.bearing) * e))
            .tilt(from.tilt + (to.tilt - from.tilt) * e)
            .build()
    }
}

/** Animates the camera and returns when it has arrived (or was interrupted). */
private suspend fun MapLibreMap.animateTo(position: CameraPosition, durationMs: Int) = suspendCancellableCoroutine { cont ->
    animateCamera(CameraUpdateFactory.newCameraPosition(position), durationMs, object : MapLibreMap.CancelableCallback {
        override fun onFinish() { if (cont.isActive) cont.resume(Unit) }
        override fun onCancel() { if (cont.isActive) cont.resume(Unit) }
    })
}

/** Changes smaller than these are not worth a frame (SPEC.md §13: no work when nothing visibly changes). */
internal object PlayerDeadband {
    const val HEADING_DEG = 1.5
    const val POSITION_M = 0.5
    const val CONE_DEG = 10.0

    fun same(a: PlayerMarker, b: PlayerMarker): Boolean =
        (a.timeMs == b.timeMs || maxOf(a.speedMps ?: 0.0, b.speedMps ?: 0.0) < 0.3) &&
        kotlin.math.abs(Geo.angleDelta(a.headingDeg, b.headingDeg)) < HEADING_DEG &&
            Geo.distance(a.point, b.point) < POSITION_M &&
            kotlin.math.abs(a.coneWidthDeg - b.coneWidthDeg) < CONE_DEG &&
            kotlin.math.abs(a.accuracyMeters - b.accuracyMeters) < 2f
}

/** Farther away than this, recentring flies instead of sliding. */
private const val FAR_M = 3_000.0
private const val ZOOM_TIME_CONSTANT_S = 1.1

private fun Double.wrapLon(): Double {
    var l = this
    while (l > 180) l -= 360
    while (l < -180) l += 360
    return l
}

