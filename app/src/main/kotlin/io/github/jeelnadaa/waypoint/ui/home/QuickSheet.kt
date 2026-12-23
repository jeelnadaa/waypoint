package io.github.jeelnadaa.waypoint.ui.home

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.data.Settings
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.navigation.NavState
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.world.MapLayers
import io.github.jeelnadaa.waypoint.ui.world.PacksOfflineRow
import io.github.jeelnadaa.waypoint.ui.world.VoiceRow
import io.github.jeelnadaa.waypoint.ui.world.WorldRow
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * World, voice and map layers in one tap, while browsing and in the middle of a trip. Guidance never stops: the map,
 * the words and the next spoken line change on the spot. Settings shows the same rows.
 */
@Composable
fun QuickSheet(state: AppUiState, vm: MainViewModel) {
    if (state.settings == null) return
    BackHandler { vm.showQuick(false) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(remember { MutableInteractionSource() }, indication = null) { vm.showQuick(false) }) {
        WpSheet(Modifier.align(Alignment.BottomCenter).clickable(remember { MutableInteractionSource() }, indication = null) {}) {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars)) {
                if (state.nav != null && state.nav.guidance?.arrived != true) ShareArrival(state, state.nav, vm)
                WpSectionHeader(stringResource(R.string.world))
                WorldRow(state, vm)
                WpSectionHeader(stringResource(R.string.voice))
                VoiceRow(state, vm)
                PacksOfflineRow(state, vm)
                WpListRow(stringResource(R.string.recalibrate), subtitle = stringResource(R.string.recalibrate_sub), leading = { WpIconTile(WpIcons.Locate, size = 40.dp) }, onClick = vm::recalibrate)
                MapLayers(state, vm)
            }
        }
    }
}

/** Tells someone when you arrive, and where you are now, through any app that sends text. */
@Composable
private fun ShareArrival(state: AppUiState, nav: NavState, vm: MainViewModel) {
    val context = LocalContext.current
    val hereText = stringResource(R.string.share_trip_here)
    val seconds = nav.guidance?.secondsRemaining ?: nav.route.durationSeconds
    val at = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + (seconds * 1000).toLong()))
    val name = nav.remainingStops.lastOrNull()?.name.orEmpty().ifBlank { Wp.lex("destination", 1) }
    val left = Format.distance(nav.guidance?.distanceRemaining ?: nav.route.distanceMeters, state.settings?.units ?: Units.METRIC)
    val text = stringResource(R.string.share_trip_text, name, at, left)
    WpListRow(stringResource(R.string.share_trip), subtitle = stringResource(R.string.share_trip_sub, name, at), leading = { WpIconTile(WpIcons.Share, size = 40.dp) }, onClick = {
        // Where the phone is at this moment, not when the sheet opened.
        val here = vm.player.value?.fix?.point?.let { hereText.format("https://maps.google.com/?q=%.5f,%.5f".format(Locale.ROOT, it.lat, it.lon)) }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, listOfNotNull(text, here).joinToString("\n"))
        context.startActivity(Intent.createChooser(send, null))
    })
}
