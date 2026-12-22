package io.github.jeelnadaa.waypoint.core.designsystem

import android.content.res.AssetManager
import android.graphics.Typeface
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.core.themes.Lexicon
import io.github.jeelnadaa.waypoint.core.themes.ThemeColor
import io.github.jeelnadaa.waypoint.core.themes.ThemePack

/** Everything a component may read. Components never look at a theme id (DESIGN.md). */
@Immutable
data class WpTokens(
    val id: String,
    val name: String,
    val dark: Boolean,
    val surface: Color,
    val surface2: Color,
    val onSurface: Color,
    val onSurfaceDim: Color,
    val accent: Color,
    val onAccent: Color,
    val line: Color,
    val border: Color,
    val borderWidth: Dp,
    val radius: Dp,
    val display: FontFamily,
    val displayBold: FontFamily,
    val mono: FontFamily,
    val displayScale: Float,
    val lexicon: Lexicon,
    /** Corner style of panels and buttons (UiTokens.CORNERS). */
    val corners: String = "round",
) {
    /** Small corner for tiles and chips-of-content; full radius for sheets and cards. */
    val radiusSmall: Dp get() = if (radius < 8.dp) radius else 8.dp
    val pillOrSquare: Boolean get() = radius >= 12.dp

    companion object {
        /** Used before theme packs load and in previews: Tactical Ops colours with system fonts. */
        val Fallback = WpTokens(
            id = "fallback", name = "Waypoint", dark = true,
            surface = Color(0xFF0B120E), surface2 = Color(0xFF16241C), onSurface = Color(0xFFE3F5E9),
            onSurfaceDim = Color(0xFF93B5A0), accent = Color(0xFFFFB020), onAccent = Color(0xFF1A1000),
            line = Color(0xFF24392C), border = Color(0xFF2A4434), borderWidth = 1.dp, radius = 8.dp,
            display = FontFamily.SansSerif, displayBold = FontFamily.SansSerif, mono = FontFamily.Monospace,
            displayScale = 1f, lexicon = Lexicon.DEFAULT,
        )
    }
}

val LocalWpTokens = staticCompositionLocalOf { WpTokens.Fallback }

/** Builds tokens from a theme pack, loading its fonts (from assets or app storage). Call off the main thread. */
fun ThemePack.toTokens(assets: AssetManager): WpTokens {
    fun color(hex: String) = Color(ThemeColor.parse(hex))
    fun font(path: String?): FontFamily? = path?.let {
        runCatching {
            val typeface = if (location.downloaded) Typeface.createFromFile(file(it)) else Typeface.createFromAsset(assets, file(it))
            FontFamily(typeface)
        }.getOrNull()
    }
    val ui = manifest.ui
    val display = font(manifest.fonts.display) ?: FontFamily.SansSerif
    return WpTokens(
        id = id,
        name = manifest.name,
        dark = ui.dark,
        surface = color(ui.surface),
        surface2 = color(ui.surface2),
        onSurface = color(ui.onSurface),
        onSurfaceDim = color(ui.onSurfaceDim),
        accent = color(ui.accent),
        onAccent = color(ui.onAccent),
        line = color(ui.line),
        border = color(ui.border),
        borderWidth = ui.borderWidth.dp,
        radius = ui.radius.dp,
        display = display,
        displayBold = font(manifest.fonts.displayBold) ?: display,
        mono = font(manifest.fonts.mono) ?: display,
        displayScale = manifest.displayScale,
        lexicon = lexicon,
        corners = ui.corners,
    )
}
