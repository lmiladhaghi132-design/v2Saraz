package com.v2ray.ang.ui.compose

import com.v2ray.ang.ui.glass.SHEET_MAX_HEIGHT_FRACTION
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.GlassTextMagnifier
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassPalette

/**
 * Every former center dialog now opens as the same glass bottom sheet as the
 * rename-subscription sheet: GlassSheet host (glass panel, handle, scrim,
 * drag/back/scrim dismiss, IME-docked above the keyboard), 17sp title,
 * content, then glass pill actions. RTL/LTR follow the layout direction.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassDialogSheet(
    title: String? = null,
    onDismiss: () -> Unit,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val windowHeightDp = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val available = (windowHeightDp - insets.calculateTopPadding() - insets.calculateBottomPadding() - 20.dp)
        .coerceAtLeast(0.dp)
    GlassSheet(
        onDismissRequest = onDismiss,
        shape = GlassSheetShape,
        containerColor = glassSheetContainerColor(),
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() }
    ) {
        // Scrolls when the keyboard / a long message leaves too little height.
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = available * SHEET_MAX_HEIGHT_FRACTION)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            title?.let {
                Text(
                    text = it,
                    color = currentGlassPalette().ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }
            content()
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { actions() }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/**
 * Glass pill action matching the sheet UI: green glass for the primary
 * action, neutral glass for cancel/dismiss, red glass only when destructive.
 */
@Composable
fun GlassDialogAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
    destructive: Boolean = false,
    enabled: Boolean = true,
    leading: @Composable (() -> Unit)? = null
) {
    val pal = currentGlassPalette()
    val dark = LocalDarkTheme.current
    val shape = RoundedCornerShape(16.dp)
    val tint = when {
        destructive -> pal.danger
        accent -> pal.accent
        else -> pal.ink
    }
    val fillAlpha = when {
        !enabled -> 0.04f
        destructive || accent -> if (dark) 0.20f else 0.14f
        else -> if (dark) 0.10f else 0.06f
    }
    val borderColor = when {
        destructive || accent -> tint.copy(alpha = if (enabled) 0.45f else 0.18f)
        else -> pal.hairline
    }
    val textColor = when {
        !enabled -> pal.muted.copy(alpha = 0.4f)
        destructive -> pal.danger
        accent -> pal.navSelected
        else -> pal.muted
    }
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(tint.copy(alpha = fillAlpha), shape)
            .border(1.dp, borderColor, shape)
            .clickable(role = Role.Button, enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                color = textColor,
                fontSize = 15.sp,
                fontWeight = if (accent || destructive) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String? = null,
    message: String,
    confirmText: String = stringResource(android.R.string.ok),
    dismissText: String? = stringResource(android.R.string.cancel),
    confirmIcon: @Composable (() -> Unit)? = null,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false
) {
    val confirmFocusRequester = remember { FocusRequester() }
    val dismissFocusRequester = remember { FocusRequester() }

    LaunchedEffect(dismissText) {
        if (dismissText != null) dismissFocusRequester.requestFocus()
        else confirmFocusRequester.requestFocus()
    }

    GlassDialogSheet(
        title = title,
        onDismiss = onDismiss,
        actions = {
            if (dismissText != null) {
                GlassDialogAction(
                    text = dismissText,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).focusRequester(dismissFocusRequester),
                    accent = false
                )
            }
            GlassDialogAction(
                text = confirmText,
                onClick = { onConfirm(); onDismiss() },
                modifier = Modifier.weight(1f).focusRequester(confirmFocusRequester),
                destructive = destructive,
                leading = confirmIcon
            )
        }
    ) {
        Text(
            text = message,
            color = glassInkSoft(),
            fontSize = 14.sp
        )
    }
}

/**
 * Two-choice dialog. Unlike [ConfirmDialog], tapping outside / pressing back only calls
 * [onDismiss] ("decide later") and never counts as either choice.
 */
@Composable
fun ChoiceDialog(
    title: String,
    message: String,
    primaryText: String,
    secondaryText: String,
    onPrimary: () -> Unit,
    onSecondary: () -> Unit,
    onDismiss: () -> Unit,
    /** While true a spinner with [loadingText] replaces the buttons, so the user knows to wait. */
    loading: Boolean = false,
    loadingText: String = ""
) {
    val pal = currentGlassPalette()
    GlassDialogSheet(
        title = title,
        onDismiss = { if (!loading) onDismiss() },
        actions = {
            if (!loading) {
                GlassDialogAction(
                    text = secondaryText,
                    onClick = onSecondary,
                    modifier = Modifier.weight(1f),
                    accent = false
                )
                GlassDialogAction(
                    text = primaryText,
                    onClick = onPrimary,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    ) {
        Column {
            Text(
                text = message,
                color = glassInkSoft(),
                fontSize = 14.sp
            )
            if (loading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = pal.accent
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Text(
                        text = loadingText,
                        color = glassInkSoft(),
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
fun DeleteConfirmDialog(
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    ConfirmDialog(
        message = message,
        confirmText = stringResource(R.string.action_delete),
        confirmIcon = {
            Icon(
                painter = painterResource(R.drawable.ic_delete_24dp),
                contentDescription = null,
                tint = currentGlassPalette().danger,
                modifier = Modifier.size(18.dp)
            )
        },
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        destructive = true
    )
}

data class InputField(
    val label: String,
    val value: String,
    val singleLine: Boolean = true,
    val visualTransformation: VisualTransformation = VisualTransformation.None,
    val keyboardOptions: KeyboardOptions = KeyboardOptions.Default
)

@Composable
fun InputDialog(
    title: String,
    fields: List<InputField>,
    onFieldChange: (Int, String) -> Unit,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    GlassDialogSheet(
        title = title,
        onDismiss = onDismiss,
        actions = {
            GlassDialogAction(
                text = dismissText,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                accent = false
            )
            GlassDialogAction(
                text = confirmText,
                onClick = onConfirm,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            fields.forEachIndexed { index, field ->
                GlassTextMagnifier(Modifier.fillMaxWidth(), surface = glassSheetContainerColor()) {
                    OutlinedTextField(
                        value = field.value,
                        onValueChange = { onFieldChange(index, it) },
                        label = {
                            Text(
                                text = field.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        singleLine = field.singleLine,
                        maxLines = if (field.singleLine) 1 else 5,
                        visualTransformation = field.visualTransformation,
                        keyboardOptions = field.keyboardOptions,
                        shape = RoundedCornerShape(Glass.RadiusField),
                        colors = glassFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun QRCodeDialog(
    bitmap: Bitmap?,
    onDismiss: () -> Unit
) {
    if (bitmap == null) return
    GlassDialogSheet(
        onDismiss = onDismiss,
        actions = {
            GlassDialogAction(
                text = stringResource(R.string.action_close),
                onClick = onDismiss,
                modifier = Modifier.weight(1f)
            )
        }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(Glass.RadiusField))
                // QR plate stays white: scanners need dark modules on a light quiet zone in both themes.
                .background(Color.White)
                .padding(10.dp)
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = stringResource(R.string.title_qr_code),
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
            )
        }
    }
}

/**
 * Single-choice picker as a bottom sheet (same GlassSheet as the rest of the app: glass in normal
 * mode, solid palette card in reduce-effects, 32 dp top corners, handle, scrim, drag/back/scrim
 * dismiss), instead of a centered dialog of separate bordered cards.
 *
 * The options form one grouped card (24 dp radius, card fill + ink overlay + hairline, like
 * GlassSheetGroup) split by hairline dividers inset to the label text. The selected row gets a soft accent tint, a short
 * accent bar on the start edge (left in LTR, right in RTL) and the trailing radio — no full
 * green border. Tapping a row applies it immediately via [onSelected], exactly as before; there
 * is no Cancel button because scrim tap, drag-down and back all dismiss.
 *
 * When showRadio is true, displays RadioButton (single selection mode) and [selectedOption]
 * highlights the current item; otherwise, plain clickable list mode.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SelectListDialog(
    title: String? = null,
    options: List<String>,
    selectedOption: String = "",
    onSelected: (Int, String) -> Unit,
    onDismiss: () -> Unit,
    showRadio: Boolean = false
) {
    val selectedIndex = if (showRadio) options.indexOf(selectedOption) else -1
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    // Open scrolled so the current choice is visible (one row of context above it).
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (selectedIndex > 0) selectedIndex - 1 else 0
    )
    val density = LocalDensity.current
    val windowHeightDp = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val available = (windowHeightDp - insets.calculateTopPadding() - insets.calculateBottomPadding() - 20.dp)
        .coerceAtLeast(0.dp)
    // Start-side corners flat (left LTR / right RTL), like the server list
    // container, so the selected accent bar sits flush on that edge.
    val groupShape = RoundedCornerShape(24.dp)

    GlassSheet(
        onDismissRequest = onDismiss,
        shape = GlassSheetShape,
        containerColor = glassSheetContainerColor(),
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = available * SHEET_MAX_HEIGHT_FRACTION)
                .padding(bottom = 20.dp)
        ) {
            title?.let { GlassSheetTitle(text = it, modifier = Modifier.padding(horizontal = 2.dp)) }
            SheetScrollFadeBox(
                listState = listState,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .weight(1f, fill = false)
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .clip(groupShape)
                        .background(pal.card, groupShape)
                        .background(
                            pal.ink.copy(alpha = if (dark) 0.03f else 0.02f),
                            groupShape
                        )
                        .border(1.dp, pal.hairline, groupShape)
                ) {
                    itemsIndexed(
                        items = options,
                        key = { index, _ -> index },
                        contentType = { _, _ -> "select-row" }
                    ) { index, option ->
                        val isSelected = index == selectedIndex
                        Column {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (isSelected) {
                                            Modifier.background(
                                                pal.accent.copy(alpha = if (dark) 0.16f else 0.10f)
                                            )
                                        } else Modifier
                                    )
                                    .semantics { selected = isSelected }
                                    .glassClickable(
                                        RectangleShape, dark,
                                        role = if (showRadio) Role.RadioButton else Role.Button
                                    ) { onSelected(index, option) }
                                    .heightIn(min = 60.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (isSelected) {
                                    // Start-edge accent bar; start/end corners follow the layout
                                    // direction, so it sits on the right in RTL, left in LTR.
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .width(3.5.dp)
                                            .height(28.dp)
                                            .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                                            .background(pal.navSelected)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = option,
                                        color = pal.ink,
                                        fontSize = 15.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (showRadio) {
                                        Spacer(modifier = Modifier.width(12.dp))
                                        // Radio in the same 40 dp rounded-14 chip as sheet row icons:
                                        // accent tint when selected, ink at 7% otherwise.
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    if (isSelected) pal.accent.copy(alpha = 0.14f)
                                                    else pal.ink.copy(alpha = 0.07f)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            RadioButton(
                                                selected = isSelected,
                                                onClick = null,
                                                colors = RadioButtonDefaults.colors(
                                                    selectedColor = pal.navSelected,
                                                    unselectedColor = pal.muted
                                                ),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            // Divider always laid out (1dp reserved, no shift);
                            // it fades out next to the selected row.
                            if (index < options.lastIndex) {
                                // Instant, no tween: a timed fade made borders
                                // lag behind selection changes.
                                val dividerAlpha =
                                    if (isSelected || index + 1 == selectedIndex) 0f else 1f
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 18.dp)
                                        .height(1.dp)
                                        .graphicsLayer { alpha = dividerAlpha }
                                        .background(pal.hairline)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}