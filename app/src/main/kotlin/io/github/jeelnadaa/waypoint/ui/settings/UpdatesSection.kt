package io.github.jeelnadaa.waypoint.ui.settings

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIconTile
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpListRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpPrimaryButton
import io.github.jeelnadaa.waypoint.core.designsystem.WpSectionHeader
import io.github.jeelnadaa.waypoint.core.designsystem.WpSwitchRow
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.ui.DataUpdates
import io.github.jeelnadaa.waypoint.ui.names

/** One button for everything on the phone that has a newer version; without one, a way to ask again. And the switch that makes both unnecessary. */
fun LazyListScope.updatesSection(updates: DataUpdates, checking: Boolean, checkFailed: Boolean, metered: Boolean, auto: Boolean, onAuto: (Boolean) -> Unit, onUpdate: () -> Unit, onCheck: () -> Unit) {
    item(key = "updates") {
        WpSectionHeader(stringResource(R.string.data_updates))
        if (updates.items.isEmpty()) {
            WpListRow(
                title = stringResource(R.string.check_updates),
                subtitle = stringResource(if (checking) R.string.data_checking else if (checkFailed) R.string.data_check_failed else R.string.data_up_to_date),
                leading = { WpIconTile(WpIcons.Refresh, filled = false, size = 44.dp) },
                onClick = { if (!checking) onCheck() },
            )
            return@item
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.data_updates_for, updates.names()), style = WpType.body, color = Wp.tokens.onSurface)
            if (updates.waiting.isEmpty()) {
                Text(stringResource(R.string.data_updating, updates.percent), style = WpType.label, color = Wp.tokens.accent)
                Text(stringResource(R.string.country_background), style = WpType.small, color = Wp.tokens.onSurfaceDim)
            } else {
                val size = Formatter.formatShortFileSize(LocalContext.current, updates.waitingSize)
                WpPrimaryButton(stringResource(R.string.data_update_all, size), onUpdate, Modifier.fillMaxWidth(), icon = WpIcons.Download)
                val note = if (updates.failed) R.string.country_failed else if (metered) R.string.country_metered else null
                note?.let { Text(stringResource(it), style = WpType.small, color = Wp.tokens.accent) }
            }
        }
    }
    item(key = "auto-updates") {
        WpSwitchRow(stringResource(R.string.auto_download_updates), auto, onAuto, description = stringResource(R.string.auto_updates_data))
    }
}
