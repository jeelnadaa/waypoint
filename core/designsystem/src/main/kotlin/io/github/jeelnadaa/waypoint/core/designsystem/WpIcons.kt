package io.github.jeelnadaa.waypoint.core.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Stroke icons from the design (24 grid, 2 px stroke). Same icons in every world; colour follows the theme. */
object WpIcons {
    private fun icon(name: String, d: String, fill: Boolean = false): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            pathData = PathParser().parsePathString(d).toNodes(),
            fill = if (fill) SolidColor(Color.Black) else null,
            stroke = if (fill) null else SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()

    val Search by lazy { icon("search", "M11 4a7 7 0 1 1 0 14 7 7 0 0 1 0-14zM20 20l-4-4") }
    val Layers by lazy { icon("layers", "M12 3l9 5-9 5-9-5 9-5zM3 13l9 5 9-5") }
    val Locate by lazy { icon("locate", "M12 8a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM12 2v3M12 19v3M2 12h3M19 12h3") }
    val Compass by lazy { icon("compass", "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM15.5 8.5l-2 5-5 2 2-5z") }
    val Home by lazy { icon("home", "M4 11l8-7 8 7v9H4zM10 20v-6h4v6") }
    val Work by lazy { icon("work", "M3 7h18v13H3zM9 7V4h6v3") }
    val Pin by lazy { icon("pin", "M12 21s-7-6.2-7-11a7 7 0 0 1 14 0c0 4.8-7 11-7 11zM12 8a2 2 0 1 1 0 4 2 2 0 0 1 0-4") }
    val Flag by lazy { icon("flag", "M5 21V4M5 4h12l-2 4 2 4H5") }
    val Map by lazy { icon("map", "M9 4L3 6v14l6-2 6 2 6-2V4l-6 2zM9 4v14M15 6v14") }
    val Settings by lazy { icon("settings", "M12 9a3 3 0 1 1 0 6 3 3 0 0 1 0-6zM12 2v3M12 19v3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M2 12h3M19 12h3M4.9 19.1L7 17M17 7l2.1-2.1") }
    val Back by lazy { icon("back", "M15 6l-6 6 6 6") }
    val Close by lazy { icon("close", "M6 6l12 12M18 6L6 18") }
    val Chevron by lazy { icon("chevron", "M9 6l6 6-6 6") }
    val Clock by lazy { icon("clock", "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 7v5l3 2") }
    val Save by lazy { icon("save", "M6 3h12v18l-6-5-6 5z") }
    val Share by lazy { icon("share", "M12 3v12M7 8l5-5 5 5M5 13v6a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2v-6") }
    val Route by lazy { icon("route", "M6 17a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM18 3a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM8 19h7a3.5 3.5 0 0 0 0-7H9a3.5 3.5 0 0 1 0-7h7") }
    val Swap by lazy { icon("swap", "M8 4v16M4 8l4-4 4 4M16 20V4M12 16l4 4 4-4") }
    val Car by lazy { icon("car", "M5 17h14v-5l-2-5H7l-2 5zM5 12h14M8 15v4M16 15v4") }
    val Walk by lazy { icon("walk", "M13 2a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM10 22l2-7 3 3v4M8 11l3-3 3 1 2 4h3") }
    val Bike by lazy { icon("bike", "M6 12a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM18 12a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM6 16l4-8h5l3 8M9 8h3") }
    val Plus by lazy { icon("plus", "M12 5v14M5 12h14") }
    val Download by lazy { icon("download", "M12 3v12M7 10l5 5 5-5M5 21h14") }
    val Trash by lazy { icon("trash", "M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3") }
    val Edit by lazy { icon("edit", "M4 20h4L19 9l-4-4L4 16zM13 7l4 4") }
    val Check by lazy { icon("check", "M5 12l5 5 9-10") }
    val Drag by lazy { icon("drag", "M8 6h.01M8 12h.01M8 18h.01M16 6h.01M16 12h.01M16 18h.01") }
    val Wifi by lazy { icon("offline", "M2 9a15 15 0 0 1 20 0M5 13a10 10 0 0 1 14 0M8.5 16.5a5 5 0 0 1 7 0M12 20h.01M3 3l18 18") }
    val Cup by lazy { icon("cup", "M5 8h11v6a5 5 0 0 1-5 5h-1a5 5 0 0 1-5-5zM16 10h2a2 2 0 0 1 0 4h-2M8 3v2M11 3v2") }
    val TurnLeft by lazy { icon("turn-left", "M16 21v-8a4 4 0 0 0-4-4H5M9 5L5 9l4 4") }
    val TurnRight by lazy { icon("turn-right", "M8 21v-8a4 4 0 0 1 4-4h7M15 5l4 4-4 4") }
    val Straight by lazy { icon("straight", "M12 21V4M6 10l6-6 6 6") }
    val Volume by lazy { icon("volume", "M4 9v6h4l5 4V5L8 9zM16 9a4 4 0 0 1 0 6M19 6a8 8 0 0 1 0 12") }
    val VolumeOff by lazy { icon("volume-off", "M4 9v6h4l5 4V5L8 9zM17 9l5 6M22 9l-5 6") }
    val Play by lazy { icon("play", "M7 4l13 8-13 8z", fill = true) }
    val Star by lazy { icon("star", "M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z") }
    val Trophy by lazy { icon("trophy", "M8 4h8v5a4 4 0 0 1-8 0zM8 6H5a3 3 0 0 0 3 4M16 6h3a3 3 0 0 1-3 4M12 13v4M8 21h8M9 17h6") }
    val Globe by lazy { icon("globe", "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18") }
    val Traffic by lazy { icon("traffic", "M9 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM12 7h.01M12 12h.01M12 17h.01") }
}
