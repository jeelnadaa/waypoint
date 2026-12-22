package io.github.jeelnadaa.waypoint.ui.home

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSheet
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.core.location.PlayerState
import io.github.jeelnadaa.waypoint.core.model.Format
import io.github.jeelnadaa.waypoint.core.model.Geo
import io.github.jeelnadaa.waypoint.core.model.SavedPlaceKind
import io.github.jeelnadaa.waypoint.core.model.Units
import io.github.jeelnadaa.waypoint.core.search.OpeningHours
import io.github.jeelnadaa.waypoint.ui.AppUiState
import io.github.jeelnadaa.waypoint.ui.MainViewModel
import io.github.jeelnadaa.waypoint.ui.MapMode
import io.github.jeelnadaa.waypoint.ui.Screen
import io.github.jeelnadaa.waypoint.ui.SearchTarget
import io.github.jeelnadaa.waypoint.ui.placeIcon
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

/** A place's page: what it is, whether it is open, how to reach it, and getting there. */
@Composable
fun PlaceSheet(state: AppUiState, player: PlayerState?, mode: MapMode.PlaceSelected, vm: MainViewModel) {
    val t = Wp.tokens
    val place = mode.place
    val details = state.details
    val context = LocalContext.current
    var saving by remember(place.id) { mutableStateOf(false) }
    var showWeek by remember(place.id) { mutableStateOf(false) }
    val title = place.name.ifBlank { stringResource(R.string.dropped_pin) }
    val units = state.settings?.units ?: Units.METRIC
    Box(Modifier.fillMaxSize()) {
        WpIconButton(WpIcons.Back, stringResource(R.string.cancel), { vm.back() }, modifier = Modifier.statusBarsPadding().padding(12.dp))
        WpSheet(Modifier.align(Alignment.BottomCenter)) {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.navigationBars)) {
                Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    WpIconTile(placeIcon(place.icon), size = 52.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(title, style = WpType.display(25.sp, bold = true), color = t.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val away = player?.fix?.point?.let { stringResource(R.string.away, Format.distance(Geo.distance(it, place.point), units)) }
                        val kind = details?.cuisine?.ifBlank { null } ?: place.category
                        Text(listOfNotNull(kind.ifBlank { null }, away).joinToString(" · "), style = WpType.body, color = t.onSurfaceDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        details?.hours?.let { OpenLine(it) }
                    }
                }
                Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    WpPrimaryButton(
                        stringResource(R.string.set_destination, Wp.lex("destination", 1)),
                        onClick = { vm.planTo(place.copy(name = title)) },
                        icon = WpIcons.Flag,
                        modifier = Modifier.weight(1f),
                    )
                }
                val phone = details?.phone?.ifBlank { null } ?: place.phone
                val website = details?.website?.ifBlank { null } ?: place.website
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (phone.isNotBlank()) Action(WpIcons.Phone, stringResource(R.string.call), Modifier.weight(1f)) { context.open(Intent(Intent.ACTION_DIAL, "tel:${phone.filterNot(Char::isWhitespace)}".toUri())) }
                    if (website.isNotBlank()) Action(WpIcons.Globe, stringResource(R.string.website), Modifier.weight(1f)) {
                        context.open(Intent(Intent.ACTION_VIEW, (if (website.startsWith("http")) website else "https://$website").toUri()))
                    }
                    Action(WpIcons.Ruler, stringResource(R.string.distance), Modifier.weight(1f)) { vm.open(Screen.Search(SearchTarget.DISTANCE, from = place.copy(name = title))) }
                    if (mode.savedId == null) Action(WpIcons.Save, stringResource(R.string.save_place), Modifier.weight(1f)) { saving = true }
                    Action(WpIcons.Share, stringResource(R.string.share), Modifier.weight(1f)) {
                        val at = "%.6f,%.6f".format(java.util.Locale.ROOT, place.point.lat, place.point.lon)
                        // A link that opens on every phone, whatever map app the other person uses.
                        val text = "$title\nhttps://maps.google.com/?q=$at"
                        context.open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
                    }
                }
                Divider()
                val address = place.subtitle.ifBlank { details?.address.orEmpty() }
                if (address.isNotBlank()) Fact(WpIcons.Pin, address)
                details?.hours?.let { hours ->
                    Fact(WpIcons.Clock, if (showWeek) stringResource(R.string.opening_hours) else today(hours), onClick = { showWeek = !showWeek })
                    if (showWeek) Week(hours)
                }
                if (phone.isNotBlank()) Fact(WpIcons.Phone, phone)
                if (website.isNotBlank()) Fact(WpIcons.Globe, website.removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/'))
                val extras = listOfNotNull(
                    R.string.fact_vegetarian.takeIf { details?.vegetarian == true }, R.string.fact_takeaway.takeIf { details?.takeaway == true },
                    R.string.fact_delivery.takeIf { details?.delivery == true }, R.string.fact_wheelchair.takeIf { details?.wheelchair == true },
                ).map { stringResource(it) }
                if (extras.isNotEmpty()) Fact(WpIcons.Check, extras.joinToString(" · "))
                details?.description?.takeIf { it.isNotBlank() }?.let { Fact(WpIcons.Info, it) }
                WpListRow(
                    title = "%.5f, %.5f".format(java.util.Locale.ROOT, place.point.lat, place.point.lon), subtitle = stringResource(R.string.coordinates),
                    leading = { Icon(WpIcons.Locate, null, tint = t.onSurfaceDim) },
                )
            }
        }
    }
    if (saving) SaveDialog(defaultName = title, onDismiss = { saving = false }) { name, kind ->
        vm.savePlace(place, name, kind)
        saving = false
    }
}

private fun Context.open(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No dialler or browser on this device: nothing to open.
    }
}

/** Icon over label, one of a row of equals. */
@Composable
private fun Action(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val t = Wp.tokens
    Column(
        modifier.clip(wpShape(t.radiusSmall)).background(t.surface2).clickable(role = Role.Button, onClick = onClick).padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = t.accent, modifier = Modifier.size(20.dp))
        Text(label, style = WpType.small, color = t.onSurface, maxLines = 1)
    }
}

@Composable
private fun Divider() = Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).border(BorderStroke(1.dp, Wp.tokens.line)).padding(top = 1.dp))

@Composable
private fun Fact(icon: ImageVector, text: String, onClick: (() -> Unit)? = null) {
    val t = Wp.tokens
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = t.onSurfaceDim, modifier = Modifier.size(20.dp))
        Text(text, style = WpType.body, color = t.onSurface, modifier = Modifier.weight(1f))
        if (onClick != null) Icon(WpIcons.Chevron, null, tint = t.onSurfaceDim, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun clock(time: LocalTime): String =
    time.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a", LocalLocale.current.platformLocale))

/** Whether it is open, and "Open · closes 9:00 pm" / "Closed · opens 10:00 am Monday". */
@Composable
internal fun openStatus(hours: OpeningHours): Pair<Boolean, String> {
    val status = remember(hours) { hours.status(LocalDateTime.now()) }
    return when (status) {
        OpeningHours.Status.AlwaysOpen -> true to stringResource(R.string.open_always)
        is OpeningHours.Status.Open -> true to stringResource(R.string.open_until, clock(status.until))
        is OpeningHours.Status.Closed -> false to when {
            status.opens == null -> stringResource(R.string.closed)
            status.day == null -> stringResource(R.string.closed_opens, clock(status.opens!!))
            else -> stringResource(R.string.closed_opens, clock(status.opens!!) + " " + status.day!!.getDisplayName(TextStyle.FULL, LocalLocale.current.platformLocale))
        }
    }
}

@Composable
private fun OpenLine(hours: OpeningHours) {
    val t = Wp.tokens
    val (open, text) = openStatus(hours)
    val color = if (open) (if (t.dark) Color(0xFF7BD88F) else Color(0xFF1E7A3C)) else (if (t.dark) Color(0xFFFF8A80) else Color(0xFFB3261E))
    Text(text, style = WpType.label, color = color)
}

@Composable
private fun spans(hours: OpeningHours, day: java.time.DayOfWeek): String {
    val spans = hours.on(day)
    if (spans.isEmpty()) return stringResource(R.string.closed)
    if (spans == listOf(OpeningHours.Span(0, 24 * 60))) return stringResource(R.string.open_all_day)
    val out = ArrayList<String>()
    for (s in spans) out += clock(OpeningHours.time(s.from)) + " – " + clock(OpeningHours.time(s.to))
    return out.joinToString(", ")
}

@Composable
private fun today(hours: OpeningHours): String = stringResource(R.string.hours_today, spans(hours, LocalDateTime.now().dayOfWeek))

@Composable
private fun Week(hours: OpeningHours) {
    val t = Wp.tokens
    val now = LocalDateTime.now().dayOfWeek
    Column(Modifier.fillMaxWidth().padding(start = 56.dp, end = 20.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        java.time.DayOfWeek.entries.forEach { day ->
            val style = if (day == now) WpType.label.copy(fontSize = 15.sp) else WpType.small.copy(fontSize = 14.sp)
            Row {
                Text(day.getDisplayName(TextStyle.FULL, LocalLocale.current.platformLocale), style = style, color = t.onSurface, modifier = Modifier.weight(1f))
                Text(spans(hours, day), style = style, color = t.onSurface)
            }
        }
    }
}

@Composable
fun SaveDialog(defaultName: String, onDismiss: () -> Unit, onSave: (String, SavedPlaceKind) -> Unit) {
    val t = Wp.tokens
    var name by remember { mutableStateOf(defaultName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = t.surface,
        title = { Text(Wp.lex("saved_places", 1), style = WpType.display(22.sp, bold = true), color = t.onSurface) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = { onSave(name, SavedPlaceKind.HOME) }) { Text(stringResource(R.string.save_as_home, Wp.lex("home", 1)), color = t.accent) }
                TextButton(onClick = { onSave(name, SavedPlaceKind.WORK) }) { Text(stringResource(R.string.save_as_work, Wp.lex("work", 1)), color = t.accent) }
                TextButton(onClick = { onSave(name, SavedPlaceKind.PARKED) }) { Text(stringResource(R.string.save_as_parked), color = t.accent) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(name, SavedPlaceKind.CUSTOM) }) { Text(stringResource(R.string.save_place), color = t.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel), color = t.onSurfaceDim) } },
    )
}
