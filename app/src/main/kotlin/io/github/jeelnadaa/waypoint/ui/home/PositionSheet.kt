package io.github.jeelnadaa.waypoint.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSecondaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.ui.Calibration
import kotlin.math.roundToInt

/** Finding the position again from scratch: what the GPS and the compass say while it runs, and how it went. */
@Composable
fun PositionSheet(calibration: Calibration, player: PlayerState?, units: Units, onAgain: () -> Unit, onClose: () -> Unit) {
    val t = Wp.tokens
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        WpSheet(Modifier.align(Alignment.BottomCenter).clickable(remember { MutableInteractionSource() }, indication = null) {}) {
            Column(Modifier.windowInsetsPadding(WindowInsets.navigationBars), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(when (calibration) {
                        Calibration.RUNNING -> R.string.position_finding
                        Calibration.DONE -> R.string.position_found
                        Calibration.WEAK -> R.string.position_weak
                    }),
                    style = WpType.display(24.sp, bold = true), color = t.onSurface,
                    modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                val fix = player?.fix?.takeIf { calibration != Calibration.RUNNING || it.accuracyMeters <= Calibration.GOOD_M }
                WpListRow(
                    stringResource(R.string.position_gps),
                    subtitle = when {
                        fix == null -> stringResource(R.string.position_gps_waiting)
                        fix.accuracyMeters <= Calibration.GOOD_M -> stringResource(R.string.position_accurate, meters(fix.accuracyMeters, units))
                        else -> stringResource(R.string.position_vague, meters(fix.accuracyMeters, units))
                    },
                    leading = { WpIconTile(WpIcons.Locate, filled = fix != null && fix.accuracyMeters <= Calibration.GOOD_M, size = 40.dp) },
                )
                val unsure = player?.heading?.needsCalibration == true
                WpListRow(
                    stringResource(R.string.position_compass),
                    subtitle = stringResource(if (unsure) R.string.calibrate_compass else R.string.position_compass_good),
                    leading = { WpIconTile(WpIcons.Compass, filled = !unsure, size = 40.dp) },
                )
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (calibration != Calibration.DONE) {
                        WpSecondaryButton(stringResource(R.string.position_again), onAgain, Modifier.fillMaxWidth())
                    }
                    WpPrimaryButton(stringResource(R.string.done), onClose, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** To the metre (or five feet): distances elsewhere are rounded to ten, which would make a good fix "0 m". */
private fun meters(m: Float, units: Units): String = when (units) {
    Units.METRIC -> "${m.roundToInt().coerceAtLeast(1)} m"
    Units.IMPERIAL -> "${(m * 3.28084f / 5).roundToInt().coerceAtLeast(1) * 5} ft"
}
