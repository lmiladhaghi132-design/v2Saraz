package com.v2ray.ang.ui.compose

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R

/** Shared dialog title: 17sp ExtraBold ink, matching GlassScreenTitle weight. */
@Composable
private fun GlassDialogTitle(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 17.sp,
        fontWeight = FontWeight.ExtraBold
    )
}

/** Shared dialog action: green for confirm, faint ink for dismiss. */
@Composable
private fun GlassDialogAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
    leading: @Composable (() -> Unit)? = null
) {
    TextButton(onClick = onClick, modifier = modifier) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            color = if (accent) colorFabActive else glassInkFaint(),
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Bold
        )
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
    onDismiss: () -> Unit
) {
    val confirmFocusRequester = remember { FocusRequester() }
    val dismissFocusRequester = remember { FocusRequester() }

    LaunchedEffect(dismissText) {
        if (dismissText != null) dismissFocusRequester.requestFocus()
        else confirmFocusRequester.requestFocus()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = title?.let { { GlassDialogTitle(it) } },
        text = {
            Text(
                text = message,
                color = glassInkSoft(),
                fontSize = 14.sp
            )
        },
        confirmButton = {
            GlassDialogAction(
                text = confirmText,
                onClick = { onConfirm(); onDismiss() },
                modifier = Modifier.focusRequester(confirmFocusRequester),
                leading = confirmIcon
            )
        },
        dismissButton = dismissText?.let { text ->
            {
                GlassDialogAction(
                    text = text,
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(dismissFocusRequester),
                    accent = false
                )
            }
        },
        shape = GlassDialogShape,
        tonalElevation = 0.dp,
        containerColor = glassSheetContainerColor()
    )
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
                tint = colorFabActive,
                modifier = Modifier.size(18.dp)
            )
        },
        onConfirm = onConfirm,
        onDismiss = onDismiss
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
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { GlassDialogTitle(title) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                fields.forEachIndexed { index, field ->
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
        },
        confirmButton = {
            GlassDialogAction(text = confirmText, onClick = onConfirm)
        },
        dismissButton = {
            GlassDialogAction(text = dismissText, onClick = onDismiss, accent = false)
        },
        shape = GlassDialogShape,
        tonalElevation = 0.dp,
        containerColor = glassSheetContainerColor()
    )
}

@Composable
fun QRCodeDialog(
    bitmap: Bitmap?,
    onDismiss: () -> Unit
) {
    if (bitmap == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(Glass.RadiusField))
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
        },
        confirmButton = {
            GlassDialogAction(
                text = stringResource(R.string.action_close),
                onClick = onDismiss
            )
        },
        shape = GlassDialogShape,
        tonalElevation = 0.dp,
        containerColor = glassSheetContainerColor()
    )
}

/**
 * When showRadio is true, displays RadioButton (single selection mode);
 * otherwise, plain clickable list mode.
 * The selectedOption parameter is used to highlight the selected item only when showRadio is true.
 */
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = title?.let { { GlassDialogTitle(it) } },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(
                    items = options,
                    key = { index, _ -> index },
                    contentType = { _, _ -> "select-row" }
                ) { index, option ->
                    val isSelected = index == selectedIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(Glass.RadiusField))
                            .background(
                                if (isSelected) colorFabActive.copy(alpha = 0.12f)
                                else Color.Transparent
                            )
                            .clickable { onSelected(index, option) }
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (showRadio) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { onSelected(index, option) },
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = colorFabActive,
                                    unselectedColor = glassInkFaint()
                                ),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                        }
                        Text(
                            text = option,
                            color = if (isSelected) colorFabActive
                            else MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            GlassDialogAction(
                text = stringResource(android.R.string.cancel),
                onClick = onDismiss,
                accent = false
            )
        },
        shape = GlassDialogShape,
        tonalElevation = 0.dp,
        containerColor = glassSheetContainerColor()
    )
}