package io.github.jeelnadaa.waypoint.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpSmallButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.packs.PackEntry
import io.github.jeelnadaa.waypoint.core.packs.PackError
import io.github.jeelnadaa.waypoint.core.packs.PackKind
import io.github.jeelnadaa.waypoint.core.packs.PacksState
import java.util.Locale

/** "More voices" / "More worlds": packs the phone can download from the catalog (SPEC.md §5.4). */
@Composable
fun DownloadablePacks(title: String, entries: List<PackEntry>, catalog: PacksState, onInstall: (PackEntry) -> Unit, onRetry: () -> Unit) {
    val t = Wp.tokens
    val shown = entries.filter { !it.installed || it.updateAvailable || it.progress != null }
    if (shown.isEmpty() && catalog.catalogError == null) return
    WpSectionHeader(title, Modifier.padding(top = 12.dp))
    if (catalog.catalogError != null && shown.isEmpty()) {
        WpListRow(
            title = stringResource(R.string.packs_offline),
            leading = { WpIconTile(WpIcons.Wifi, size = 44.dp) },
            trailing = { Text(stringResource(R.string.retry), style = WpType.label, color = t.accent) },
            onClick = onRetry,
        )
        return
    }
    shown.forEach { e ->
        val mb = String.format(Locale.ROOT, "%.1f", e.info.size / 1_048_576.0)
        val status = when {
            e.progress != null -> stringResource(R.string.pack_downloading, (e.progress!! * 100).toInt())
            e.error != null -> stringResource(errorText(e.error!!))
            else -> stringResource(R.string.pack_size, e.info.description, mb)
        }
        WpListRow(
            title = e.info.name,
            subtitle = status,
            leading = { WpIconTile(if (e.info.kind == PackKind.VOICE) WpIcons.Volume else WpIcons.Globe, size = 44.dp) },
            trailing = {
                when {
                    e.progress != null -> Unit
                    e.updateAvailable -> WpSmallButton(stringResource(R.string.data_update), { onInstall(e) }, description = stringResource(R.string.pack_update, e.info.name))
                    else -> WpIconButton(WpIcons.Download, stringResource(R.string.pack_download, e.info.name), { onInstall(e) }, size = 44.dp)
                }
            },
            onClick = { if (e.progress == null) onInstall(e) },
        )
    }
}

fun errorText(e: PackError): Int = when (e) {
    PackError.NETWORK -> R.string.pack_error_network
    PackError.CHECKSUM -> R.string.pack_error_checksum
    PackError.INVALID -> R.string.pack_error_invalid
    PackError.TOO_NEW -> R.string.pack_error_too_new
}
