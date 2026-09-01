package com.v2ray.ang.ui.compose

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Liquid-glass form field colours.
 *
 * Text, label, cursor and caret colours are all stated explicitly so the field
 * stays legible and fully editable on both the light and the dark backdrop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glassFieldColors(): androidx.compose.material3.TextFieldColors {
    val dark = LocalDarkTheme.current
    val ink = MaterialTheme.colorScheme.onSurface
    val faint = MaterialTheme.colorScheme.outline
    val accent = Color(0xFF2FB26A)
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = ink,
        unfocusedTextColor = ink,
        disabledTextColor = ink.copy(alpha = 0.5f),
        focusedContainerColor = if (dark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.92f),
        unfocusedContainerColor = if (dark) Color.White.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.62f),
        disabledContainerColor = if (dark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.40f),
        focusedBorderColor = accent.copy(alpha = 0.55f),
        unfocusedBorderColor = if (dark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.85f),
        disabledBorderColor = if (dark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.5f),
        focusedLabelColor = accent,
        unfocusedLabelColor = faint,
        disabledLabelColor = faint.copy(alpha = 0.6f),
        focusedPlaceholderColor = faint,
        unfocusedPlaceholderColor = faint,
        focusedTrailingIconColor = faint,
        unfocusedTrailingIconColor = faint,
        cursorColor = accent,
        selectionColors = TextSelectionColors(
            handleColor = accent,
            backgroundColor = accent.copy(alpha = 0.30f)
        )
    )
}

/** Concept form input: soft white glass plate, 16dp radius, green focus rim. */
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
            .padding(horizontal = 16.dp, vertical = 3.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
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

/** Concept form select: same glass plate with the chevron affordance. */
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
            .padding(horizontal = 16.dp, vertical = 3.dp)
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { if (editable) onValueChange(it) },
            readOnly = !editable,
            enabled = enabled,
            label = {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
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
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.verticalScrollbar(menuScrollState),
            scrollState = menuScrollState,
            containerColor = glassSheetContainerColor()
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = option,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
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
