package io.github.jeelnadaa.waypoint.ui.game

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.jeelnadaa.waypoint.R
import io.github.jeelnadaa.waypoint.core.designsystem.Wp
import io.github.jeelnadaa.waypoint.core.designsystem.WpIcons
import io.github.jeelnadaa.waypoint.core.designsystem.WpType
import io.github.jeelnadaa.waypoint.core.designsystem.wpShape
import io.github.jeelnadaa.waypoint.feature.game.Achievement
import io.github.jeelnadaa.waypoint.feature.game.Progress
import io.github.jeelnadaa.waypoint.feature.game.Rules

/** Level badge + XP bar ("Level 7 · 2,460 / 3,000 XP to level 8"). */
@Composable
fun RankCard(progress: Progress, modifier: Modifier = Modifier) {
    val t = Wp.tokens
    val level = Rules.level(progress.xp)
    val from = Rules.xpForLevel(level)
    val to = Rules.xpForLevel(level + 1)
    val fraction = ((progress.xp - from).toFloat() / (to - from).coerceAtLeast(1)).coerceIn(0f, 1f)
    Row(
        modifier.fillMaxWidth().clip(wpShape(t.radiusSmall)).background(t.surface2).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(64.dp).clip(wpShape(t.radiusSmall)).border(BorderStroke(2.dp, t.accent), wpShape(t.radiusSmall)), contentAlignment = Alignment.Center) {
            Text(level.toString(), style = WpType.display(30.sp, bold = true), color = t.accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text((stringResource(R.string.level, level) + " · " + Wp.lex("xp", 1)).uppercase(), style = WpType.overline, color = t.onSurfaceDim)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(wpShape(4.dp)).background(t.line)) {
                Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(t.accent))
            }
            Text(stringResource(R.string.xp_to_next, "%,d".format(progress.xp), "%,d".format(to), level + 1), style = WpType.mono(13.sp), color = t.onSurfaceDim)
        }
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val t = Wp.tokens
    Column(modifier.clip(wpShape(t.radiusSmall)).border(BorderStroke(1.dp, t.line), wpShape(t.radiusSmall)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = WpType.small, color = t.onSurfaceDim, maxLines = 1)
        Text(value, style = WpType.display(22.sp, bold = true), color = t.onSurface, maxLines = 1)
    }
}

@Composable
fun AchievementRow(a: Achievement, unlocked: Boolean) {
    val t = Wp.tokens
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(40.dp).clip(wpShape(t.radiusSmall)).background(if (unlocked) t.accent else t.surface2), contentAlignment = Alignment.Center) {
            Icon(WpIcons.Trophy, null, tint = if (unlocked) t.onAccent else t.onSurfaceDim, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(a.title, style = WpType.title.copy(fontSize = 15.sp), color = if (unlocked) t.onSurface else t.onSurfaceDim)
            Text(a.description, style = WpType.small, color = t.onSurfaceDim)
        }
        if (unlocked) Icon(WpIcons.Check, null, tint = t.accent)
    }
}
