package com.v2ray.ang.ui.compose

import androidx.activity.compose.BackHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.glass.GlassTextMagnifier
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.contentGlassSourceOrNull
import com.styropyr0.prismal.components.PrismalGlassProgressBar
import sh.calvin.reorderable.ReorderableCollectionItemScope

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    onBackClick: () -> Unit,
    isLoading: Boolean = false,
    isSearchActive: Boolean = false,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onSearchClose: () -> Unit = {},
    searchPlaceholder: String? = null,
    navigationIcon: @Composable (() -> Unit)? = null,
    containerColor: Color = Color.Transparent,
    // Short/landscape screens: Material3's TopAppBar has a fixed ~64dp
    // minimum height that can't be shrunk from the outside, so compact mode
    // swaps in a plain Row of the same content at a height that actually
    // responds to the available space instead of a hardcoded bar height.
    compact: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val pal = currentGlassPalette()
    val backLabel = stringResource(R.string.ui_back)
    // System back closes search first instead of leaving the screen.
    BackHandler(enabled = isSearchActive) { onSearchClose() }
    Column {
        if (compact) {
            CompactTopBar(
                title = title,
                onBackClick = onBackClick,
                isSearchActive = isSearchActive,
                searchQuery = searchQuery,
                onSearchQueryChange = onSearchQueryChange,
                onSearchClose = onSearchClose,
                searchPlaceholder = searchPlaceholder,
                navigationIcon = navigationIcon,
                containerColor = containerColor,
                actions = actions
            )
        } else {
            TopAppBar(
                title = {
                    if (isSearchActive) {
                        SearchInputField(
                            query = searchQuery,
                            onQueryChange = onSearchQueryChange,
                            placeholder = searchPlaceholder
                        )
                    } else {
                        GlassScreenTitle(text = title)
                    }
                },
                navigationIcon = {
                    if (navigationIcon != null) {
                        navigationIcon()
                    } else {
                        Box(modifier = Modifier.padding(start = 6.dp, end = 2.dp)) {
                            GlassIconButton(
                                painter = painterResource(R.drawable.ic_arrow_back_24dp),
                                contentDescription = backLabel,
                                onClick = if (isSearchActive) onSearchClose else onBackClick
                            )
                        }
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = containerColor,
                    titleContentColor = pal.ink,
                    navigationIconContentColor = pal.ink,
                    actionIconContentColor = pal.ink
                ),
                // Landscape phones commonly place the camera cutout along this top edge
                // rather than centered, so the status-bar-only default inset used to let
                // the menu/back icon render underneath it. Pulling in the display cutout
                // (in addition to the status bar) on the top+horizontal sides fixes that
                // without affecting the bottom edge, which Scaffold already handles.
                windowInsets = WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                )
            )
        }
        AnimatedVisibility(
            visible = isLoading,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            val glassState = contentGlassSourceOrNull()
            if (glassState != null) {
                // Prismal glass track (fixed 8dp). Track alpha follows the app theme, not the system theme.
                PrismalGlassProgressBar(
                    progress = { 0f },
                    indeterminate = true,
                    backdrop = glassState.prismal,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    trackAlpha = if (LocalDarkTheme.current) 0.36f else 0.2f,
                    accentColor = pal.accent,
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = pal.accent, trackColor = pal.hairline)
            }
        }
    }
}

/**
 * Height-aware replacement for Material3's TopAppBar, used only in compact
 * (short/landscape) layouts where the standard bar's fixed ~64dp minimum
 * height would eat into the little vertical space available for the list.
 * Same content, same actions, same insets handling -- just a shorter,
 * plain Row instead of a fixed-height Material component.
 */
@Composable
private fun CompactTopBar(
    title: String,
    onBackClick: () -> Unit,
    isSearchActive: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchClose: () -> Unit,
    searchPlaceholder: String?,
    navigationIcon: @Composable (() -> Unit)?,
    containerColor: Color,
    actions: @Composable RowScope.() -> Unit
) {
    val backLabel = stringResource(R.string.ui_back)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(containerColor)
            // Same reasoning as the standard bar's windowInsets above: pull in
            // the display cutout, not just the status bar, since landscape
            // phones often place the cutout along this edge.
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Horizontal + WindowInsetsSides.Top
                )
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (navigationIcon != null) {
            navigationIcon()
        } else {
            Box(modifier = Modifier.padding(start = 4.dp, end = 2.dp)) {
                GlassIconButton(
                    painter = painterResource(R.drawable.ic_arrow_back_24dp),
                    contentDescription = backLabel,
                    onClick = if (isSearchActive) onSearchClose else onBackClick,
                    size = 36.dp
                )
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 6.dp)
        ) {
            if (isSearchActive) {
                SearchInputField(
                    query = searchQuery,
                    onQueryChange = onSearchQueryChange,
                    placeholder = searchPlaceholder
                )
            } else {
                GlassScreenTitle(text = title, fontSize = 18.sp)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            actions()
        }
    }
}

@Composable
private fun SearchInputField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String?
) {
    val pal = currentGlassPalette()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        GlassTextMagnifier(Modifier.weight(1f)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = TextStyle(color = pal.ink, fontSize = 16.sp),
                placeholder = { if (placeholder != null) Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = pal.muted, fontSize = 16.sp)) },
                shape = CircleShape,
                colors = glassFieldColors(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                // Inside the pill as a trailing icon, so the field keeps its full
                // width and the button reads as part of the same surface instead of
                // a loose glyph parked next to it.
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        ClearQueryChip(onClick = { onQueryChange("") })
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
            )
        }
    }
}

/**
 * The "clear the query" affordance inside a search field: a flat ink-tinted circle (the field itself is a
 * flat card, so no glass here) with a drawn X glyph. The tap area is 48 dp; the visible circle is 30 dp.
 */
@Composable
private fun ClearQueryChip(onClick: () -> Unit) {
    val pal = currentGlassPalette()
    val label = stringResource(R.string.ui_clear)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(pal.ink.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(11.dp)) {
                val stroke = 1.8.dp.toPx()
                drawLine(pal.muted, Offset(0f, 0f), Offset(size.width, size.height), stroke, StrokeCap.Round)
                drawLine(pal.muted, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
            }
        }
    }
}

// This is an extension on ReorderableCollectionItemScope rather than on Modifier
// because longPressDraggableHandle() below is itself only callable within that
// scope -- there's no Modifier-only signature to delegate to.
@Suppress("ModifierFactoryExtensionFunction")
@Composable
fun ReorderableCollectionItemScope.reorderableDragHandle(): Modifier {
    val hapticFeedback = LocalHapticFeedback.current
    return Modifier.longPressDraggableHandle(
        onDragStarted = {
            // Platform haptics honor the user's touch-feedback setting.
            hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
        }
    )
}

// isDragging is accepted (and passed through from ReorderableItem's content
// lambda by every caller) purely so the parameter list matches that lambda's
// shape; there's currently no per-item visual to drive with it.
@Composable
fun ReorderableListItem(
    scope: ReorderableCollectionItemScope,
    @Suppress("UNUSED_PARAMETER") isDragging: Boolean,
    content: @Composable RowScope.() -> Unit
) {
    // No Surface here: it painted an opaque colorScheme.surface rectangle behind
    // every row. The row content draws its own (glass) background.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(with(scope) { reorderableDragHandle() }),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

@Composable
fun ReorderableGridItem(
    scope: ReorderableCollectionItemScope,
    @Suppress("UNUSED_PARAMETER") isDragging: Boolean,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(with(scope) { reorderableDragHandle() })
    ) {
        content()
    }
}

/**
 * Flat accent action button (replaces Material's FloatingActionButton, which carries a shadow):
 * solid accent circle, onAccent icon, 56 dp, press/hover overlay from [glassClickable].
 */
@Composable
fun FlatFab(
    painter: androidx.compose.ui.graphics.painter.Painter,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = LocalDarkTheme.current
    val pal = currentGlassPalette()
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(pal.accent)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
            .glassClickable(CircleShape, dark, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            painter = painter,
            contentDescription = null,
            tint = pal.onAccent,
            modifier = Modifier.size(24.dp)
        )
    }
}