package com.v2ray.ang.ui.xray

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.graphicsLayer
import com.v2ray.ang.ui.main.CrossfadeText
import com.v2ray.ang.ui.main.PillTextState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.ui.glass.GlassSpinner
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.LiquidGlassState
import com.v2ray.ang.ui.glass.glassEffect
import com.v2ray.ang.ui.glass.glassFocusRing
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.rememberGlassIndication
import com.v2ray.ang.ui.glass.rememberGlassInteraction
import com.v2ray.ang.ui.glass.isPrismalGlassSupported
import com.v2ray.ang.ui.glass.rememberReducedMotion
import com.styropyr0.prismal.components.PrismalGlassButton
import com.styropyr0.prismal.shapes.PrismalCapsule

internal enum class HeroButtonKind { CONNECT, CONNECTING, TESTING, DISCONNECT, DISCONNECTING, RETRY }

private val ButtonRadius = 30.dp

/**
 * Prevent a vertical swipe that starts on this button from being handed to the
 * parent scrolling container. The down/up events remain available to the button's
 * own clickable handler, so taps still activate normally.
 */
private fun Modifier.blockParentScrollWhilePressed(onPressChange: (Boolean) -> Unit): Modifier = pointerInput(Unit) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Main)
        onPressChange(true)
        var moved = 0f
        var claimed = false
        try {
        do {
            val event = awaitPointerEvent(PointerEventPass.Main)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (change.pressed) {
                val d = change.position - change.previousPosition
                moved += kotlin.math.abs(d.y)
                // Jitter during a normal tap must not be consumed (that would cancel the click).
                // Only once the finger has clearly started a vertical drag do we keep the parent
                // list from taking over.
                if (moved > slop) claimed = true
                if (claimed && d != Offset.Zero) change.consume()
            }
        } while (event.changes.any { it.pressed })
        } finally {
            onPressChange(false)
        }
    }
}

/**
 * Full-width connect button for the hero card. Same pipeline as GlassConnectOrb (glass effect,
 * press/hover indication, focus ring, switch semantics) but a capsule across the card.
 * Same size in every state; only fill, icon, label and shimmer change.
 * Connecting stays tappable: it is the Cancel button for the in-flight attempt.
 * Testing (batch tcping / real-delay) likewise: the button becomes Cancel for the test.
 * Disconnecting is blocked (a stop is already on its way).
 * Needs a [glass] source that is not one of its ancestors (see XrayHeroCard).
 */
@Composable
internal fun HeroConnectButton(
    kind: HeroButtonKind,
    label: String,
    onClick: () -> Unit,
    glass: LiquidGlassState,
    tier: GlassTier,
    dark: Boolean,
    contentDescription: String,
    stateText: String,
    modifier: Modifier = Modifier,
    height: Dp = 60.dp,
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val shape = RoundedCornerShape(ButtonRadius)
    val source = remember { MutableInteractionSource() }
    val ix = rememberGlassInteraction(source)
    val indication = rememberGlassIndication(shape, dark, reduced)
    val usable = kind != HeroButtonKind.DISCONNECTING

    // Button surfaces come from the palette: neutral = card, connected/disconnecting = accent tint over card.
    // Transitional states stay readable but quieter and non-interactive.
    val prismal = isPrismalGlassSupported()
    // Idle Connect/Retry is the primary action: solid green. White text on the deeper light-mode green,
    // near-black text on the brighter dark-mode accent.
    val idleTreatment = kind == HeroButtonKind.CONNECT || kind == HeroButtonKind.RETRY
    val connectSurface = if (dark) pal.accent else Color(0xFF0B7A3B)
    val connectGradient = if (dark) listOf(Color(0xFF4BDB8E), pal.accent, Color(0xFF2AB169))
    else listOf(Color(0xFF108A45), Color(0xFF0B7A3B), Color(0xFF086531))
    val connectedSurface = pal.accent.copy(alpha = 0.14f).compositeOver(pal.card)
    val connectingSurface = pal.card
    val disconnectingSurface = pal.accent.copy(alpha = 0.12f).compositeOver(pal.card)
    val connectedContent = pal.navSelected
    val connectingContent = pal.muted
    val disconnectingContent = pal.navSelected
    val rim = if (kind == HeroButtonKind.DISCONNECT || kind == HeroButtonKind.DISCONNECTING) pal.accent.copy(alpha = 0.35f) else pal.hairline

    val connectContent = if (dark) pal.onAccent else Color.White
    // Press feedback: scale 0.97 with a spring. The scale is read in graphicsLayer (draw phase).
    val pressed = remember { mutableStateOf(false) }
    val pressScale = animateFloatAsState(
        targetValue = if (pressed.value && usable && !reduced) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "heroBtnPress",
    )
    val started = rememberIsStarted()
    // The glass tier keeps its original elevation look; the flat fallback gets no shadow.
    val buttonModifier = (if (idleTreatment && !dark && prismal) {
        modifier.shadow(8.dp, shape, clip = false)
    } else modifier)
        .graphicsLayer { scaleX = pressScale.value; scaleY = pressScale.value }
        .blockParentScrollWhilePressed { pressed.value = it }

    val fillTarget = when (kind) {
        HeroButtonKind.CONNECT, HeroButtonKind.RETRY -> connectSurface
        HeroButtonKind.DISCONNECT -> connectedSurface
        HeroButtonKind.CONNECTING, HeroButtonKind.TESTING -> connectingSurface
        HeroButtonKind.DISCONNECTING -> disconnectingSurface
    }
    val contentTarget = when (kind) {
        HeroButtonKind.CONNECT, HeroButtonKind.RETRY -> connectContent
        HeroButtonKind.DISCONNECT -> connectedContent
        HeroButtonKind.CONNECTING, HeroButtonKind.TESTING -> connectingContent
        HeroButtonKind.DISCONNECTING -> disconnectingContent
    }
    val colorSpec = if (reduced) tween<Color>(150) else tween<Color>(400, easing = FastOutSlowInEasing)
    val fill = animateColorAsState(fillTarget, colorSpec, label = "heroBtnFill")
    val content by animateColorAsState(contentTarget, colorSpec, label = "heroBtnContent")

    // Shimmer sweeps across while connecting. Read in the draw phase only.
    val shimmerOn = (kind == HeroButtonKind.CONNECTING || kind == HeroButtonKind.TESTING || kind == HeroButtonKind.DISCONNECTING) && !reduced && started
    val shimmer: State<Float> = if (shimmerOn) {
        rememberInfiniteTransition(label = "heroBtnShimmer").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "heroBtnShimmerX",
        )
    } else remember { mutableFloatStateOf(0f) }

    // Use the same Prismal capsule renderer as the header controls on supported Android versions.
    // Keep the in-house glass pipeline as the API 24 fallback. The surface is deliberately only
    // the button bounds; no effect is applied to the surrounding hero card.
    if (prismal) {
        Box(
            buttonModifier
                .fillMaxWidth()
                .height(height)
                .semantics {
                    this.contentDescription = contentDescription
                    this.stateDescription = stateText
                    this.role = Role.Switch
                },
            contentAlignment = Alignment.Center,
        ) {
            PrismalGlassButton(
                onClick = { if (usable) onClick() },
                backdrop = glass.prismal,
                modifier = Modifier.matchParentSize(),
                isInteractive = usable,
                height = null,
                shape = { PrismalCapsule() },
                tint = fill.value,
                contentPadding = PaddingValues(0.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val r = CornerRadius(ButtonRadius.toPx())
                            // Solid gradient so the backdrop cannot wash the green out; it keeps some depth.
                            if (idleTreatment) {
                                drawRoundRect(
                                    Brush.linearGradient(
                                        connectGradient,
                                        start = Offset(0f, 0f),
                                        end = Offset(size.width, size.height),
                                    ),
                                    cornerRadius = r,
                                )
                            }
                            // A restrained top-left reflection and fine rim match the header glass.
                            drawRoundRect(
                                Brush.linearGradient(
                                    listOf(Color.White.copy(alpha = if (dark) 0.20f else 0.30f), Color.Transparent),
                                    start = Offset.Zero, end = Offset(size.width * 0.62f, size.height),
                                ),
                                cornerRadius = r,
                            )
                            drawRoundRect(
                                if (!dark && kind == HeroButtonKind.DISCONNECT) Color(0xFFA9D9B9)
                                else Color.White.copy(alpha = if (dark) 0.28f else 0.48f),
                                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                                size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
                                cornerRadius = r,
                                style = Stroke(1.dp.toPx()),
                            )
                            if (shimmerOn) {
                                val band = size.width * 0.35f
                                val cx = -band + (size.width + 2f * band) * shimmer.value
                                val clip = Path().apply {
                                    addRoundRect(RoundRect(0f, 0f, size.width, size.height, r))
                                }
                                clipPath(clip) {
                                    drawRect(
                                        Brush.horizontalGradient(
                                            listOf(Color.Transparent, Color.White.copy(alpha = 0.18f), Color.Transparent),
                                            startX = cx - band / 2f, endX = cx + band / 2f,
                                        ),
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    ButtonContent(kind, label, content, reduced, started)
                }
            }
        }
    } else {
        // Android 7.0 fallback: retain the original custom glass interaction and focus behavior.
        Box(
            buttonModifier
                .fillMaxWidth()
                .height(height)
                .clickable(
                    interactionSource = source, indication = indication,
                    enabled = usable, role = Role.Switch, onClick = onClick,
                )
                .semantics {
                    this.contentDescription = contentDescription
                    this.stateDescription = stateText
                    this.role = Role.Switch
                }
                .glassFocusRing({ usable && ix.focused.value }, shape, pal.focusRing)
                .glassEffect(tier, glass, dark)
                .drawBehind {
                    // Flat fallback: solid state fill + 1 dp rim. No gradients, sheen or shimmer.
                    val r = CornerRadius(ButtonRadius.toPx())
                    drawRoundRect(fill.value, cornerRadius = r)
                    drawRoundRect(
                        rim,
                        topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                        size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
                        cornerRadius = r, style = Stroke(1.dp.toPx()),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            ButtonContent(kind, label, content, reduced, started)
        }
    }
}


/**
 * Normal / Landscape: unchanged. Compact: if icon + label do not fit the button width, the leading icon is
 * dropped first; if the label alone still does not fit, its size steps down (never overflows the capsule).
 */
@Composable
private fun ButtonContent(
    kind: HeroButtonKind,
    label: String,
    content: Color,
    reduced: Boolean,
    started: Boolean,
) {
    if (LocalXrayLayoutMode.current != XrayLayoutMode.Compact) {
        ButtonContentRow(kind, label, content, reduced, started, showIcon = true, labelSize = 16.sp)
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val inherited = LocalTextStyle.current
        fun labelWidth(size: androidx.compose.ui.unit.TextUnit): Dp = with(density) {
            measurer.measure(
                text = label,
                style = inherited.merge(TextStyle(fontSize = size, fontWeight = FontWeight.Bold)),
                maxLines = 1, softWrap = false,
            ).size.width.toDp()
        }
        val room = maxWidth - 16.dp // keep the label off the capsule edge
        val iconBlock = 26.dp + 10.dp
        val showIcon = room >= iconBlock + labelWidth(16.sp)
        val labelSize = when {
            showIcon || room >= labelWidth(16.sp) -> 16.sp
            room >= labelWidth(14.sp) -> 14.sp
            else -> 12.sp
        }
        ButtonContentRow(kind, label, content, reduced, started, showIcon = showIcon, labelSize = labelSize)
    }
}

@Composable
private fun ButtonContentRow(
    kind: HeroButtonKind,
    label: String,
    content: Color,
    reduced: Boolean,
    started: Boolean,
    showIcon: Boolean,
    labelSize: androidx.compose.ui.unit.TextUnit,
) {
    Row(
        Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showIcon) Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            // Icon swap: crossfade + scale 0.8 -> 1 over 200 ms (a plain 150 ms crossfade when reduced).
            AnimatedContent(
                targetState = kind,
                transitionSpec = {
                    if (reduced) fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                    else (fadeIn(tween(200)) + scaleIn(initialScale = 0.8f, animationSpec = tween(200))) togetherWith
                        fadeOut(tween(200))
                },
                contentAlignment = Alignment.Center,
                label = "heroBtnIcon",
            ) { k ->
                Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                    when (k) {
                        HeroButtonKind.CONNECT -> Icon(
                            Icons.Filled.PowerSettingsNew, contentDescription = null, tint = content, modifier = Modifier.size(26.dp),
                        )
                        HeroButtonKind.CONNECTING, HeroButtonKind.TESTING, HeroButtonKind.DISCONNECTING ->
                            GlassSpinner(content, reduced || !started, 24.dp, 3f)
                        HeroButtonKind.DISCONNECT -> Canvas(Modifier.size(26.dp)) {
                            val side = 14.dp.toPx()
                            drawRoundRect(
                                content, topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f),
                                size = Size(side, side), cornerRadius = CornerRadius(4.dp.toPx()),
                            )
                        }
                        HeroButtonKind.RETRY -> Icon(
                            painterResource(R.drawable.ic_lg_restart_alt_24dp), contentDescription = null,
                            tint = content, modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }
        if (showIcon) Spacer(Modifier.width(10.dp))
        CrossfadeText(
            state = PillTextState(label, label, content),
            fontSize = labelSize, fontWeight = FontWeight.Bold,
        )
    }
}