package io.github.jeelnadaa.waypoint.core.map

import android.annotation.SuppressLint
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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import kotlin.coroutines.resume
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
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapView(context).apply {
            onCreate(null)
            contentDescription = "Map"
        }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var overlays by remember { mutableStateOf<MapOverlays?>(null) }
    // Remembered outside LaunchedEffect(overlays, map) so theme/day-night switches never re-fly the camera.
    var appliedFollow by remember { mutableStateOf(FollowMode.NONE) }
    val currentPlayer by rememberUpdatedState(player)
    val currentFollow by rememberUpdatedState(follow)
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
            CameraPosition.Builder().target(LatLng(start.lat, start.lon)).zoom(if (initialCenter == null) 2.0 else initialZoom).build(),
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
                val tapped = m.queryRenderedFeatures(box, *TAPPABLE_LAYERS)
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
                        featureCb(TappedFeature(rawName, cat, target))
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
        m.addOnCameraIdleListener {
            val pos = m.cameraPosition
            val target = pos.target ?: return@addOnCameraIdleListener
            val b = m.projection.visibleRegion.latLngBounds
            onIdle(VisibleArea(GeoPoint(target.latitude, target.longitude.wrapLon()), pos.zoom,
                b.latitudeSouth, b.longitudeWest, b.latitudeNorth, b.longitudeEast))
        }
        map = m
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

    LaunchedEffect(map, styleUri, colors) {
        val m = map ?: return@LaunchedEffect
        overlays = null
        val style = suspendCancellableCoroutine<Style> { cont -> m.setStyle(Style.Builder().fromUri(styleUri)) { cont.resume(it) } }
        overlays = MapOverlays(style, colors, density.density)
    }

    LaunchedEffect(overlays, routes) { overlays?.setRoutes(routes) }
    LaunchedEffect(overlays, markers) { overlays?.setMarkers(markers) }
    LaunchedEffect(overlays, explored) { overlays?.setFog(explored) }
    LaunchedEffect(overlays, trafficApiKey) { overlays?.setTraffic(trafficApiKey) }

    LaunchedEffect(map, cameraRequest?.token) {
        val m = map ?: return@LaunchedEffect
        when (val r = cameraRequest) {
            is CameraRequest.Center -> m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder().target(LatLng(r.point.lat, r.point.lon)).zoom(r.zoom ?: max(m.cameraPosition.zoom, 15.0)).build(),
                ), 600,
            )
            is CameraRequest.Fit -> if (r.points.size >= 2) {
                val bounds = LatLngBounds.Builder().includes(r.points.map { LatLng(it.lat, it.lon) }).build()
                val pad = (48 * density.density).toInt()
                m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad), 700)
            } else if (r.points.size == 1) {
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(r.points[0].lat, r.points[0].lon), 15.0), 600)
            }
            is CameraRequest.PanBy -> m.scrollBy(-r.dxPx, -r.dyPx)
            is CameraRequest.ZoomBy -> m.animateCamera(CameraUpdateFactory.zoomBy(r.delta), 250)
            null -> Unit
        }
    }

    // Player arrow: animate toward the latest target on every frame until it settles.
    LaunchedEffect(overlays, map) {
        val o = overlays ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        var shownPoint: GeoPoint? = null
        var shownHeading = 0.0
        var lastFrame = 0L
        // Deadband: compass noise of a fraction of a degree must not keep the arrow (and the GPU) busy.
        snapshotFlow { currentPlayer to currentFollow }.distinctUntilChanged { old, new ->
            val a = old.first
            val b = new.first
            old.second == new.second && (a === b || (a != null && b != null && PlayerDeadband.same(a, b)))
        }.collectLatest { (target, followMode) ->
            if (target == null) {
                o.setPlayer(null)
                return@collectLatest
            }
            if (followMode == FollowMode.NONE) appliedFollow = FollowMode.NONE
            if (followMode != FollowMode.NONE && followMode != appliedFollow) {
                // Recenter: fly to the player at street zoom, north-up and flat (FOLLOW) or turned to the
                // heading and tilted (HEADING_UP). Not cancelled by the next GPS fix, so it always lands.
                withContext(NonCancellable) {
                    if (shownPoint == null) shownHeading = target.headingDeg
                    m.animateTo(FollowCamera.position(target.point, shownHeading, followMode), FollowCamera.ENTRY_MS)
                    shownPoint = target.point
                    o.setPlayer(PlayerMarker(target.point, target.accuracyMeters, shownHeading, target.coneWidthDeg))
                    appliedFollow = followMode
                }
            }
            val from = shownPoint ?: target.point
            val jump = Geo.distance(from, target.point) > 250
            val startPoint = if (jump) target.point else from
            var t = 0f
            lastFrame = 0L
            while (true) {
                val now = withFrameNanos { it }
                val dt = if (lastFrame == 0L) 0.016 else ((now - lastFrame) / 1e9).coerceIn(0.0, 0.1)
                lastFrame = now
                t = (t + (dt / POSITION_GLIDE_S).toFloat()).coerceAtMost(1f)
                val p = GeoPoint(
                    startPoint.lat + (target.point.lat - startPoint.lat) * t,
                    startPoint.lon + (target.point.lon - startPoint.lon) * t,
                )
                val k = 1 - exp(-dt / HEADING_TIME_CONSTANT_S)
                shownHeading = Geo.normalizeDegrees(shownHeading + k * Geo.angleDelta(shownHeading, target.headingDeg))
                shownPoint = p
                o.setPlayer(PlayerMarker(p, target.accuracyMeters, shownHeading, target.coneWidthDeg))
                if (followMode != FollowMode.NONE) {
                    // Zoom is kept (the user may have zoomed); orientation is always the mode's own.
                    val builder = CameraPosition.Builder().target(LatLng(p.lat, p.lon))
                    if (followMode == FollowMode.HEADING_UP) builder.bearing(shownHeading).tilt(FollowCamera.HEADING_UP_TILT)
                    else builder.bearing(0.0).tilt(0.0)
                    m.moveCamera(CameraUpdateFactory.newCameraPosition(builder.build()))
                }
                val settled = t >= 1f && kotlin.math.abs(Geo.angleDelta(shownHeading, target.headingDeg)) < 0.3
                if (settled) break
            }
        }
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
        kotlin.math.abs(Geo.angleDelta(a.headingDeg, b.headingDeg)) < HEADING_DEG &&
            Geo.distance(a.point, b.point) < POSITION_M &&
            kotlin.math.abs(a.coneWidthDeg - b.coneWidthDeg) < CONE_DEG &&
            kotlin.math.abs(a.accuracyMeters - b.accuracyMeters) < 2f
}

private const val POSITION_GLIDE_S = 0.9
private const val HEADING_TIME_CONSTANT_S = 0.12

private val TAPPABLE_LAYERS = arrayOf(
    "poi-shop", "poi-major", "poi-mid", "poi-minor",
    "poi-dot-major", "poi-dot-mid", "poi-shop-dot",
    "aerodrome-label", "park-name", "mountain-peak", "housenumber",
)

private fun Double.wrapLon(): Double {
    var l = this
    while (l > 180) l -= 360
    while (l < -180) l += 360
    return l
}

