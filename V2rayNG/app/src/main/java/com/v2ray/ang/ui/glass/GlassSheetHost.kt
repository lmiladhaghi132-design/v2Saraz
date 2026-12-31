package com.v2ray.ang.ui.glass

import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.focusable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.Animatable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.styropyr0.prismal.components.LocalPrismalParentGlassLayer
import com.styropyr0.prismal.drawPrismalGlass
import com.styropyr0.prismal.prismalGlassEffects
import com.styropyr0.prismal.shapes.PrismalRoundedRectangle
import com.styropyr0.prismal.sources.rememberPrismalGlassLayer
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.LocalDarkTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Glass source of the current screen. Provided by AppTheme (flat background) and by XrayScreen (whole screen). */
val LocalLiquidGlass = staticCompositionLocalOf<LiquidGlassState?> { null }

/**
 * Backdrop that [GlassSheet] samples: the WHOLE screen (background + content). Provided by AppTheme for every
 * screen and by XrayScreen. Kept separate from [LocalLiquidGlass] on purpose: glass buttons living inside the
 * content must not sample a source that contains themselves, but a sheet is drawn above the content so it can.
 */
val LocalGlassSheetBackdrop = staticCompositionLocalOf<LiquidGlassState?> { null }

/** Where [GlassSheet] puts its content: a layer in the SAME window, above the screen, so glass can sample the screen. */
val LocalGlassSheetHost = staticCompositionLocalOf<GlassSheetHost?> { null }

/**
 * The glass source Prismal controls placed IN THE CONTENT may sample, or null when there is none.
 *
 * XrayScreen provides one source that wraps the whole screen (every tab, including the controls), and sets
 * [LocalLiquidGlass] and [LocalGlassSheetBackdrop] to the same state. A Prismal control inside it would sample a
 * layer that contains itself: infinite RenderNode recursion and a native crash (SIGSEGV in libhwui). AppTheme's
 * source is only the flat background, which is safe. Also null when glass is unsupported or "reduce effects" is on.
 */
@Composable
internal fun contentGlassSourceOrNull(): LiquidGlassState? {
    val glass = LocalLiquidGlass.current ?: return null
    if (glass === LocalGlassSheetBackdrop.current) return null
    return if (isPrismalGlassSupported()) glass else null
}

private val SheetCorner = 32.dp
private val SheetMaxWidth = 640.dp

@Stable
internal class GlassSheetEntry(val glass: LiquidGlassState?) {
    var content: @Composable ColumnScope.() -> Unit by mutableStateOf({})
    var onDismiss: () -> Unit by mutableStateOf({})
    val visible = MutableTransitionState(false)
    var closing by mutableStateOf(false)
}

@Stable
class GlassSheetHost {
    internal val entries = mutableStateListOf<GlassSheetEntry>()
}

/**
 * Drop-in for ModalBottomSheet. The sheet is drawn as a glass panel inside the activity window
 * (a separate dialog window cannot sample the screen behind it). In "reduce effects" / unsupported
 * glass it keeps the exact same panel rules (height from content, max width, corner, scrim, handle,
 * drag-to-dismiss) with a solid palette-card surface instead of the glass draw. Only without a host
 * does it fall back to the normal ModalBottomSheet; [sheetState], [shape], [containerColor],
 * [tonalElevation] and [dragHandle] only apply to that fallback.
 */
/** One height rule for every sheet: wrap the content, up to this share of the usable window. */
const val SHEET_MAX_HEIGHT_FRACTION = 0.75f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState? = null,
    shape: Shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    containerColor: Color = Color.Unspecified,
    tonalElevation: Dp = 0.dp,
    dragHandle: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val host = LocalGlassSheetHost.current
    val glass = LocalGlassSheetBackdrop.current ?: LocalLiquidGlass.current
    if (host == null) {
        ModalBottomSheet(
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            sheetState = sheetState ?: rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = shape,
            containerColor = if (containerColor == Color.Unspecified) BottomSheetDefaults.ContainerColor else containerColor,
            tonalElevation = tonalElevation,
            dragHandle = dragHandle ?: { BottomSheetDefaults.DragHandle() },
            content = content,
        )
        return
    }
    val entry = remember { GlassSheetEntry(glass) }
    // Always show the newest content / callback.
    SideEffect {
        entry.content = content
        entry.onDismiss = onDismissRequest
    }
    DisposableEffect(host) {
        entry.closing = false
        host.entries.add(entry)
        entry.visible.targetState = true
        onDispose {
            entry.closing = true
            entry.visible.targetState = false
        }
    }
}

/** Renders every open [GlassSheet]. Place it LAST inside the root Box (AppTheme does this). */
@Composable
fun GlassSheetHostLayer(host: GlassSheetHost) {
    host.entries.toList().forEach { entry ->
        key(entry) { SheetLayer(host, entry) }
    }
}

@Composable
private fun SheetLayer(host: GlassSheetHost, entry: GlassSheetEntry) {
    val state = entry.visible
    // Remove after the exit animation has finished.
    if (entry.closing && state.isIdle && !state.currentState) {
        SideEffect { host.entries.remove(entry) }
        return
    }
    if (!entry.closing) BackHandler { entry.onDismiss() }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visibleState = state,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(180)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .pointerInput(Unit) { detectTapGestures { if (!entry.closing) entry.onDismiss() } }
                    // Modal: drags/scrolls on the scrim must not reach the content behind.
                    .pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } },
            )
        }
        AnimatedVisibility(
            visibleState = state,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(tween(280)) { it },
            exit = slideOutVertically(tween(220)) { it },
        ) {
            SheetSurface(entry)
        }
    }
}

@Composable
private fun SheetSurface(entry: GlassSheetEntry) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val dismissPx = with(density) { 110.dp.toPx() }
    val tintAlpha = if (dark) 0.72f else 0.78f
    // Exported so Prismal controls inside the sheet (toggle, segmented control, ...) sample the sheet glass itself.
    val sheetLayer = rememberPrismalGlassLayer()

    // Reduce effects / unsupported glass: same panel, solid palette-card surface.
    val glass = entry.glass?.takeIf { isPrismalGlassSupported() }
    val surface = if (glass != null) {
        Modifier.drawPrismalGlass(
            backdrop = glass.prismal,
            shape = { PrismalRoundedRectangle(SheetCorner) },
            effects = prismalGlassEffects(density),
            nestedGlassSource = sheetLayer,
            onDrawSurface = { drawRect(pal.card.copy(alpha = tintAlpha)) },
        )
    } else {
        val shape = RoundedCornerShape(SheetCorner)
        Modifier.clip(shape).background(pal.card, shape).border(1.dp, pal.hairline, shape)
    }

    // Initial accessibility/keyboard focus lands on the sheet, not behind it.
    val sheetFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { sheetFocus.requestFocus() } }
    // The panel is SheetCorner taller than visible and pushed down, so only the TOP corners show.
    Box(
        Modifier
            .focusRequester(sheetFocus)
            .focusable()
            .semantics {
                isTraversalGroup = true
                paneTitle = "Sheet"
            }
            .offset { IntOffset(0, drag.value.roundToInt()) }
            .widthIn(max = SheetMaxWidth)
            .fillMaxWidth()
            .offset(y = SheetCorner)
            .then(surface)
            .pointerInput(Unit) { detectTapGestures { /* swallow taps so the scrim does not close the sheet */ } },
    ) {
        CompositionLocalProvider(LocalPrismalParentGlassLayer provides sheetLayer) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = SheetCorner)
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
            ) {
                // Only the handle area drags the sheet, so inner scrolling keeps working.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { d ->
                                scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) }
                            },
                            onDragStopped = { velocity ->
                                if (drag.value > dismissPx || velocity > 1500f) entry.onDismiss()
                                else scope.launch { drag.animateTo(0f) }
                            },
                        ),
                ) { GlassSheetHandle() }
                entry.content(this)
            }
        }
    }
}

/**
 * Scroll-edge fade for sheet and page list content: a cheap gradient overlay (no blur/shadow pass) that hints
 * the list continues. Bottom fade shows only while more content is below unless a full page opts into
 * [alwaysShowBottomFade]; top fade only after scrolling down; both animate their alpha. The overlays have no pointer input, so touches and
 * scrolling pass straight through. Colour follows the sheet surface (palette card) in glass and
 * reduce, dark and light.
 */
@Composable
fun SheetScrollFadeBox(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    fadeColor: Color? = null,
    bottomInset: Dp = 0.dp,
    alwaysShowBottomFade: Boolean = false,
    content: @Composable () -> Unit,
) {
    SheetScrollFadeBox(
        canScrollUp = scrollState.canScrollBackward,
        canScrollDown = scrollState.canScrollForward,
        modifier = modifier,
        fadeColor = fadeColor,
        bottomInset = bottomInset,
        alwaysShowBottomFade = alwaysShowBottomFade,
        content = content,
    )
}

@Composable
fun SheetScrollFadeBox(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    fadeColor: Color? = null,
    bottomInset: Dp = 0.dp,
    alwaysShowBottomFade: Boolean = false,
    content: @Composable () -> Unit,
) {
    SheetScrollFadeBox(
        canScrollUp = listState.canScrollBackward,
        canScrollDown = listState.canScrollForward,
        modifier = modifier,
        fadeColor = fadeColor,
        bottomInset = bottomInset,
        alwaysShowBottomFade = alwaysShowBottomFade,
        content = content,
    )
}

@Composable
fun SheetScrollFadeBox(
    gridState: LazyGridState,
    modifier: Modifier = Modifier,
    fadeColor: Color? = null,
    bottomInset: Dp = 0.dp,
    alwaysShowBottomFade: Boolean = false,
    content: @Composable () -> Unit,
) {
    SheetScrollFadeBox(
        canScrollUp = gridState.canScrollBackward,
        canScrollDown = gridState.canScrollForward,
        modifier = modifier,
        fadeColor = fadeColor,
        bottomInset = bottomInset,
        alwaysShowBottomFade = alwaysShowBottomFade,
        content = content,
    )
}

@Composable
private fun SheetScrollFadeBox(
    canScrollUp: Boolean,
    canScrollDown: Boolean,
    modifier: Modifier = Modifier,
    fadeColor: Color? = null,
    bottomInset: Dp = 0.dp,
    alwaysShowBottomFade: Boolean = false,
    content: @Composable () -> Unit,
) {
    val pal = glassPalette(LocalDarkTheme.current)
    // Sheets fade to their card surface; full pages pass their page background.
    val edgeColor = fadeColor ?: pal.card
    val reducedMotion = rememberReducedMotion()
    // Top fade eases in/out over 260ms so it never pops at the scroll edge;
    // alpha-only on the gradient colour, no extra draw pass. Reduced motion snaps.
    val topAlpha by animateFloatAsState(
        targetValue = if (canScrollUp) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(260, easing = FastOutSlowInEasing),
        label = "sheetTopFade",
    )
    val bottomAlpha by animateFloatAsState(
        targetValue = if (alwaysShowBottomFade || canScrollDown) 1f else 0f,
        animationSpec = tween(180),
        label = "sheetBottomFade",
    )
    Box(modifier) {
        content()
        if (topAlpha > 0f) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                edgeColor.copy(alpha = 0.92f * topAlpha),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
        }
        if (bottomAlpha > 0f) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // bottomInset is the glass nav-bar clearance on full pages: the fade
                    // extends through it to the bottom edge, over the nav-bar area,
                    // instead of sitting above the nav bar. No pointer input, so the
                    // nav bar stays tappable. Sheets pass 0 and keep the plain 40dp fade.
                    .height(40.dp + bottomInset)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Transparent,
                                edgeColor.copy(alpha = 0.95f * bottomAlpha),
                            ),
                        ),
                    ),
            )
        }
    }
}

/**
 * The height rule for sheets with fixed content: wrap it, cap it at [SHEET_MAX_HEIGHT_FRACTION] of the usable
 * window (status bar, navigation bar and keyboard excluded) and scroll the rest. Not for lazy lists.
 */
@Composable
fun SheetBoundedScroll(content: @Composable () -> Unit) {
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val usable = windowHeight - insets.calculateTopPadding() - insets.calculateBottomPadding() - 20.dp
    val scrollState = rememberScrollState()
    SheetScrollFadeBox(scrollState) {
        Box(Modifier.heightIn(max = usable.coerceAtLeast(0.dp) * SHEET_MAX_HEIGHT_FRACTION).verticalScroll(scrollState)) {
            content()
        }
    }
}
