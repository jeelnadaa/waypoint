package io.github.jeelnadaa.waypoint.car

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.core.map.CameraRequest
import io.github.jeelnadaa.waypoint.core.map.FollowMode
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import io.github.jeelnadaa.waypoint.core.model.Route
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.ln

/** What the car map shows beyond the trip itself: camera mode, gestures, route previews. Screens drive it. */
class CarMapController {
    private val _follow = MutableStateFlow(FollowMode.FOLLOW)
    val follow: StateFlow<FollowMode> = _follow.asStateFlow()
    private val _camera = MutableStateFlow<CameraRequest?>(null)
    val camera: StateFlow<CameraRequest?> = _camera.asStateFlow()
    /** Map area not covered by the car's template cards, so the player stays in view. */
    private val _padding = MutableStateFlow(PaddingValues(0.dp))
    val padding: StateFlow<PaddingValues> = _padding.asStateFlow()
    private val _preview = MutableStateFlow<List<Route>>(emptyList())
    /** Routes shown while choosing one (first = highlighted). */
    val preview: StateFlow<List<Route>> = _preview.asStateFlow()
    private val _selected = MutableStateFlow(0)
    /** The one of [preview] that is highlighted; the others are grey. */
    val selected: StateFlow<Int> = _selected.asStateFlow()
    private val _pin = MutableStateFlow<GeoPoint?>(null)
    /** Destination marker while previewing. */
    val pin: StateFlow<GeoPoint?> = _pin.asStateFlow()
    /** The zoom the driver chose while the map follows; null leaves it to the speed and the next turn. */
    private val _zoom = MutableStateFlow<Double?>(null)
    val zoom: StateFlow<Double?> = _zoom.asStateFlow()
    private var token = 0L
    private var done = 0L
    private var zoomNow = 17.0
    private var before = FollowMode.FOLLOW
    /** What the map shows as a whole, until the driver moves it: shown again when the car's panels leave another part free. */
    private var fitted: List<GeoPoint>? = null
    private var showingWays = false

    /** The map did this request. Fingers may report faster than it draws, so what still waits is added up. */
    fun handled(request: CameraRequest?) { request?.let { done = it.token } }

    /** Where the camera came to rest. */
    fun rested(zoom: Double) { zoomNow = zoom }

    fun panBy(dxPx: Float, dyPx: Float) {
        _follow.value = FollowMode.NONE
        fitted = null
        val waiting = (_camera.value as? CameraRequest.PanBy)?.takeIf { it.token > done }
        _camera.value = CameraRequest.PanBy(dxPx + (waiting?.dxPx ?: 0f), dyPx + (waiting?.dyPx ?: 0f), ++token)
    }

    /** While following, the camera moves every frame and would swallow a zoom of its own: it is told what to aim for. */
    fun zoomBy(delta: Double) {
        if (_follow.value != FollowMode.NONE) {
            _zoom.value = ((_zoom.value ?: zoomNow) + delta).coerceIn(4.0, 20.0)
            return
        }
        fitted = null
        val waiting = (_camera.value as? CameraRequest.ZoomBy)?.takeIf { it.token > done }
        _camera.value = CameraRequest.ZoomBy(delta + (waiting?.delta ?: 0.0), ++token)
    }

    /** Pinch: the car reports a scale factor; the map zooms in powers of two. */
    fun scale(factor: Float) {
        if (factor > 0f) zoomBy(ln(factor.toDouble()) / ln(2.0))
    }

    fun recenter(headingUp: Boolean) {
        _zoom.value = null
        fitted = null
        _follow.value = if (headingUp) FollowMode.HEADING_UP else FollowMode.FOLLOW
    }

    fun showPreview(routes: List<Route>, destination: GeoPoint) {
        if (_pin.value == null) before = _follow.value
        _preview.value = routes
        _pin.value = destination
        _follow.value = FollowMode.NONE
        _selected.value = 0
        fit(routes.flatMap { it.points }.ifEmpty { listOf(destination) })
    }

    fun select(index: Int) {
        if (index in _preview.value.indices) _selected.value = index
    }

    /** All ways of the running trip at once, from here to the end. */
    fun showWays(points: List<GeoPoint>) {
        if (_pin.value != null || points.size < 2) return
        if (!showingWays) before = _follow.value
        showingWays = true
        _follow.value = FollowMode.NONE
        fit(points)
    }

    /** Back to the arrow, unless that has happened already. */
    fun hideWays() {
        if (!showingWays) return
        showingWays = false
        fitted = null
        if (_follow.value == FollowMode.NONE) _follow.value = before
    }

    private fun fit(points: List<GeoPoint>) {
        fitted = points
        _camera.value = CameraRequest.Fit(points, ++token)
    }

    /** Back to where the map was: a preview that led to nothing must not leave the driver looking at it. */
    fun clearPreview() {
        if (_pin.value != null && _follow.value == FollowMode.NONE) _follow.value = before
        _preview.value = emptyList()
        _selected.value = 0
        _pin.value = null
        fitted = null
    }

    fun setVisibleArea(left: Int, top: Int, right: Int, bottom: Int, width: Int, height: Int, dpi: Int) {
        val px = dpi / 160f
        val padding = PaddingValues(
            start = (left / px).dp, top = (top / px).dp,
            end = ((width - right).coerceAtLeast(0) / px).dp, bottom = ((height - bottom).coerceAtLeast(0) / px).dp,
        )
        if (padding == _padding.value) return
        _padding.value = padding
        fitted?.let(::fit)
    }
}
