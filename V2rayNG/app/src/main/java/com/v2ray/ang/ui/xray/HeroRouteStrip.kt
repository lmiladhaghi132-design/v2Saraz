package com.v2ray.ang.ui.xray

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.ui.glass.rememberReducedMotion
import kotlinx.coroutines.flow.first
import kotlin.math.PI
import kotlin.math.sin

/** True while the host lifecycle is at least STARTED. Infinite animations stop below that. */
@Composable
internal fun rememberIsStarted(): Boolean {
    val state = LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    return state.value.isAtLeast(Lifecycle.State.STARTED)
}

/** Visual phase of the hero card. Drives the route strip, the card colors and the button. */
internal enum class HeroPhase { IDLE, CONNECTING, CONNECTED, CONNECT_FAILED }

/**
 * Slim route strip: origin dot at the start, a curved line, destination badge at the end.
 * Same geometry as the prototype's 320x44 strip, scaled to the width. Mirrors in RTL.
 *
 *  - IDLE: dashed line, "X" badge.
 *  - CONNECTING: dashes flow (1.2 s loop), the destination dot pulses (1.4 s loop, expanding ring).
 *    Auto fades in two alternative curves (alpha .6).
 *  - CONNECTED: solid line, check badge, a small white dot travels along the line (2.2 s loop).
 *    On a NEW connect the line is drawn once (500 ms), the badge pops (spring) and the check is
 *    drawn (250 ms). A restored session shows the final state at once. Auto curves fade to .3.
 *  - CONNECT_FAILED / ping failed: "!" badge that shakes once (300 ms, 2 oscillations).
 *
 * Colors are lambdas and every animated value is read inside the draw lambda only, so no frame of
 * any animation recomposes this composable. Infinite loops are off under reduced motion and
 * while the lifecycle is below STARTED.
 */
@Composable
internal fun HeroRouteStrip(
    phase: HeroPhase,
    auto: Boolean,
    line: () -> Color,
    cardBg: () -> Color,
    height: Dp,
    modifier: Modifier = Modifier,
    pingFailed: Boolean = false,
    warn: Color = Color.Unspecified,
) {
    val pal = currentGlassPalette()
    // Default warning color comes from the palette (amber); callers may still pass their own.
    val warnColor = if (warn == Color.Unspecified) pal.amber else warn
    val reduced = rememberReducedMotion()
    val started = rememberIsStarted()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val live = !reduced && started

    // The traveling dot starts only AFTER the success sequence (route, badge, check) has finished, so its
    // clock begins at 0 exactly when it appears and it always leaves from the origin.
    val route = remember { Animatable(if (phase == HeroPhase.CONNECTED) 1f else 0f) }
    val badge = remember { Animatable(if (phase == HeroPhase.CONNECTED) 1f else 0f) }
    val check = remember { Animatable(if (phase == HeroPhase.CONNECTED) 1f else 0f) }
    val dotReady = remember { mutableStateOf(phase == HeroPhase.CONNECTED) }
    LaunchedEffect(phase) {
        if (phase == HeroPhase.CONNECTED) {
            if (!dotReady.value) {
                snapshotFlow { route.value >= 1f && badge.value >= 1f && check.value >= 1f }.first { it }
                dotReady.value = true
            }
        } else dotReady.value = false
    }

    // Independent loops, each exists only while it is visible.
    val dashOn = live && phase == HeroPhase.CONNECTING
    val pulseOn = live && phase == HeroPhase.CONNECTING
    val travelOn = live && phase == HeroPhase.CONNECTED && dotReady.value
    val dashClock: State<Float> = if (dashOn) {
        rememberInfiniteTransition(label = "heroDash").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "heroDashT",
        )
    } else remember { mutableFloatStateOf(0f) }
    val pulseClock: State<Float> = if (pulseOn) {
        rememberInfiniteTransition(label = "heroPulse").animateFloat(
            0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "heroPulseT",
        )
    } else remember { mutableFloatStateOf(0f) }
    val travelClock: State<Float> = if (travelOn) {
        rememberInfiniteTransition(label = "heroTravel").animateFloat(
            0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "heroTravelT",
        )
    } else remember { mutableFloatStateOf(0f) }

    // Alternative curves: fade in to .6 while connecting, down to .3 once connected, out otherwise.
    val altAlpha = animateFloatAsState(
        targetValue = when (phase) {
            HeroPhase.CONNECTING -> 0.6f
            HeroPhase.CONNECTED -> 0.3f
            else -> 0f
        },
        animationSpec = tween(if (reduced) 150 else 400, easing = FastOutSlowInEasing),
        label = "heroAltAlpha",
    )

    // Connect success sequence. A session that is already CONNECTED when this composes starts at 1
    // (no replay); only CONNECTING -> CONNECTED plays it.
    LaunchedEffect(phase, reduced) {
        when {
            phase == HeroPhase.CONNECTING -> {
                val v = if (reduced) 1f else 0f
                route.snapTo(v); badge.snapTo(v); check.snapTo(v)
            }
            phase == HeroPhase.CONNECTED -> {
                if (!reduced && (route.value < 1f || badge.value < 1f || check.value < 1f)) {
                    route.animateTo(1f, tween(500, easing = LinearEasing))
                    badge.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 400f))
                    check.animateTo(1f, tween(250, easing = LinearEasing))
                } else {
                    route.snapTo(1f); badge.snapTo(1f); check.snapTo(1f)
                }
            }
            else -> { route.snapTo(1f); badge.snapTo(1f); check.snapTo(1f) }
        }
    }

    // One short shake of the "!" badge: 300 ms, 2 oscillations, decaying.
    val bangShown = phase == HeroPhase.CONNECT_FAILED || (phase == HeroPhase.CONNECTED && pingFailed)
    val shake = remember { Animatable(1f) }
    LaunchedEffect(bangShown, reduced) {
        if (bangShown && !reduced) {
            shake.snapTo(0f)
            shake.animateTo(1f, tween(300, easing = LinearEasing))
        } else shake.snapTo(1f)
    }

    Canvas(modifier.fillMaxWidth().height(height)) {
        val lineC = line()
        val bg = cardBg()
        val u = size.height / 44f                       // 1 prototype unit in px
        val sx = size.width / 320f
        fun px(x: Float) = (if (rtl) 320f - x else x) * sx
        fun pt(x: Float, y: Float) = Offset(px(x), y * u)

        val connected = phase == HeroPhase.CONNECTED
        val connecting = phase == HeroPhase.CONNECTING
        val p0 = pt(40f, 26f)
        val p2 = pt(280f, 22f)
        val c = pt(160f, -6f)

        fun curve(control: Offset) = Path().apply {
            moveTo(p0.x, p0.y); quadraticTo(control.x, control.y, p2.x, p2.y)
        }

        // Alternative routes (Auto).
        val alt = altAlpha.value
        if (auto && alt > 0.01f) {
            val altStyle = Stroke(
                width = 2f * u, cap = StrokeCap.Round,
                pathEffect = if (connected) null else PathEffect.dashPathEffect(floatArrayOf(3f * u, 6f * u), 0f),
            )
            drawPath(curve(pt(160f, 46f)), lineC.copy(alpha = alt), style = altStyle)
            drawPath(curve(pt(160f, -20f)), lineC.copy(alpha = alt), style = altStyle)
        }

        // Main route. Connected: solid, drawn once with trim 0 -> 1 on a new connect.
        val mainPath = curve(c)
        if (connected) {
            val trim = route.value.coerceIn(0f, 1f)
            val toDraw = if (trim >= 1f) mainPath else {
                val pm = PathMeasure()
                pm.setPath(mainPath, false)
                Path().also { pm.getSegment(0f, pm.length * trim, it, true) }
            }
            if (trim > 0f) {
                drawPath(toDraw, lineC, style = Stroke(width = 3f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        } else {
            // Dashes flow origin -> destination: 2 dash periods (22 units) per 1.2 s loop, seamless.
            val dashPhase = if (connecting) -dashClock.value * 22f * u else 0f
            drawPath(
                mainPath, lineC,
                style = Stroke(
                    width = 2.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f * u, 6f * u), dashPhase),
                ),
            )
        }

        // Origin.
        drawCircle(lineC.copy(alpha = 0.22f), 9f * u, p0)
        drawCircle(lineC, 5f * u, p0)
        drawCircle(bg, 2.5f * u, p0)

        // Destination badge (prototype scale .8).
        val sp = shake.value
        val shakeX = (sin(4.0 * PI * sp) * (1f - sp)).toFloat() * 4f * u
        val d = Offset(p2.x + shakeX, p2.y)
        when (phase) {
            HeroPhase.IDLE -> {
                drawCircle(lineC, 12f * u, d)
                drawX(d, 3.6f * u, bg, 2.1f * u)
            }
            HeroPhase.CONNECTING -> {
                val pc = pulseClock.value
                val scale = 1f + 0.15f * sin(PI * pc).toFloat()        // 1 -> 1.15 -> 1
                if (pulseOn) {                                          // expanding, fading ring
                    drawCircle(
                        lineC.copy(alpha = 0.35f * (1f - pc)), (11.2f + 12f * pc) * u, d,
                        style = Stroke(width = 1.5f * u),
                    )
                }
                drawCircle(lineC.copy(alpha = 0.22f), 16f * u * scale, d)
                drawCircle(lineC, 11.2f * u * scale, d)
                drawCircle(bg, 3.2f * u * scale, d)
            }
            HeroPhase.CONNECTED -> {
                val bs = badge.value.coerceAtLeast(0f)                  // spring may overshoot > 1: that is the pop
                if (bs > 0f) {
                    if (pingFailed) {
                        drawCircle(warnColor.copy(alpha = 0.22f), 17.6f * u * bs, d)
                        drawCircle(warnColor, 12.8f * u * bs, d)
                        drawBang(d, u * 0.8f * bs, bg)
                    } else {
                        drawCircle(lineC.copy(alpha = 0.22f), 17.6f * u * bs, d)
                        drawCircle(pal.accent, 12.8f * u * bs, d)
                        drawCheck(d, u * 0.8f, pal.onAccent, check.value.coerceIn(0f, 1f))
                    }
                }
            }
            HeroPhase.CONNECT_FAILED -> {
                drawCircle(lineC, 12f * u, d)
                drawBang(d, u * 0.8f, bg)
            }
        }

        // Traveling dot (connected, after the success sequence): leaves the origin, fades in over the
        // first 12 % and fades out over the last 18 % of the 2.2 s loop, so it never pops at either end.
        // Static mid-way under reduced motion.
        if (connected && dotReady.value && !pingFailed) {
            val t = if (travelOn) travelClock.value else 0.5f
            val fade = if (travelOn) minOf(t / 0.12f, (1f - t) / 0.18f, 1f).coerceIn(0f, 1f) else 1f
            val mt = 1f - t
            val x = mt * mt * p0.x + 2f * mt * t * c.x + t * t * p2.x
            val y = mt * mt * p0.y + 2f * mt * t * c.y + t * t * p2.y
            drawCircle(pal.ink.copy(alpha = fade), 4f * u, Offset(x, y))
        }
    }
}

private fun DrawScope.drawX(center: Offset, r: Float, color: Color, width: Float) {
    drawLine(color, Offset(center.x - r, center.y - r), Offset(center.x + r, center.y + r), width, StrokeCap.Round)
    drawLine(color, Offset(center.x + r, center.y - r), Offset(center.x - r, center.y + r), width, StrokeCap.Round)
}

/** Check mark from the prototype (-5,0 -> -1.5,4 -> 5.5,-3.5), [k] = px per prototype unit, [trim] 0..1 draws it progressively. */
private fun DrawScope.drawCheck(center: Offset, k: Float, color: Color, trim: Float = 1f) {
    if (trim <= 0f) return
    val path = Path().apply {
        moveTo(center.x - 5f * k, center.y)
        lineTo(center.x - 1.5f * k, center.y + 4f * k)
        lineTo(center.x + 5.5f * k, center.y - 3.5f * k)
    }
    val shown = if (trim >= 1f) path else {
        val pm = PathMeasure()
        pm.setPath(path, false)
        Path().also { pm.getSegment(0f, pm.length * trim, it, true) }
    }
    drawPath(shown, color, style = Stroke(2.8f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** "!" from the prototype: a bar from -6 to 1 and a dot at +6. */
private fun DrawScope.drawBang(center: Offset, k: Float, color: Color) {
    drawLine(color, Offset(center.x, center.y - 6f * k), Offset(center.x, center.y + 1f * k), 2.8f * k, StrokeCap.Round)
    drawCircle(color, 1.7f * k, Offset(center.x, center.y + 6f * k))
}
