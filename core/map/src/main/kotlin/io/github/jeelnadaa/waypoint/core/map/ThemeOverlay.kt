package io.github.jeelnadaa.waypoint.core.map

import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
import io.github.jeelnadaa.waypoint.core.themes.ThemePack

/** The colours the app draws over a world's map style (route, player, fog), shared by phone and car. */
fun ThemePack.overlayColors(): MapOverlayColors = with(manifest.map) {
    MapOverlayColors(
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
    )
}
