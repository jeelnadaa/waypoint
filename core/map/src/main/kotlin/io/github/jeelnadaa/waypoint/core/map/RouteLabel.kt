package io.github.jeelnadaa.waypoint.core.map

import android.graphics.Bitmap
import android.graphics.Typeface

/** The sign with time and distance that stands on a route: the chosen way in the route's colour, a quicker one framed in it. */
object RouteLabel {
    fun draw(text: String, colors: MapOverlayColors, font: Typeface, primary: Boolean, faster: Boolean, density: Float): Bitmap {
        val (ground, ink, line) = when {
            primary -> Triple(colors.route, colors.onRoute, colors.routeCasing)
            faster -> Triple(colors.surface, colors.routeText, colors.route)
            else -> Triple(colors.surface, colors.onSurface, colors.border)
        }
        return MarkerBitmaps.routeCallout(text, colors, font, ground, ink, line, density)
    }
}
