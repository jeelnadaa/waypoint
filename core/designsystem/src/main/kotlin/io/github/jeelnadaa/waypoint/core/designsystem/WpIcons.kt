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
    val Ruler by lazy { icon("ruler", "M3 16L16 3l5 5L8 21zM7 12l2 2M10 9l3 3M13 6l2 2") }
    val Route by lazy { icon("route", "M6 17a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM18 3a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM8 19h7a3.5 3.5 0 0 0 0-7H9a3.5 3.5 0 0 1 0-7h7") }
    val ArrowUp by lazy { icon("arrow-up", "M12 20V5M5 12l7-7 7 7") }
    val Swap by lazy { icon("swap", "M8 4v16M4 8l4-4 4 4M16 20V4M12 16l4 4 4-4") }
    val Car by lazy { icon("car", "M5 17h14v-5l-2-5H7l-2 5zM5 12h14M8 15v4M16 15v4") }
    val Walk by lazy { icon("walk", "M13 2a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM10 22l2-7 3 3v4M8 11l3-3 3 1 2 4h3") }
    val Bike by lazy { icon("bike", "M6 12a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM18 12a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM6 16l4-8h5l3 8M9 8h3") }
    val Motorbike by lazy { icon("motorbike", "M5.5 13a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7zM18.5 13a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7zM5.5 16.5h6.5l3.5-6 3 6M4 10h6l2.5 2.5M15.5 10.5L14 6h-3") }
    val Plus by lazy { icon("plus", "M12 5v14M5 12h14") }
    val Refresh by lazy { icon("refresh", "M20 11a8 8 0 1 0-2.3 6.3M20 4v7h-7") }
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
    val SlightLeft by lazy { icon("slight-left", "M14 21v-7L7 7M7 13V7h6") }
    val SlightRight by lazy { icon("slight-right", "M10 21v-7l7-7M17 13V7h-6") }
    val SharpLeft by lazy { icon("sharp-left", "M15 21V6l-8 8M7 8v6h6") }
    val SharpRight by lazy { icon("sharp-right", "M9 21V6l8 8M17 8v6h-6") }
    val UTurnLeft by lazy { icon("u-turn-left", "M17 21V9a5 5 0 0 0-10 0v8M3 13l4 4 4-4") }
    val UTurnRight by lazy { icon("u-turn-right", "M7 21V9a5 5 0 0 1 10 0v8M13 13l4 4 4-4") }
    val KeepLeft by lazy { icon("keep-left", "M12 21v-6L6 8M6 14V8h6M12 15l6-7") }
    val KeepRight by lazy { icon("keep-right", "M12 21v-6l6-7M18 14V8h-6M12 15L6 8") }
    val Merge by lazy { icon("merge", "M12 21V3M7 8l5-5 5 5M5 20l7-7") }
    /** Right-hand traffic goes round counter-clockwise, left-hand traffic clockwise. */
    val Roundabout by lazy { icon("roundabout", "M12 4a6 6 0 1 1 0 12 6 6 0 0 1 0-12zM12 16v6M18 10h4M20 7.5l2.5 2.5-2.5 2.5") }
    val RoundaboutLeftHand by lazy { icon("roundabout-left-hand", "M12 4a6 6 0 1 1 0 12 6 6 0 0 1 0-12zM12 16v6M6 10H2M4 7.5L1.5 10 4 12.5") }
    val Ferry by lazy { icon("ferry", "M4 16l1.5-5h13L20 16M8 11V6h8v5M3 20c2 0 2.5-1.5 4.5-1.5S10 20 12 20s2.5-1.5 4.5-1.5S19 20 21 20") }
    val Phone by lazy { icon("phone", "M6 3h4l2 5-2.5 1.5a11 11 0 0 0 5 5L16 12l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 4 5a2 2 0 0 1 2-2") }
    val Mic by lazy { icon("mic", "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21M9 21h6") }
    val Temple by lazy { icon("temple", "M12 2v3M12 5l6 7H6zM5 12h14v3H5zM7 15v6M17 15v6M3 21h18M10 21v-4h4v4") }
    val Shield by lazy { icon("shield", "M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6zM9 12l2 2 4-4") }
    val Dumbbell by lazy { icon("dumbbell", "M7 7v10M4 9v6M17 7v10M20 9v6M7 12h10") }
    val Scissors by lazy { icon("scissors", "M6 4a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5zM6 15a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5zM8 8l12 10M8 16L20 6") }
    val Film by lazy { icon("film", "M3 5h18v14H3zM8 5v14M16 5v14M3 10h5M3 14h5M16 10h5M16 14h5") }
    val Mail by lazy { icon("mail", "M3 6h18v12H3zM3 7l9 7 9-7") }
    val Moon by lazy { icon("moon", "M20 14.5A8.5 8.5 0 1 1 9.5 4a7 7 0 0 0 10.5 10.5z") }
    val Sun by lazy { icon("sun", "M12 8a4 4 0 1 1 0 8 4 4 0 0 1 0-8zM12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4") }
    val Photo by lazy { icon("photo", "M3 5h18v14H3zM3 16l5-5 4 4 3-3 6 5M15.5 8a1.2 1.2 0 1 1 0 2.4 1.2 1.2 0 0 1 0-2.4") }
    val Tune by lazy { icon("tune", "M4 7h9M17 7h3M4 17h3M11 17h9M15 5a2 2 0 1 1 0 4 2 2 0 0 1 0-4zM9 15a2 2 0 1 1 0 4 2 2 0 0 1 0-4z") }
    val Warning by lazy { icon("warning", "M12 4l9 16H3zM12 10v4M12 17h.01") }
    val Info by lazy { icon("info", "M12 3a9 9 0 1 1 0 18 9 9 0 0 1 0-18zM12 11v5M12 8h.01") }
    val Fuel by lazy { icon("fuel", "M5 21V5a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v16M4 21h12M8 7h4v3H8zM15 11h2a2 2 0 0 1 2 2v3a1.5 1.5 0 0 0 3 0V9l-3-3") }
    val Food by lazy { icon("food", "M7 3v7a2 2 0 0 1-4 0V3M5 3v18M17 21V3c-3 1-4 5-4 9h4") }
    val Cash by lazy { icon("cash", "M3 6h18v12H3zM12 9.5a2.5 2.5 0 1 1 0 5 2.5 2.5 0 0 1 0-5zM6 9.5v5M18 9.5v5") }
    val Parking by lazy { icon("parking", "M4 4h16v16H4zM10 17V7h3a3 3 0 0 1 0 6h-3") }
    val Medical by lazy { icon("medical", "M9 4h6v5h5v6h-5v5H9v-5H4V9h5z") }
    val Pill by lazy { icon("pill", "M5 13l8-8a4.2 4.2 0 0 1 6 6l-8 8a4.2 4.2 0 0 1-6-6zM9 9l6 6") }
    val Cart by lazy { icon("cart", "M3 4h2l2.5 11h10L20 7H6M9 18.5a1 1 0 1 1 0 2 1 1 0 0 1 0-2zM16 18.5a1 1 0 1 1 0 2 1 1 0 0 1 0-2z") }
    val Bag by lazy { icon("bag", "M5 8h14l1 13H4zM9 8V6a3 3 0 0 1 6 0v2") }
    val Bed by lazy { icon("bed", "M3 19V6M3 15h18v4M21 15v-2a3 3 0 0 0-3-3h-7v5M7 10a1.6 1.6 0 1 1 0 3.2A1.6 1.6 0 0 1 7 10") }
    val Train by lazy { icon("train", "M7 3h10a2 2 0 0 1 2 2v10a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3V5a2 2 0 0 1 2-2zM5 11h14M9 14.5h.01M15 14.5h.01M8 18l-2 3M16 18l2 3") }
    val Plug by lazy { icon("plug", "M9 3v5M15 3v5M6 8h12v3a6 6 0 0 1-12 0zM12 17v4") }
    val Wrench by lazy { icon("wrench", "M14.5 6a4.5 4.5 0 0 1 6-1.5L17.5 7.5l1.5 2 3-1.5a4.5 4.5 0 0 1-6.5 4.5L8 20a2.1 2.1 0 0 1-3-3l7.5-7.5A4.5 4.5 0 0 1 14.5 6") }
    val Tree by lazy { icon("tree", "M12 3l5 7h-3l4 6H6l4-6H7zM12 16v5") }
    val Camera by lazy { icon("camera", "M4 8h3l2-3h6l2 3h3v11H4zM12 10a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7") }
    val Toilet by lazy { icon("toilet", "M7 3.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3zM17 3.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3zM5 9h4v6H8v6H6v-6H5zM17 9l3 7h-2v5h-2v-5h-2zM12 3v18") }
    val Book by lazy { icon("book", "M4 5a3 3 0 0 1 3-2h13v15H7a3 3 0 0 0-3 3zM4 5v16h16") }
    val Traffic by lazy { icon("traffic", "M9 3h6a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H9a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM12 7h.01M12 12h.01M12 17h.01") }
}
