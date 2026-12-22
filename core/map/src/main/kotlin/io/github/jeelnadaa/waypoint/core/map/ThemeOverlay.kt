package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.themes.Contrast
import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
import io.github.jeelnadaa.waypoint.core.themes.ThemePack

/** The colours and shapes the app draws over a world's map (route, player, pins), shared by phone and car. */
fun ThemePack.overlayColors(night: Boolean = manifest.ui.dark): MapOverlayColors = with(manifest.mapFor(night)) {
    MapOverlayColors(
        arrow = arrow,
        poiShape = poiShape,
        routeGlow = routeGlow,
        route = ThemeColor.parse(route),
        routeCasing = ThemeColor.parse(routeCasing),
        routeAlt = ThemeColor.parse(routeAlt),
        player = ThemeColor.parse(player),
        playerStroke = ThemeColor.parse(playerStroke),
        routeDash = routeDash,
        fog = ThemeColor.parse(manifest.ui.surface),
        surface = ThemeColor.parse(manifest.ui.surface),
        onSurface = ThemeColor.parse(manifest.ui.onSurface),
        onAccent = ThemeColor.parse(manifest.ui.onAccent),
        border = ThemeColor.parse(manifest.ui.border),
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
