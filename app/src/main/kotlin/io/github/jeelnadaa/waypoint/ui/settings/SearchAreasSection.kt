package io.github.jeelnadaa.waypoint.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import io.github.jeelnadaa.waypoint.core.search.SearchAreaEntry
import io.github.jeelnadaa.waypoint.core.search.SearchAreaError
import io.github.jeelnadaa.waypoint.core.search.SearchAreasState

/** "Places": downloadable databases of every place in a region, for the map and for search. */
fun LazyListScope.searchAreasSection(
    state: SearchAreasState,
    onInstall: (SearchAreaEntry) -> Unit,
    onRemove: (String) -> Unit,
    onRetry: () -> Unit,
) {
    item {
        WpSectionHeader(stringResource(R.string.offline_search), Modifier.padding(top = 16.dp))
        Text(stringResource(R.string.offline_search_sub), style = WpType.small, color = Wp.tokens.onSurfaceDim, modifier = Modifier.padding(horizontal = 20.dp))
    }
    if (state.catalogError != null && state.entries.isEmpty()) {
        item {
            WpListRow(
                title = stringResource(R.string.packs_offline),
                leading = { WpIconTile(WpIcons.Wifi, size = 44.dp) },
                trailing = { Text(stringResource(R.string.retry), style = WpType.label, color = Wp.tokens.accent) },
                onClick = onRetry,
            )
        }
    }
    items(state.entries, key = { "search-" + it.area.id }) { e ->
        val context = LocalContext.current
        val size = Formatter.formatShortFileSize(context, if (e.installed && !e.updateAvailable) e.area.size else e.area.downloadSize)
        val subtitle = when {
            e.progress != null -> stringResource(R.string.downloading, (e.progress!! * 100).toInt())
            e.error != null -> stringResource(searchErrorText(e.error!!))
            e.updateAvailable -> stringResource(R.string.routing_update, size)
            e.installed -> stringResource(R.string.routing_ready, size)
            else -> stringResource(R.string.routing_download_size, size)
        }
        WpListRow(
            title = e.area.name,
            subtitle = subtitle,
            leading = { WpIconTile(WpIcons.Search, filled = e.installed, size = 44.dp) },
            trailing = {
                when {
                    e.progress != null -> Unit
                    !e.installed -> WpIconButton(WpIcons.Download, stringResource(R.string.pack_download, e.area.name), { onInstall(e) }, size = 44.dp)
                    else -> {
                        if (e.updateAvailable) WpSmallButton(stringResource(R.string.data_update), { onInstall(e) }, description = stringResource(R.string.data_update_one, stringResource(R.string.offline_search), e.area.name))
                        WpIconButton(WpIcons.Trash, stringResource(R.string.pack_remove, e.area.name), { onRemove(e.area.id) }, size = 44.dp)
                    }
                }
            },
            onClick = { if (e.progress == null && (!e.installed || e.updateAvailable)) onInstall(e) },
        )
    }
}

private fun searchErrorText(e: SearchAreaError): Int = when (e) {
    SearchAreaError.NETWORK -> R.string.pack_error_network
    SearchAreaError.CHECKSUM -> R.string.pack_error_checksum
    SearchAreaError.NO_SPACE -> R.string.routing_no_space
    SearchAreaError.TOO_NEW -> R.string.pack_error_too_new
}
