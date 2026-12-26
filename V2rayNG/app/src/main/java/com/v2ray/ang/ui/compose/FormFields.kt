package com.v2ray.ang.ui.compose

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.ui.glass.GlassTextMagnifier

/**
 * Flat form field colours, all from the glass palette: card container (same solid colour in every state,
 * so the floating-label notch matches it), 1 dp hairline border, accent border when focused,
 * muted label/placeholder, ink text, accent cursor + selection.
 * (Material draws the focused outline at its default thickness; only the colour is ours.)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassFieldColors(): androidx.compose.material3.TextFieldColors {
    val pal = currentGlassPalette()
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = pal.ink,
        unfocusedTextColor = pal.ink,
        disabledTextColor = pal.disabledInk,
        focusedContainerColor = pal.card,
        unfocusedContainerColor = pal.card,
        disabledContainerColor = pal.card,
        focusedBorderColor = pal.accent,
        unfocusedBorderColor = pal.hairline,
        disabledBorderColor = pal.hairline,
        focusedLabelColor = pal.muted,
        unfocusedLabelColor = pal.muted,
        disabledLabelColor = pal.disabledMuted,
        focusedPlaceholderColor = pal.muted,
        unfocusedPlaceholderColor = pal.muted,
        disabledPlaceholderColor = pal.disabledMuted,
        focusedTrailingIconColor = pal.muted,
        unfocusedTrailingIconColor = pal.muted,
        disabledTrailingIconColor = pal.disabledMuted,
        cursorColor = pal.accent,
        selectionColors = TextSelectionColors(
            handleColor = pal.accent,
            backgroundColor = pal.accent.copy(alpha = 0.30f)
        )
    )
}

/**
 * Floating label of the outlined fields. The notch Material cuts into the container shows whatever is
 * behind the field (the page), so the lower half of the label (the part inside the card) is backed with
 * the card colour, extended by the 4 dp notch padding on each side. The upper half stays transparent:
 * it sits on the border line outside the card, over the page.
 */
@Composable
internal fun FormFieldLabel(text: String) {
    val pal = currentGlassPalette()
    Text(
        text = text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.drawBehind {
            val pad = 4.dp.toPx()
            drawRect(
                color = pal.card,
                topLeft = Offset(-pad, size.height / 2f),
                size = Size(size.width + 2f * pad, size.height / 2f)
            )
        }
    )
}

/** Flat form input: card fill, hairline border, accent focus border. */
@Composable
fun FormTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    placeholder: String? = null,
    maxLines: Int = 5,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp)
    ) {
        GlassTextMagnifier(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { FormFieldLabel(label) },
                placeholder = placeholder?.let { { Text(it, fontSize = 14.sp) } },
                singleLine = false,
                maxLines = maxLines,
                enabled = enabled,
                readOnly = false,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                shape = RoundedCornerShape(Glass.RadiusField),
                colors = glassFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Flat form select: same field with the chevron affordance. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormDropdownField(
    label: String,
    value: String,
    options: List<String>,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    editable: Boolean = false,
    enabled: Boolean = true,
    placeholder: String? = null,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val menuScrollState = rememberScrollState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { newExpanded ->
            if (!enabled) return@ExposedDropdownMenuBox
            if (!editable && newExpanded) {
                keyboardController?.hide()
            }
            expanded = newExpanded
        },
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 4.dp, end = 16.dp)
    ) {
        GlassTextMagnifier(Modifier.fillMaxWidth(), enabled = editable) {
            OutlinedTextField(
                value = value,
                onValueChange = { if (editable) onValueChange(it) },
                readOnly = !editable,
                enabled = enabled,
                label = { FormFieldLabel(label) },
                placeholder = { if (placeholder != null) Text(placeholder, fontSize = 14.sp) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                shape = RoundedCornerShape(Glass.RadiusField),
                colors = glassFieldColors(),
                modifier = Modifier
                    .menuAnchor(
                        type = if (editable) ExposedDropdownMenuAnchorType.PrimaryEditable
                        else ExposedDropdownMenuAnchorType.PrimaryNotEditable
                    )
                    .fillMaxWidth()
                    .onFocusChanged { focusState ->
                        if (!editable && focusState.isFocused) {
                            keyboardController?.hide()
                        }
                    }
            )
        }
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.verticalScrollbar(menuScrollState),
            scrollState = menuScrollState,
            shape = RoundedCornerShape(24.dp),
            containerColor = glassSheetContainerColor(),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, currentGlassPalette().hairline)
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = currentGlassPalette().ink
                        )
                    },
                    onClick = {
                        onValueChange(option)
                        expanded = false
                        focusManager.clearFocus()
                    }
                )
            }
        }
    }
}
