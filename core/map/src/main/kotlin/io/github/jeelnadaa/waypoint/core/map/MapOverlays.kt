package io.github.jeelnadaa.waypoint.core.map

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import io.github.jeelnadaa.waypoint.core.model.GeoPoint
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.circleBlur
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.geojson.Polygon
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circlePitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconPitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.lineBlur
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import kotlin.math.cos

/** Sources and layers the app draws on top of a theme style. */
internal class MapOverlays(private val style: Style, private val colors: MapOverlayColors, private val density: Float, private val font: android.graphics.Typeface = android.graphics.Typeface.DEFAULT_BOLD) {
    private val routes = GeoJsonSource(SRC_ROUTES)
    private val callouts = GeoJsonSource(SRC_CALLOUTS)
    private val head = GeoJsonSource(SRC_HEAD, GeoJsonOptions().withSynchronousUpdate(true))
    private var headShown = false
    private val markers = GeoJsonSource(SRC_MARKERS)
    /** Applied in the same frame as the camera: otherwise the arrow trembles against the map while driving. */
    private val player = GeoJsonSource(SRC_PLAYER, GeoJsonOptions().withSynchronousUpdate(true))
    private val explored = GeoJsonSource(SRC_EXPLORED)
    private val fogLayer: FillLayer
    private val exploredLayer: CircleLayer
    private val accuracyLayer: CircleLayer
    private val calloutImages = HashSet<String>()
    private var lastAccuracyKey = ""
    private var activeTrafficKey: String? = null
    /** Routes go above the 3D buildings but below every name; traffic goes below the buildings, on the roads. */
    private val firstSymbolId: String? = style.layers.dropWhile { it !is FillExtrusionLayer }.firstOrNull { it is SymbolLayer }?.id
        ?: style.layers.firstOrNull { it is SymbolLayer }?.id
    private val trafficAnchorId: String? = style.layers.firstOrNull { it is SymbolLayer }?.id
    private val incidents = GeoJsonSource(SRC_INCIDENTS)
    private val turn = GeoJsonSource(SRC_TURN)

    init {
        style.addImage(IMG_ARROW, MarkerBitmaps.arrow(colors.arrow, colors.player, colors.playerStroke, density))
        MarkerBitmaps.CONE_WIDTHS.forEach { style.addImage("wp-cone-$it", MarkerBitmaps.cone(colors.player, it, density)) }
        style.addImage(IMG_PIN, MarkerBitmaps.pin(colors.poiShape, colors.route, colors.playerStroke, density))
        style.addImage(IMG_STOP, MarkerBitmaps.dot(colors.poiShape, colors.route, colors.playerStroke, density))
        style.addImage(IMG_SAVED, MarkerBitmaps.dot(colors.poiShape, colors.playerStroke, colors.route, density, sizeDp = 20))
        style.addImage(IMG_TURN, MarkerBitmaps.turnHead(TURN_COLOR, colors.routeCasing, density))

        // Place routes beneath the first symbol layer so surrounding road/place names stay legible.
        val firstSymbol = firstSymbolId
        fun addBelowSymbols(layer: org.maplibre.android.style.layers.Layer) {
            if (firstSymbol != null) style.addLayerBelow(layer, firstSymbol) else style.addLayer(layer)
        }

        style.addSource(explored)
        // Fog of war: one world-sized polygon, then explored cells glowing through (hidden until enabled).
        style.addSource(GeoJsonSource(SRC_FOG, Feature.fromGeometry(Polygon.fromLngLats(listOf(listOf(
            Point.fromLngLat(-180.0, -85.0), Point.fromLngLat(180.0, -85.0), Point.fromLngLat(180.0, 85.0),
            Point.fromLngLat(-180.0, 85.0), Point.fromLngLat(-180.0, -85.0),
        ))))))
        fogLayer = FillLayer(LYR_FOG, SRC_FOG).withProperties(fillColor(colors.fog), fillOpacity(0.62f), visibility(Property.NONE))
        style.addLayer(fogLayer)
        // A cell is ~22 m: radius in px follows the zoom so explored ground reads as a continuous glow.
        exploredLayer = CircleLayer(LYR_EXPLORED, SRC_EXPLORED).withProperties(
            circleColor(colors.player), circleOpacity(0.32f), circleBlur(0.6f),
            circleRadius(Expression.interpolate(Expression.exponential(2f), Expression.zoom(), Expression.stop(10, 0.3f), Expression.stop(20, 300f))),
            circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP), visibility(Property.NONE),
        )
        style.addLayer(exploredLayer)
        style.addSource(routes)
        style.addSource(head)
        style.addSource(callouts)
        style.addSource(markers)
        style.addSource(player)
        style.addSource(incidents)
        style.addSource(turn)

        // Lines grow with the zoom, so they always sit on their road.
        fun wide(at10: Float, at16: Float, at19: Float) = lineWidth(Expression.interpolate(Expression.exponential(1.4f), Expression.zoom(),
            Expression.stop(10, at10), Expression.stop(16, at16), Expression.stop(19, at19)))
        val isPrimary = Expression.eq(Expression.get("primary"), Expression.literal(true))
        val isFuture = Expression.eq(Expression.get("futureLeg"), Expression.literal(true))
        val isAlt = Expression.all(Expression.not(isPrimary), Expression.not(isFuture), Expression.not(Expression.has("altJam")))
        addBelowSymbols(LineLayer(LYR_ROUTE_ALT_CASING, SRC_ROUTES).withFilter(isAlt).withProperties(
            lineColor(colors.routeCasing), wide(7f, 11f, 18f), lineOpacity(0.55f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND),
        ))
        addBelowSymbols(LineLayer(LYR_ROUTE_ALT, SRC_ROUTES).withFilter(isAlt).withProperties(
            lineColor(colors.routeAlt), wide(4.5f, 7.5f, 13f), lineOpacity(0.95f), lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND),
        ))
        // Slow stretches on another way: to be seen, but as grey as the way itself.
        fun muted(jam: Int) = Expression.color(mix(jam, colors.routeAlt, 0.45f))
        addBelowSymbols(LineLayer("wp-route-alt-jam", SRC_ROUTES).withFilter(Expression.has("altJam")).withProperties(
            lineColor(Expression.match(Expression.get("altJam"), muted(colors.traffic.moderate),
                Expression.stop("HEAVY", muted(colors.traffic.heavy)), Expression.stop("STOPPED", muted(colors.traffic.severe)))),
            wide(4.5f, 7.5f, 13f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        addBelowSymbols(LineLayer(LYR_ROUTE_FUTURE, SRC_ROUTES).withFilter(isFuture).withProperties(
            lineColor(colors.route), lineWidth(5.5f), lineOpacity(0.5f), lineDasharray(arrayOf(2f, 2f)),
            lineCap(Property.LINE_CAP_BUTT), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        val isLine = Expression.all(isPrimary, Expression.not(Expression.has("jam")))
        if (colors.routeGlow) addBelowSymbols(LineLayer("wp-route-glow", SRC_ROUTES).withFilter(isLine).withProperties(
            lineColor(colors.route), wide(18f, 30f, 46f), lineBlur(14f), lineOpacity(0.55f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        addBelowSymbols(LineLayer(LYR_ROUTE_CASING, SRC_ROUTES).withFilter(isLine).withProperties(
            lineColor(colors.routeCasing), wide(8f, 13.5f, 22f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        addBelowSymbols(LineLayer("wp-route-head-casing", SRC_HEAD).withProperties(
            lineColor(colors.routeCasing), wide(8f, 13.5f, 22f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        addBelowSymbols(LineLayer(LYR_ROUTE, SRC_ROUTES).withFilter(isLine).withProperties(
            lineColor(colors.route), wide(5f, 9f, 16f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
            *listOfNotNull(colors.routeDash?.let { lineDasharray(it.toTypedArray()) }).toTypedArray(),
        ))
        addBelowSymbols(LineLayer("wp-route-head", SRC_HEAD).withFilter(Expression.not(Expression.has("jam"))).withProperties(
            lineColor(colors.route), wide(5f, 9f, 16f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
            *listOfNotNull(colors.routeDash?.let { lineDasharray(it.toTypedArray()) }).toTypedArray(),
        ))
        val jamColor = Expression.match(Expression.get("jam"), Expression.color(colors.traffic.moderate),
            Expression.stop("HEAVY", Expression.color(colors.traffic.heavy)), Expression.stop("STOPPED", Expression.color(colors.traffic.severe)))
        addBelowSymbols(LineLayer("wp-route-head-jam", SRC_HEAD).withFilter(Expression.has("jam")).withProperties(
            lineColor(jamColor), wide(5f, 9f, 16f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        addBelowSymbols(LineLayer("wp-route-jam", SRC_ROUTES).withFilter(Expression.has("jam")).withProperties(
            lineColor(jamColor),
            wide(5f, 9f, 16f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        val isHead = Expression.has("bearing")
        addBelowSymbols(LineLayer("wp-turn-casing", SRC_TURN).withFilter(Expression.not(isHead)).withProperties(
            lineColor(colors.routeCasing), wide(4f, 8.5f, 15f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
        addBelowSymbols(LineLayer("wp-turn", SRC_TURN).withFilter(Expression.not(isHead)).withProperties(
            lineColor(TURN_COLOR), wide(3f, 5.5f, 11f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
        addBelowSymbols(SymbolLayer("wp-turn-head", SRC_TURN).withFilter(isHead).withProperties(
            iconImage(IMG_TURN), iconRotate(Expression.get("bearing")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP), iconAllowOverlap(true), iconIgnorePlacement(true)))
        style.addLayer(SymbolLayer(LYR_INCIDENTS, SRC_INCIDENTS).withProperties(
            iconImage(Expression.get("icon")), iconAllowOverlap(true), iconIgnorePlacement(true),
        ))
        style.addLayer(SymbolLayer(LYR_ROUTE_CALLOUTS, SRC_CALLOUTS).withProperties(
            iconImage(Expression.get("icon")),
            iconAnchor(Property.ICON_ANCHOR_CENTER),
            iconAllowOverlap(true), iconIgnorePlacement(true),
        ))
        style.addLayer(SymbolLayer(LYR_MARKERS, SRC_MARKERS).withProperties(
            iconImage(Expression.get("icon")),
            iconAnchor(Expression.get("anchor")),
            iconAllowOverlap(true), iconIgnorePlacement(true),
            textField(Expression.get("label")), textFont(arrayOf("Noto Sans Bold")), textSize(12f),
            textColor(colors.onRoute), textAllowOverlap(true), textIgnorePlacement(true),
        ))
        accuracyLayer = CircleLayer(LYR_ACCURACY, SRC_PLAYER).withProperties(
            circleRadius(0f), circleColor(colors.player), circleOpacity(0.12f),
            circleStrokeColor(colors.player), circleStrokeOpacity(0.35f), circleStrokeWidth(1f),
            circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
        )
        style.addLayer(accuracyLayer)
        val rotate = listOf(
            iconRotate(Expression.get("bearing")),
            iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            iconAllowOverlap(true), iconIgnorePlacement(true),
        )
        style.addLayer(SymbolLayer(LYR_CONE, SRC_PLAYER).withProperties(iconImage(Expression.get("cone")), *rotate.toTypedArray()))
        style.addLayer(SymbolLayer(LYR_ARROW, SRC_PLAYER).withProperties(iconImage(IMG_ARROW), *rotate.toTypedArray()))
    }

    fun setFog(cells: List<GeoPoint>?) {
        val v = if (cells == null) Property.NONE else Property.VISIBLE
        fogLayer.setProperties(visibility(v))
        exploredLayer.setProperties(visibility(v))
        explored.setGeoJson(FeatureCollection.fromFeatures(cells.orEmpty().map { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) }))
    }

    /** Shows or hides the theme-colored TomTom v4 live traffic vector flow overlay beneath route lines. */
    fun setTraffic(apiKey: String?) {
        val clean = apiKey?.trim()?.takeIf { it.isNotEmpty() }
        if (clean == activeTrafficKey) return
        activeTrafficKey = clean
        if (style.getLayer(LYR_TRAFFIC) != null) style.removeLayer(LYR_TRAFFIC)
        if (style.getLayer(LYR_TRAFFIC_CASING) != null) style.removeLayer(LYR_TRAFFIC_CASING)
        if (style.getSource(SRC_TRAFFIC) != null) style.removeSource(SRC_TRAFFIC)
        if (clean == null) return
        val tileSet = TileSet("2.1.0", TrafficConfig.tileUrl(clean)).apply {
            minZoom = TrafficConfig.MIN_ZOOM
            maxZoom = TrafficConfig.MAX_ZOOM
        }
        style.addSource(VectorSource(SRC_TRAFFIC, tileSet))
        val tr = colors.traffic
        val flowColor = Expression.interpolate(
            Expression.linear(),
            Expression.coalesce(Expression.get(TrafficConfig.PROP_LEVEL), Expression.literal(1.0)),
            Expression.stop(TrafficConfig.LEVEL_SEVERE, Expression.color(tr.severe)),
            Expression.stop(TrafficConfig.LEVEL_HEAVY, Expression.color(tr.heavy)),
            Expression.stop(TrafficConfig.LEVEL_MODERATE, Expression.color(tr.moderate)),
            Expression.stop(TrafficConfig.LEVEL_FREE, Expression.color(tr.free)),
        )
        val casingWidth = Expression.interpolate(
            Expression.linear(),
            Expression.zoom(),
            Expression.stop(8, 2.8f),
            Expression.stop(12, 4.6f),
            Expression.stop(16, 7.6f),
            Expression.stop(19, 10.6f),
        )
        val flowWidth = Expression.interpolate(
            Expression.linear(),
            Expression.zoom(),
            Expression.stop(8, 1.5f),
            Expression.stop(12, 2.8f),
            Expression.stop(16, 5.2f),
            Expression.stop(19, 8.0f),
        )
        // Dark halo keeps green free-flow lines legible on green worlds (Tactical Ops, Blockworld).
        val casing = LineLayer(LYR_TRAFFIC_CASING, SRC_TRAFFIC).apply {
            sourceLayer = TrafficConfig.SOURCE_LAYER
            setProperties(
                lineColor(colors.routeCasing),
                lineWidth(casingWidth),
                lineOpacity(0.55f),
                lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        val layer = LineLayer(LYR_TRAFFIC, SRC_TRAFFIC).apply {
            sourceLayer = TrafficConfig.SOURCE_LAYER
            setProperties(
                lineColor(flowColor),
                lineWidth(flowWidth),
                lineOpacity(0.88f),
                lineCap(Property.LINE_CAP_ROUND),
                lineJoin(Property.LINE_JOIN_ROUND),
            )
        }
        val anchor = listOf(trafficAnchorId, LYR_ROUTE_ALT_CASING, firstSymbolId).firstOrNull { it != null && style.getLayer(it) != null }
        if (anchor != null) {
            style.addLayerBelow(casing, anchor)
            style.addLayerBelow(layer, anchor)
        } else {
            style.addLayer(casing)
            style.addLayer(layer)
        }
    }

    fun setRoutes(list: List<MapRoute>) {
        // Alternatives and future legs first so the primary current leg draws on top.
        val features = list.sortedBy { if (it.primary) 2 else if (it.futureLeg) 1 else 0 }.filter { it.points.size >= 2 }.map { r ->
            Feature.fromGeometry(LineString.fromLngLats(r.points.map { Point.fromLngLat(it.lon, it.lat) })).apply {
                addBooleanProperty("primary", r.primary)
                addBooleanProperty("futureLeg", r.futureLeg)
                addNumberProperty("routeIndex", r.index)
            }
        }
        val jams = list.filterNot { it.futureLeg }.flatMap { r -> r.jams.map { r.primary to it } }.filter { it.second.points.size >= 2 }.map { (primary, j) ->
            Feature.fromGeometry(LineString.fromLngLats(j.points.map { Point.fromLngLat(it.lon, it.lat) })).apply {
                addBooleanProperty("primary", primary)
                addStringProperty(if (primary) "jam" else "altJam", j.level.name)
            }
        }
        routes.setGeoJson(FeatureCollection.fromFeatures(features + jams))

        // Bitmaps are kept by key, so moving on stays cheap.
        val activeKeys = HashSet<String>()
        val calloutFeatures = list.sortedBy { it.primary }.mapNotNull { r ->
            val label = r.callout?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val pt = r.calloutPoint ?: return@mapNotNull null
            val styleKey = if (r.primary) "p" else if (r.faster) "f" else "a"
            val imgKey = "wp-co-$styleKey-${label.hashCode()}"
            activeKeys += imgKey
            if (calloutImages.add(imgKey)) {
                style.addImage(imgKey, RouteLabel.draw(label, colors, font, r.primary, r.faster, density))
            }
            Feature.fromGeometry(Point.fromLngLat(pt.lon, pt.lat)).apply {
                addStringProperty("icon", imgKey)
                addNumberProperty("routeIndex", r.index)
                addBooleanProperty("primary", r.primary)
            }
        }
        calloutImages.retainAll { key ->
            if (key in activeKeys) true else {
                try { style.removeImage(key) } catch (_: Exception) { }
                false
            }
        }
        callouts.setGeoJson(FeatureCollection.fromFeatures(calloutFeatures))
    }

    /** The short stretch from the arrow to where the route line begins, every frame. Drawn backwards, so dashes stand still. */
    fun setRouteHead(points: List<GeoPoint>, jam: io.github.jeelnadaa.waypoint.core.model.JamLevel?) {
        if (points.size < 2) {
            if (headShown) head.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            headShown = false
            return
        }
        headShown = true
        head.setGeoJson(Feature.fromGeometry(LineString.fromLngLats(points.asReversed().map { Point.fromLngLat(it.lon, it.lat) })).apply {
            jam?.let { addStringProperty("jam", it.name) }
        })
    }

    /** The next turn as an arrow painted on the road; empty = none. */
    fun setTurnArrow(points: List<GeoPoint>) {
        if (points.size < 2) {
            turn.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val tip = points.last()
        val head = Feature.fromGeometry(Point.fromLngLat(tip.lon, tip.lat)).apply {
            addNumberProperty("bearing", io.github.jeelnadaa.waypoint.core.model.Geo.bearing(points[points.size - 2], tip))
        }
        turn.setGeoJson(FeatureCollection.fromFeatures(listOf(Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) })), head)))
    }

    private var hasPlaces = false

    /** Parts of town have a name on the map but no badge. */
    private val TEXT_ONLY = setOf("locality", "junction")

    /** Places from the downloaded database, and search results. The world's style owns how they look. */
    fun setPlaces(places: List<MapPlace>, results: List<MapPlace>) {
        fun put(source: String, list: List<MapPlace>) = style.getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(list.map { p ->
            Feature.fromGeometry(Point.fromLngLat(p.point.lon, p.point.lat)).apply {
                addStringProperty("name", p.name)
                addStringProperty("icon", if (source == "places" && p.icon in TEXT_ONLY) "" else p.icon.ifEmpty { "star" })
                addNumberProperty("rank", p.rank)
                addStringProperty("wpId", p.id)
            }
        }))
        if (places.isNotEmpty() || results.isNotEmpty() || hasPlaces) {
            put("places", places)
            put("results", results)
        }
        hasPlaces = places.isNotEmpty() || results.isNotEmpty()
    }

    fun setIncidents(list: List<io.github.jeelnadaa.waypoint.core.model.TrafficIncident>) = incidents.setGeoJson(FeatureCollection.fromFeatures(list.map { i ->
        Feature.fromGeometry(Point.fromLngLat(i.point.lon, i.point.lat)).apply {
            addStringProperty("icon", when (i.kind) {
                io.github.jeelnadaa.waypoint.core.model.IncidentKind.ACCIDENT -> "road-accident"
                io.github.jeelnadaa.waypoint.core.model.IncidentKind.CLOSED -> "roadblock"
                io.github.jeelnadaa.waypoint.core.model.IncidentKind.ROADWORKS -> "construction"
                else -> "caution"
            })
            addStringProperty("name", listOf(i.description, i.road).filter { it.isNotBlank() }.joinToString(" · "))
            addStringProperty("incident", i.kind.name)
        }
    }))

    fun setMarkers(list: List<MapMarker>) {
        val features = list.map { m ->
            Feature.fromGeometry(Point.fromLngLat(m.point.lon, m.point.lat)).apply {
                val (icon, anchor) = when (m.kind) {
                    MarkerKind.DESTINATION, MarkerKind.SELECTED -> IMG_PIN to "bottom"
                    MarkerKind.STOP -> IMG_STOP to "center"
                    MarkerKind.SAVED -> IMG_SAVED to "center"
                }
                addStringProperty("icon", icon)
                addStringProperty("anchor", anchor)
                addStringProperty("label", if (m.kind == MarkerKind.STOP) m.label else "")
            }
        }
        markers.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    fun setPlayer(p: PlayerMarker?) {
        if (p == null) {
            player.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
            return
        }
        val f = Feature.fromGeometry(Point.fromLngLat(p.point.lon, p.point.lat)).apply {
            addNumberProperty("bearing", p.headingDeg)
            addStringProperty("cone", MarkerBitmaps.coneName(p.coneWidthDeg))
        }
        player.setGeoJson(f)
        // Accuracy circle radius: metres -> pixels at every zoom, computed on the GPU from one expression.
        val key = "${p.accuracyMeters.toInt()}:${(p.point.lat * 100).toInt()}"
        if (key != lastAccuracyKey) {
            lastAccuracyKey = key
            val r0 = (p.accuracyMeters / (METERS_PER_PX_Z0 * cos(Math.toRadians(p.point.lat)))).toFloat()
            accuracyLayer.setProperties(circleRadius(
                Expression.interpolate(Expression.exponential(2f), Expression.zoom(),
                    Expression.stop(0, r0), Expression.stop(22, r0 * (1 shl 22))),
            ))
        }
    }

    companion object {
        /** MapLibre uses 512 px tiles: metres per px at zoom 0 on the equator. */
        private const val METERS_PER_PX_Z0 = 78271.517
        private const val SRC_ROUTES = "wp-routes"
        private const val SRC_CALLOUTS = "wp-callouts"
        private const val SRC_MARKERS = "wp-markers"
        private const val SRC_PLAYER = "wp-player"
        private const val SRC_FOG = "wp-fog"
        private const val SRC_EXPLORED = "wp-explored"
        private const val SRC_TRAFFIC = "wp-traffic"
        private const val SRC_INCIDENTS = "wp-incidents"
        private const val SRC_HEAD = "wp-head"
        private const val SRC_TURN = "wp-turn"
        internal const val LYR_INCIDENTS = "wp-incidents"
        private const val IMG_TURN = "wp-turn-head"
        private const val TURN_COLOR = 0xFFFFFFFF.toInt()
        private const val LYR_TRAFFIC_CASING = "wp-traffic-casing"
        private const val LYR_TRAFFIC = "wp-traffic-flow"
        private const val LYR_FOG = "wp-fog"
        private const val LYR_EXPLORED = "wp-explored"
        internal const val LYR_ROUTE_ALT_CASING = "wp-route-alt-casing"
        internal const val LYR_ROUTE_ALT = "wp-route-alt"
        internal const val LYR_ROUTE_FUTURE = "wp-route-future"
        internal const val LYR_ROUTE_CASING = "wp-route-casing"
        internal const val LYR_ROUTE = "wp-route"
        internal const val LYR_ROUTE_CALLOUTS = "wp-route-callouts"
        private const val LYR_MARKERS = "wp-markers"
        private const val LYR_ACCURACY = "wp-accuracy"
        private const val LYR_CONE = "wp-cone"
        private const val LYR_ARROW = "wp-arrow"
        private const val IMG_ARROW = "wp-arrow"
        private const val IMG_PIN = "wp-pin"
        private const val IMG_STOP = "wp-stop"
        private const val IMG_SAVED = "wp-saved"
    }
}
