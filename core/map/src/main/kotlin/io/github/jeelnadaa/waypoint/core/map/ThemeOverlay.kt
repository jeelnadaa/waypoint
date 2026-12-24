package io.github.jeelnadaa.waypoint.core.map

import android.graphics.Color
import io.github.jeelnadaa.waypoint.core.themes.Contrast
import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
import io.github.jeelnadaa.waypoint.core.themes.ThemePack
import kotlin.math.pow

/** The colours and shapes the app draws over a world's map (route, player, pins), shared by phone and car. */
fun ThemePack.overlayColors(night: Boolean = manifest.ui.dark): MapOverlayColors = with(manifest.mapFor(night)) {
    MapOverlayColors(
        arrow = arrow,
        poiShape = poiShape,
        routeGlow = routeGlow,
        route = ThemeColor.parse(route),
        routeCasing = ThemeColor.parse(routeCasing),
        routeAlt = greyed(ThemeColor.parse(routeAlt)),
        player = ThemeColor.parse(player),
        playerStroke = ThemeColor.parse(playerStroke),
        routeDash = routeDash,
        fog = ThemeColor.parse(manifest.ui.surface),
        surface = ThemeColor.parse(manifest.ui.surface),
        onSurface = ThemeColor.parse(manifest.ui.onSurface),
        onAccent = ThemeColor.parse(manifest.ui.onAccent),
        border = ThemeColor.parse(manifest.ui.border),
        accent = ThemeColor.parse(manifest.ui.accent),
        corners = manifest.ui.corners,
        radius = manifest.ui.radius,
        font = WorldFonts.key(file(manifest.fonts.displayBold ?: manifest.fonts.display), location.downloaded),
        fontScale = manifest.displayScale,
        onRoute = Contrast.readable(ThemeColor.parse(route), ThemeColor.parse(playerStroke), ThemeColor.parse(manifest.ui.onAccent)),
        routeText = Contrast.readable(ThemeColor.parse(manifest.ui.surface), ThemeColor.parse(route), ThemeColor.parse(manifest.ui.accent)),
        traffic = traffic?.let {
            TrafficOverlayColors(
                free = ThemeColor.parse(it.free),
                moderate = ThemeColor.parse(it.moderate),
                heavy = ThemeColor.parse(it.heavy),
                severe = ThemeColor.parse(it.severe),
            )
        } ?: TrafficOverlayColors(
            free = 0xFF38E07A.toInt(),
            moderate = 0xFFFFB020.toInt(),
            heavy = 0xFFFF6B2B.toInt(),
            severe = 0xFFFF3B4E.toInt(),
        ),
    )
}

/** Another way is grey, with only a hint of the world's own colour: the way being driven is the coloured one. */
internal fun greyed(color: Int): Int = mix(color, Color.luminance(color).let { l ->
    // Back from linear light to the grey that looks as bright.
    val v = (255 * (if (l <= 0.0031308f) 12.92f * l else 1.055f * l.toDouble().pow(1 / 2.4).toFloat() - 0.055f)).toInt().coerceIn(0, 255)
    Color.rgb(v, v, v)
}, 0.65f)

/** [part] of [b] in [a]. */
internal fun mix(a: Int, b: Int, part: Float): Int {
    fun c(x: Int, y: Int) = (x + (y - x) * part).toInt()
    return Color.argb(Color.alpha(a), c(Color.red(a), Color.red(b)), c(Color.green(a), Color.green(b)), c(Color.blue(a), Color.blue(b)))
}
