package io.github.jeelnadaa.waypoint.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Primary action: accent fill, display font, upper case (e.g. "MOVE OUT"). Min height 56 dp (used while driving). */
@Composable
fun WpPrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true) {
    val t = Wp.tokens
    Row(
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(wpShape(t.radiusSmall))
            .background(if (enabled) t.accent else t.line)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = t.onAccent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text.uppercase(), style = WpType.display(18.sp, bold = true).copy(letterSpacing = 1.5.sp), color = if (enabled) t.onAccent else t.onSurfaceDim, maxLines = 1)
    }
}

@Composable
fun WpSecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val t = Wp.tokens
    Row(
        modifier = modifier
            .heightIn(min = 52.dp)
            .clip(wpShape(t.radiusSmall))
            .background(t.surface2)
            .border(BorderStroke(t.borderWidth, t.border), wpShape(t.radiusSmall))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = t.onSurface, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = WpType.label.copy(fontSize = 15.sp), color = t.onSurface, maxLines = 1)
    }
}

/** Square or round floating button (48 dp+). */
@Composable
fun WpIconButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Wp.tokens.onSurface, size: Dp = 50.dp, caption: String? = null) {
    val t = Wp.tokens
    Box(
        modifier = modifier
            .size(size)
            .clip(fabShape())
            .background(t.surface)
            .border(BorderStroke(t.borderWidth, t.border), fabShape())
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(if (caption == null) 22.dp else 20.dp))
            // Said out loud by contentDescription already.
            if (caption != null) Text(caption, style = WpType.small.copy(fontSize = 11.sp, lineHeight = 13.sp), color = t.onSurface, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
        }
    }
}

/** Accent tile with an icon, used in rows and cards. */
@Composable
fun WpIconTile(icon: ImageVector, modifier: Modifier = Modifier, filled: Boolean = true, size: Dp = 44.dp) {
    val t = Wp.tokens
    Box(
        modifier = modifier.size(size).clip(wpShape(t.radiusSmall)).background(if (filled) t.accent else t.surface2),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (filled) t.onAccent else t.accent, modifier = Modifier.size(size * 0.48f))
    }
}

@Composable
fun WpListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val t = Wp.tokens
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = WpType.title.copy(fontSize = 16.sp), color = t.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = WpType.small, color = t.onSurfaceDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke(this)
    }
}

@Composable
fun WpSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = WpType.overline,
        color = Wp.tokens.onSurfaceDim,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
    )
}

@Composable
fun WpSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, description: String? = null, enabled: Boolean = true) {
    val t = Wp.tokens
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = WpType.body, color = if (enabled) t.onSurface else t.onSurfaceDim)
            if (description != null) Text(description, style = WpType.small, color = t.onSurfaceDim)
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = t.onAccent, checkedTrackColor = t.accent,
                uncheckedThumbColor = t.onSurfaceDim, uncheckedTrackColor = t.line, uncheckedBorderColor = t.line,
            ),
        )
    }
}

/** Top bar with back button and a display-font title. */
@Composable
fun WpTopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val t = Wp.tokens
    Row(
        modifier.fillMaxWidth().padding(start = if (onBack != null) 4.dp else 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onBack).semantics { contentDescription = "Back" },
                contentAlignment = Alignment.Center,
            ) { Icon(WpIcons.Back, null, tint = t.onSurface) }
        }
        Text(title, style = WpType.display(28.sp, bold = true), color = t.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** Search field styled for the theme. */
@Composable
fun WpSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onSearch: () -> Unit = {},
) {
    val t = Wp.tokens
    Row(
        modifier = modifier
            .height(52.dp)
            .clip(wpShape(t.radiusSmall))
            .background(t.surface2)
            .border(BorderStroke(t.borderWidth, t.accent), wpShape(t.radiusSmall))
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(WpIcons.Search, null, tint = t.onSurfaceDim, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = WpType.body.copy(fontSize = 17.sp), color = t.onSurfaceDim)
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = WpType.bodyStrong.copy(fontSize = 17.sp, color = t.onSurface),
                cursorBrush = SolidColor(t.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = placeholder }
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier),
            )
        }
        if (value.isNotEmpty()) {
            Box(Modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button) { onValueChange("") }.semantics { contentDescription = "Clear" }, contentAlignment = Alignment.Center) {
                Icon(WpIcons.Close, null, tint = t.onSurfaceDim, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Container for bottom sheets: themed surface, top border and rounded top corners. */
@Composable
fun WpSheet(modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(bottom = 12.dp), content: @Composable () -> Unit) {
    val t = Wp.tokens
    val shape = remember(t.corners, t.radius) { cornerShape(t.corners, t.radius + 8.dp, bottom = false) }
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(t.surface)
            .border(BorderStroke(t.borderWidth, t.border), shape)
            .padding(contentPadding),
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 40.dp, height = 4.dp).clip(CircleShape).background(t.line))
        }
        content()
    }
}

/** Segmented control (e.g. travel mode). Not a row of pills: one bar, equal segments. */
@Composable
fun <T> WpSegmented(options: List<T>, selected: T, label: @Composable (T) -> String, icon: (T) -> ImageVector?, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val t = Wp.tokens
    Row(
        modifier.clip(wpShape(t.radiusSmall)).background(t.surface2).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { o ->
            val on = o == selected
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(wpShape(t.radiusSmall))
                    .background(if (on) t.accent else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(o) },
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon(o)?.let { Icon(it, null, tint = if (on) t.onAccent else t.onSurface, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
                Text(label(o), style = WpType.label, color = if (on) t.onAccent else t.onSurface, maxLines = 1)
            }
        }
    }
}

/** The one action of a banner or row. [description] says what it is for when several buttons have the same word. */
@Composable
fun WpSmallButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, description: String? = null) {
    val t = Wp.tokens
    Box(
        modifier.heightIn(min = 44.dp).clip(wpShape(t.radiusSmall)).background(t.accent).clickable(role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.clearAndSetSemantics { contentDescription = description } else Modifier)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = WpType.label.copy(fontSize = 14.sp), color = t.onAccent) }
}

/** A banner with an icon, title, subtitle and one action (update ready, offline, errors). */
@Composable
fun WpBanner(icon: ImageVector, title: String, subtitle: String?, action: String?, onAction: () -> Unit, modifier: Modifier = Modifier, onDismiss: Pair<String, () -> Unit>? = null) {
    val t = Wp.tokens
    Row(
        modifier
            .fillMaxWidth()
            .clip(wpShape(t.radiusSmall))
            .background(t.surface2)
            .border(BorderStroke(1.dp, t.accent), wpShape(t.radiusSmall))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, null, tint = t.accent, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = WpType.title.copy(fontSize = 15.sp), color = t.onSurface)
            if (subtitle != null) Text(subtitle, style = WpType.small, color = t.onSurfaceDim)
        }
        if (action != null) {
            WpSmallButton(action, onAction)
        }
        if (onDismiss != null) {
            Box(
                Modifier.size(44.dp).clip(wpShape(t.radiusSmall)).clickable(onClickLabel = onDismiss.first, role = Role.Button, onClick = onDismiss.second),
                contentAlignment = Alignment.Center,
            ) { Icon(WpIcons.Close, onDismiss.first, tint = t.onSurfaceDim, modifier = Modifier.size(20.dp)) }
        }
    }
}
