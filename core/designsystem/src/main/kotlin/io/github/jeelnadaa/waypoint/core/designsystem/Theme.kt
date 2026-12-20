package io.github.jeelnadaa.waypoint.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Satoshi: the reading font for every world (downloaded at build time, see AGENTS.md). */
val Satoshi = FontFamily(
    Font(R.font.satoshi_regular, FontWeight.Normal),
    Font(R.font.satoshi_medium, FontWeight.Medium),
    Font(R.font.satoshi_bold, FontWeight.Bold),
    Font(R.font.satoshi_black, FontWeight.Black),
)

object Wp {
    val tokens: WpTokens
        @Composable @ReadOnlyComposable get() = LocalWpTokens.current

    /** Themed word (SPEC.md §5.1). */
    @Composable @ReadOnlyComposable
    fun lex(key: String, count: Int = 2): String = LocalWpTokens.current.lexicon.get(key, count)
}

/** Text styles. Reading styles use Satoshi; display styles use the world's display font. */
object WpType {
    val street = TextStyle(fontFamily = Satoshi, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 24.sp)
    val title = TextStyle(fontFamily = Satoshi, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 22.sp)
    val body = TextStyle(fontFamily = Satoshi, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp)
    val bodyStrong = body.copy(fontWeight = FontWeight.Medium)
    val label = TextStyle(fontFamily = Satoshi, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp)
    val small = TextStyle(fontFamily = Satoshi, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 17.sp)
    val overline = TextStyle(fontFamily = Satoshi, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 0.08.em)

    @Composable @ReadOnlyComposable
    fun display(size: TextUnit, bold: Boolean = false): TextStyle {
        val t = LocalWpTokens.current
        return TextStyle(
            fontFamily = if (bold) t.displayBold else t.display,
            fontSize = (size.value * t.displayScale).sp,
            lineHeight = (size.value * t.displayScale * 1.1f).sp,
        )
    }

    @Composable @ReadOnlyComposable
    fun mono(size: TextUnit = 14.sp): TextStyle = TextStyle(fontFamily = LocalWpTokens.current.mono, fontSize = size)
}

@Composable
fun WaypointTheme(tokens: WpTokens, content: @Composable () -> Unit) {
    val scheme = remember(tokens) {
        if (tokens.dark) {
            darkColorScheme(
                primary = tokens.accent, onPrimary = tokens.onAccent, background = tokens.surface,
                onBackground = tokens.onSurface, surface = tokens.surface, onSurface = tokens.onSurface,
                surfaceVariant = tokens.surface2, onSurfaceVariant = tokens.onSurfaceDim, outline = tokens.border,
            )
        } else {
            lightColorScheme(
                primary = tokens.accent, onPrimary = tokens.onAccent, background = tokens.surface,
                onBackground = tokens.onSurface, surface = tokens.surface, onSurface = tokens.onSurface,
                surfaceVariant = tokens.surface2, onSurfaceVariant = tokens.onSurfaceDim, outline = tokens.border,
            )
        }
    }
    CompositionLocalProvider(LocalWpTokens provides tokens) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
