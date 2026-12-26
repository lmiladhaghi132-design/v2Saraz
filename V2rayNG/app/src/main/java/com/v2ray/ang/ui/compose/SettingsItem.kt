package com.v2ray.ang.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.v2ray.ang.R
import com.styropyr0.prismal.components.PrismalGlassToggle
import com.v2ray.ang.ui.glass.contentGlassSourceOrNull
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassToggleable
import com.v2ray.ang.ui.xray.LocalXrayDimens

@Composable
fun CollapsiblePreferenceGroupHeader(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = LocalDarkTheme.current
    val fa = isPersianLocale()
    val stateText = if (fa) { if (expanded) "باز" else "بسته" } else { if (expanded) "Expanded" else "Collapsed" }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .glassClickable(RoundedCornerShape(12.dp), dark, role = Role.Button) { onExpandedChange(!expanded) }
            .semantics { stateDescription = stateText }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title.uppercase(),
            color = glassPalette(dark).muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.5.sp,
            modifier = Modifier.weight(1f)
        )
        Icon(
            painter = painterResource(R.drawable.ic_expand_more_24dp),
            contentDescription = null,
            tint = glassPalette(dark).muted,
            modifier = Modifier
                .size(24.dp)
                .rotate(if (expanded) 180f else 0f)
        )
    }
}

@Composable
private fun SettingsItemRow(
    icon: Painter?,
    title: String,
    description: String?,
    enabled: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** Non-null = the whole row is the switch (Role.Switch); the trailing Switch itself is not focusable. */
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    titleWeight: FontWeight? = null
) {
    val pal = glassPalette(LocalDarkTheme.current)
    val dimens = LocalXrayDimens.current
    val compact = dimens.settingsItemMinHeight < 56.dp
    val titleColor = if (enabled) pal.ink else pal.disabledInk
    val descriptionColor = if (enabled) pal.muted else pal.disabledMuted

    // Inside a SettingsGroup the row is flat (the group draws one card + hairlines) and its
    // description is a single line. Elsewhere it stays a floating glass plate (.row-wrap in the concept).
    val grouped = LocalSettingsGrouped.current
    val dark = LocalDarkTheme.current
    val rowShape = if (grouped) RoundedCornerShape(0.dp) else RoundedCornerShape(Glass.RadiusCard)
    val interactive = when {
        checked != null && onCheckedChange != null -> Modifier.glassToggleable(checked, rowShape, dark, enabled, onValueChange = onCheckedChange)
        onClick != null -> Modifier.glassClickable(rowShape, dark, enabled, Role.Button, onClick = onClick)
        else -> Modifier
    }
    val rowModifier = if (grouped) {
        modifier
            .fillMaxWidth()
            .then(interactive)
            .defaultMinSize(minHeight = dimens.settingsItemMinHeight)
            .padding(horizontal = 16.dp, vertical = dimens.settingsItemGroupedVerticalPadding)
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .glassSurface(shape = RoundedCornerShape(Glass.RadiusCard))
            .then(interactive)
            .then(if (dimens.settingsItemMinHeight < 56.dp) Modifier.defaultMinSize(minHeight = dimens.settingsItemMinHeight) else Modifier)
            .padding(horizontal = 14.dp, vertical = dimens.settingsItemFloatingVerticalPadding)
    }
    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            val chipTint = if (enabled) pal.muted else pal.muted.copy(alpha = 0.5f)
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(Glass.RadiusChip))
                    .background(pal.ink.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = chipTint
                )
            }
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontSize = dimens.settingsItemTitleSize,
                fontWeight = titleWeight,
                color = if (grouped) pal.ink.copy(alpha = if (enabled) 1f else 0.38f) else titleColor,
                maxLines = if (compact) 2 else Int.MAX_VALUE,
                overflow = if (compact) TextOverflow.Ellipsis else TextOverflow.Clip
            )
            if (!description.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(if (grouped) 2.dp else 4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (grouped) pal.muted.copy(alpha = if (enabled) 1f else 0.5f) else descriptionColor,
                    maxLines = if (compact) 2 else Int.MAX_VALUE,
                    overflow = if (compact) TextOverflow.Ellipsis else TextOverflow.Clip
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun SettingsEditItem(
    title: String,
    value: String,
    onValueChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    enabled: Boolean = true,
    isPassword: Boolean = false,
    keyboardNumber: Boolean = false,
) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val description = if (isPassword) {
        if (value.isEmpty()) null else "******"
    } else {
        value.ifEmpty { null }
    }

    SettingsItemRow(
        icon = icon,
        title = title,
        description = description,
        enabled = enabled,
        onClick = if (enabled) {
            { showDialog = true }
        } else null,
        modifier = modifier
    )

    if (showDialog) {
        var text by rememberSaveable { mutableStateOf(value) }
        InputDialog(
            title = title,
            fields = listOf(
                InputField(
                    label = title,
                    value = text,
                    visualTransformation = VisualTransformation.None,
                    keyboardOptions = if (keyboardNumber) {
                        KeyboardOptions(keyboardType = KeyboardType.Number)
                    } else {
                        KeyboardOptions.Default
                    }
                )
            ),
            onFieldChange = { _, v -> text = v },
            confirmText = stringResource(android.R.string.ok),
            dismissText = stringResource(android.R.string.cancel),
            onConfirm = { showDialog = false; onValueChanged(text) },
            onDismiss = { showDialog = false }
        )
    }
}

@Composable
fun SettingsListItem(
    title: String,
    entries: List<String>,
    values: List<String>,
    selectedValue: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    enabled: Boolean = true,
    titleWeight: FontWeight? = null
) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val selectedIndex = values.indexOf(selectedValue).let { if (it >= 0) it else 0 }
    val summary = entries.getOrNull(selectedIndex).orEmpty()

    SettingsItemRow(
        icon = icon,
        title = title,
        description = summary.ifEmpty { null },
        enabled = enabled,
        onClick = if (enabled) {
            { showDialog = true }
        } else null,
        modifier = modifier,
        titleWeight = titleWeight
    )

    if (showDialog) {
        SelectListDialog(
            title = title,
            options = entries,
            selectedOption = summary,
            onSelected = { index, _ ->
                showDialog = false
                values.getOrNull(index)?.let(onSelected)
            },
            onDismiss = { showDialog = false },
            showRadio = true
        )
    }
}

@Composable
fun SettingsMenuItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    subtitle: String? = null
) {
    SettingsItemRow(
        icon = icon,
        title = title,
        description = subtitle,
        enabled = true,
        onClick = onClick,
        modifier = modifier
    )
}

@Composable
fun SettingsSwitchItem(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    summary: String? = null,
    enabled: Boolean = true
) {
    SettingsItemRow(
        icon = icon,
        title = title,
        description = summary,
        enabled = enabled,
        onClick = null,
        modifier = modifier,
        checked = checked,
        onCheckedChange = onCheckedChange,
        trailing = {
            GlassSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    )
}

/**
 * Prismal glass toggle on or off. Off by default: inside XrayScreen (the Settings tab) the glass toggle cannot be
 * used (see [contentGlassSourceOrNull]), so only the standalone screens would get it and the toggles would look
 * different from screen to screen. Set to true to get the glass toggle wherever it is safe.
 */
private const val USE_PRISMAL_TOGGLE = false

/**
 * Trailing switch of the settings / form rows. Prismal glass toggle when available (API 25+, "reduce effects"
 * off, a glass source in composition); otherwise the Material [Switch] with [glassSwitchColors].
 *
 * The row (glassToggleable) owns focus and semantics, so the toggle's own semantics are cleared. The Prismal
 * toggle also handles its own tap / drag and reports through [onCheckedChange]. Its track is drawn at the
 * library's fixed 64x28 dp, wider than the scaled Material switch.
 */
@Composable
fun GlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val glass = if (USE_PRISMAL_TOGGLE) contentGlassSourceOrNull() else null
    if (glass != null) {
        val pal = glassPalette(LocalDarkTheme.current)
        Box(
            modifier
                .then(if (enabled) Modifier else Modifier.alpha(0.4f))
                .clearAndSetSemantics { },
        ) {
            PrismalGlassToggle(
                selected = { checked },
                onSelect = onCheckedChange,
                backdrop = glass.prismal,
                accentColor = pal.accent,
            )
            if (!enabled) {
                // Swallow touches so a disabled toggle cannot be dragged.
                Box(
                    Modifier.matchParentSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        }
                    },
                )
            }
        }
    } else {
        Switch(
            checked = checked,
            // The row (toggleable) owns click, focus and semantics: no second focus stop, no Material ripple.
            onCheckedChange = null,
            modifier = modifier.scale(0.8f),
            colors = glassSwitchColors(),
            enabled = enabled,
        )
    }
}

/**
 * The one switch look for the whole app: checked = accent track + onAccent thumb, unchecked = trackOff
 * track + muted thumb, no borders. Use it for every Material [Switch].
 */
@Composable
fun glassSwitchColors(): androidx.compose.material3.SwitchColors {
    val pal = glassPalette(LocalDarkTheme.current)
    return SwitchDefaults.colors(
        checkedThumbColor = pal.onAccent,
        checkedTrackColor = pal.accent,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = pal.muted,
        uncheckedTrackColor = pal.trackOff,
        uncheckedBorderColor = Color.Transparent,
        disabledCheckedThumbColor = pal.onAccent.copy(alpha = 0.6f),
        disabledCheckedTrackColor = pal.accent.copy(alpha = 0.35f),
        disabledCheckedBorderColor = Color.Transparent,
        disabledUncheckedThumbColor = pal.disabledMuted,
        disabledUncheckedTrackColor = pal.trackOff.copy(alpha = 0.08f),
        disabledUncheckedBorderColor = Color.Transparent,
    )
}

/**
 * Flat toggle row for forms (e.g. "Enable update"): palette card fill + 1 dp hairline, same shape as the
 * form fields, whole row toggles. Padding matches [FormTextField] (16 dp sides, 3 dp vertical).
 */
@Composable
fun FormSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val dimens = LocalXrayDimens.current
    val compact = dimens.settingsItemMinHeight < 56.dp
    val shape = RoundedCornerShape(Glass.RadiusField)
    Box(modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 16.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .glassSurface(shape = shape)
                .glassToggleable(checked, shape, dark, enabled, onValueChange = onCheckedChange)
                .defaultMinSize(minHeight = dimens.settingsItemMinHeight)
                .padding(horizontal = 16.dp, vertical = if (compact) dimens.settingsItemGroupedVerticalPadding else 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = if (enabled) pal.ink else pal.disabledInk,
                fontSize = dimens.settingsItemTitleSize,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            GlassSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        }
    }
}