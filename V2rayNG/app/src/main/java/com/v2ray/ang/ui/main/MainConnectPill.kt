package com.v2ray.ang.ui.main

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import com.v2ray.ang.R
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.compose.isPersianLocale
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

private val ConnectedColor = Color(0xFF2FB26A)
private val PingFailedColor = Color(0xFFE0A83A)
private val KnobOffColor = Color(0xFFB3B5BD)
private val KnobPingColor = Color(0xFFD8DAE0)
private val ArrowDownColor = Color(0xFF2FB26A)
private val ArrowUpColor = Color(0xFF5B7FD8)

private enum class PingOutcome { NONE, SUCCESS, FAILED }

private enum class Line1State { CUSTOM, TESTING, CONNECTING, DISCONNECTING, SUCCESS, FAILED, CONNECTED, IDLE }

private const val PING_WARMUP_MS = 1400L
private const val PING_MAX_ATTEMPTS = 3
private const val PING_ATTEMPT_TIMEOUT_MS = 2200L
private const val PING_RETRY_BACKOFF_MS = 700L
private const val RESULT_DISPLAY_MS = 3600L
// How long the active Auto/SMART member label must hold steady before line 2 follows it.
// Under a flapping network the "active" member can flip back and forth much faster than a
// human reads it; without this, each flip replays the 180ms line-2 crossfade immediately,
// so the caption looks like it's flickering. A brief hold-off means only a member that's
// actually stuck around gets shown, while the crossfade itself is untouched otherwise.
private const val AUTO_MEMBER_LABEL_DEBOUNCE_MS = 2500L
const val PREF_AUTO_TEST_AFTER_CONNECT = "pref_auto_test_after_connect"
const val PREF_CONNECTED_SINCE_MILLIS = "pref_connected_since_millis"

private fun parseLatencyMs(text: String): String? =
    Regex("""(\d+)\s*ms""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)

private fun formatElapsed(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun countryCodeToFlagEmoji(countryCode: String): String {
    return countryCode.uppercase().map { char ->
        Character.toChars(0x1F1E6 + (char - 'A')).concatToString()
    }.joinToString("")
}

private data class IpDisplayInfo(
    val flag: String,
    val ip: String,
    val countryCode: String?
)

private fun parseExitIp(exitIp: String): IpDisplayInfo {
    if (exitIp.isBlank()) return IpDisplayInfo("", "", null)
    val match = Regex("""^\(([A-Z]{2})\)\s*(.+)$""").find(exitIp.trim())
    return if (match != null) {
        val cc = match.groupValues[1]
        val ip = match.groupValues[2]
        IpDisplayInfo(countryCodeToFlagEmoji(cc), ip, cc)
    } else {
        IpDisplayInfo("", exitIp, null)
    }
}

/**
 * Snapshot of a piece of pill text.
 *
 * [key] identifies the *kind* of content being shown (e.g. "connected", "testing") and is what
 * actually gates the crossfade animation. [text]/[color] are the live values rendered on screen.
 * This split matters for text that updates frequently but non-meaningfully -- e.g. the
 * "Connected · 00:42" timer -- so those updates recompose the text in place, smoothly, without
 * replaying the enter/exit animation every second.
 */
private data class PillTextState(val key: Any, val text: String, val color: Color)

private const val PILL_TEXT_TRANSITION_MS = 180

/**
 * Subtle, lightweight text-crossfade used throughout the pill for state-label changes
 * (e.g. "Tap to test ping" -> "Testing..." -> "Success · 42ms").
 *
 * Old and new text simply cross-fade in place, with matching, symmetric timing for the fade and
 * the size change, so nothing finishes early/late and there's no leftover motion or layout jump.
 * Size changes are not clipped, keeping the pill's own layout stable during the transition.
 */
@Composable
private fun CrossfadeText(
    state: PillTextState,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 14.sp,
    fontWeight: FontWeight = FontWeight.Bold,
    letterSpacing: TextUnit = 0.sp,
    textAlign: TextAlign = TextAlign.Center,
    maxLines: Int = 1,
    // Forces tabular (equal-width) digit glyphs. Needed for any label built around a
    // ticking value -- e.g. "Connected · 00:42" -- because with the font's normal,
    // proportional digits some digits (like "1") are narrower than others. That makes
    // the *fixed* "Connected" text visually creep left/right by a pixel or two every
    // single second as the digits after it change width, even though line1State (and
    // therefore the crossfade key) never changes and no animation is replaying.
    // Tabular figures make every digit occupy the same width, so the fixed part of the
    // label stays put while only the digits themselves update.
    tabularNums: Boolean = false,
) {
    AnimatedContent(
        targetState = state,
        contentKey = { it.key },
        modifier = modifier,
        transitionSpec = {
            val spec = tween<Float>(durationMillis = PILL_TEXT_TRANSITION_MS, easing = FastOutSlowInEasing)
            fadeIn(animationSpec = spec)
                .togetherWith(fadeOut(animationSpec = spec))
                .using(
                    SizeTransform(clip = false) { _, _ ->
                        tween(durationMillis = PILL_TEXT_TRANSITION_MS, easing = FastOutSlowInEasing)
                    }
                )
        },
        label = "pillCrossfadeText"
    ) { target ->
        Text(
            text = target.text,
            fontSize = fontSize,
            fontWeight = fontWeight,
            color = target.color,
            letterSpacing = letterSpacing,
            maxLines = maxLines,
            textAlign = textAlign,
            overflow = TextOverflow.Ellipsis,
            style = if (tabularNums) {
                LocalTextStyle.current.copy(fontFeatureSettings = "tnum")
            } else {
                LocalTextStyle.current
            }
        )
    }
}

@Composable
fun MainConnectPill(
    displayText: String,
    isRunning: Boolean,
    isTesting: Boolean,
    autoTestRequestId: Long,
    pingResultRequestId: Long,
    pingResultText: String,
    onAction: (MainAction) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    blurEnabled: Boolean = true,
    canConnect: Boolean = true,
    exitIp: String = "",
    isCheckingIp: Boolean = false,
    onCheckIp: (() -> Unit)? = null,
    totalDownloadBytes: Long = 0L,
    totalUploadBytes: Long = 0L,
    // Remarks of whichever server an active Auto/SMART session is actually
    // routing traffic through right now (see CoreServiceManager
    // .getActiveAutoMemberRemarks), or null when not applicable -- not
    // connected, connected through a manual/single config, or no traffic
    // attributed yet this session. When present, replaces the idle
    // "tap to test ping" hint on line 2 so the user always has an answer to
    // "which config did Auto pick" without leaving the home screen.
    activeAutoMemberLabel: String? = null,
    // True on short/landscape screens: shrinks the pill's vertical footprint
    // (padding, knob row height, stats row height) so it stops crowding the
    // server list, while keeping every stat and control it has in the normal
    // size -- nothing here is hidden, only made denser.
    compact: Boolean = false,
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    var optimisticRunning by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(isRunning) {
        if (optimisticRunning == isRunning) optimisticRunning = null
    }
    LaunchedEffect(optimisticRunning) {
        val requested = optimisticRunning ?: return@LaunchedEffect
        delay(8000.milliseconds)
        if (optimisticRunning == requested && isRunning != requested) {
            optimisticRunning = null
        }
    }
    val effectiveRunning = optimisticRunning ?: isRunning

    // True only while we're optimistically showing "running" ahead of the real core --
    // i.e. the brief window between the user tapping Connect and the service actually
    // confirming `isRunning = true`. Used to keep purely-decorative "we're connected"
    // feedback (the halo) from firing before the core has actually connected, and to
    // give this window its own "Connecting…" label instead of reusing the ping-test
    // "Testing…" text.
    val isConnecting = effectiveRunning && !isRunning

    // The mirror image of isConnecting: the user tapped Disconnect (optimisticRunning is
    // now false) but the core hasn't confirmed the stop yet, so `isRunning` is still true.
    // Without a distinct label here the pill used to jump straight to "Not connected"
    // the instant the user tapped, even though the VPN was, in reality, still up --
    // giving a false sense that traffic had already stopped routing through it.
    val isDisconnecting = !effectiveRunning && isRunning

    // `isRunning` and `canConnect` are plain parameters, not State, so a `pointerInput`/
    // `draggable` handler that closes over them directly can end up executing a stale
    // snapshot of their values: those gesture coroutines only restart when their own key
    // list changes (see the `pointerInput(maxOffsetPx, effectiveRunning, isRtl)` below),
    // and `effectiveRunning` does NOT change merely because `isRunning` does while an
    // optimistic value is active -- that's exactly the pending-toggle window this file
    // needs to reason about correctly. rememberUpdatedState (already used below for the
    // ping-result fields) guarantees every handler reads the true, current value no
    // matter when its enclosing coroutine was last (re)started.
    val latestIsRunning by rememberUpdatedState(isRunning)
    val latestCanConnect by rememberUpdatedState(canConnect)

    fun requestToggle() {
        val wantsRunning = !effectiveRunning
        if (wantsRunning && !latestCanConnect) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onAction(MainAction.ToggleService)
            return
        }
        // A previous toggle is still waiting for the real service state to confirm it
        // (see the 8s optimistic-timeout above). The Activity's toggle handler decides
        // start-vs-stop purely from the *real* isRunning, not this Composable's optimistic
        // value -- so firing a second ToggleService now would ask for the same direction
        // a second time (e.g. two "start" calls) instead of the reversal the user actually
        // wants, leaving the pill showing one state while the service is actually doing
        // another. Ignore the tap until the pending request resolves one way or the other.
        if (optimisticRunning != null && optimisticRunning != latestIsRunning) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        optimisticRunning = wantsRunning
        onAction(MainAction.ToggleService)
    }

    var isPinging by remember { mutableStateOf(false) }
    var isWarmingUp by remember { mutableStateOf(false) }
    var pingOutcome by remember { mutableStateOf(PingOutcome.NONE) }
    var acceptedPingLatencyMs by remember { mutableStateOf<String?>(null) }
    val latestPingResultRequestId by rememberUpdatedState(pingResultRequestId)
    val latestPingResultText by rememberUpdatedState(pingResultText)
    var pingJob by remember { mutableStateOf<Job?>(null) }

    fun runPingAttempts(warmupMs: Long) {
        if (pingJob?.isActive == true) return
        val requestId = System.nanoTime()
        pingJob = scope.launch {
            isPinging = true
            pingOutcome = PingOutcome.NONE
            acceptedPingLatencyMs = null
            if (warmupMs > 0) {
                isWarmingUp = true
                delay(warmupMs.milliseconds)
                isWarmingUp = false
            }
            repeat(PING_MAX_ATTEMPTS) { attempt ->
                onAction(MainAction.TestCurrentServer(requestId))
                var waitedMs = 0L
                while (waitedMs < PING_ATTEMPT_TIMEOUT_MS) {
                    delay(50.milliseconds)
                    waitedMs += 50L
                    if (latestPingResultRequestId == requestId) {
                        val ms = parseLatencyMs(latestPingResultText)
                        acceptedPingLatencyMs = ms
                        pingOutcome = if (ms != null) PingOutcome.SUCCESS else PingOutcome.FAILED
                        isPinging = false
                        return@launch
                    }
                }
                if (attempt < PING_MAX_ATTEMPTS - 1) {
                    delay((PING_RETRY_BACKOFF_MS + attempt * 500L).milliseconds)
                }
            }
            acceptedPingLatencyMs = null
            pingOutcome = PingOutcome.FAILED
            isPinging = false
        }
    }

    fun startPingTest() = runPingAttempts(warmupMs = 0L)

    var handledAutoTestRequestId by remember { mutableLongStateOf(autoTestRequestId) }
    LaunchedEffect(autoTestRequestId) {
        if (autoTestRequestId != handledAutoTestRequestId && effectiveRunning &&
            MmkvManager.decodeSettingsBool(PREF_AUTO_TEST_AFTER_CONNECT, true)
        ) {
            runPingAttempts(warmupMs = PING_WARMUP_MS)
        }
        handledAutoTestRequestId = autoTestRequestId
    }
    LaunchedEffect(effectiveRunning) {
        if (!effectiveRunning) {
            pingJob?.cancel()
            isPinging = false
            isWarmingUp = false
            pingOutcome = PingOutcome.NONE
            acceptedPingLatencyMs = null
        }
    }
    LaunchedEffect(pingOutcome) {
        if (pingOutcome != PingOutcome.NONE) {
            delay(RESULT_DISPLAY_MS.milliseconds)
            pingOutcome = PingOutcome.NONE
            acceptedPingLatencyMs = null
        }
    }

    var connectedAtMillis by remember { mutableStateOf<Long?>(null) }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(isRunning) {
        if (!isRunning) {
            connectedAtMillis = null
            elapsedSeconds = 0L
            MmkvManager.encodeSettings(PREF_CONNECTED_SINCE_MILLIS, "")
            return@LaunchedEffect
        }
        if (connectedAtMillis == null) {
            val persisted = MmkvManager.decodeSettingsString(PREF_CONNECTED_SINCE_MILLIS, "")
                ?.toLongOrNull()
            connectedAtMillis = persisted ?: System.currentTimeMillis().also {
                MmkvManager.encodeSettings(PREF_CONNECTED_SINCE_MILLIS, it.toString())
            }
        }
        while (true) {
            val start = connectedAtMillis ?: return@LaunchedEffect
            elapsedSeconds = (System.currentTimeMillis() - start) / 1000L
            delay(1000.milliseconds)
        }
    }

    // Debounced view of `activeAutoMemberLabel` (see its doc comment above and
    // AUTO_MEMBER_LABEL_DEBOUNCE_MS above): a value only takes effect once it has held
    // steady for the debounce window. Appearing or disappearing entirely (null <-> a
    // label) still applies immediately -- only a *switch between two real members* is
    // debounced, since that's the only case a flapping network can cause to repeat.
    var debouncedAutoMemberLabel by remember { mutableStateOf(activeAutoMemberLabel) }
    LaunchedEffect(activeAutoMemberLabel) {
        val previous = debouncedAutoMemberLabel
        if (activeAutoMemberLabel == previous) return@LaunchedEffect
        if (previous.isNullOrBlank() || activeAutoMemberLabel.isNullOrBlank()) {
            debouncedAutoMemberLabel = activeAutoMemberLabel
        } else {
            // Restarts (cancelling this delay) if activeAutoMemberLabel changes again
            // before it elapses, since this whole effect re-launches on that key --
            // so only a member that's actually stuck around gets applied.
            delay(AUTO_MEMBER_LABEL_DEBOUNCE_MS.milliseconds)
            debouncedAutoMemberLabel = activeAutoMemberLabel
        }
    }

    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.surface.luminance() > 0.5f

    val ink = if (isLight) Color(0xFF1C1D21) else Color(0xFFECEEF3)
    val inkFaint = if (isLight) Color(0xFF9A9CA6) else Color(0xFF8C8F99)
    val hairline = if (isLight) Color(0x1A1C1D21) else Color(0x1AFFFFFF)

    val knobColor by animateColorAsState(
        targetValue = when {
            isPinging -> KnobPingColor
            effectiveRunning -> ConnectedColor
            else -> KnobOffColor
        },
        animationSpec = tween(durationMillis = 300),
        label = "knobColor"
    )

    val plateAlpha by animateColorAsState(
        targetValue = if (isLight) {
            Color.White.copy(alpha = if (effectiveRunning) 0.75f else 0.55f)
        } else {
            Color(0xFF2A303A).copy(alpha = if (effectiveRunning) 0.75f else 0.55f)
        },
        animationSpec = tween(durationMillis = 300),
        label = "plateAlpha"
    )

    val panelShape = RoundedCornerShape(32.dp)

    val ipInfo = remember(exitIp) { parseExitIp(exitIp) }

    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 360.dp)
                .padding(vertical = if (compact) 6.dp else 10.dp),
            contentAlignment = Alignment.Center
        ) {
            // Breakpoints based on the pill's own measured width, not the raw screen width
            // (which the pill doesn't fill). This is what lets the same layout hold together
            // on a small phone in landscape, a large phone, and a tablet, without separate
            // size classes for each.
            val isNarrow = maxWidth < 300.dp
            val isVeryNarrow = maxWidth < 260.dp
            if (effectiveRunning && !isConnecting && !isPinging && !isWarmingUp) {
                val infinite = rememberInfiniteTransition(label = "halo")
                val halo by infinite.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 2400, easing = LinearEasing)
                    ),
                    label = "haloProgress"
                )
                Canvas(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val s = 1f + halo * 0.10f
                            scaleX = s
                            scaleY = s
                            alpha = (1f - halo) * 0.5f
                        }
                ) {
                    val stroke = 1.5.dp.toPx()
                    drawRoundRect(
                        color = ConnectedColor.copy(alpha = 0.4f),
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(32.dp.toPx(), 32.dp.toPx()),
                        style = Stroke(width = stroke)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = 15.dp,
                        shape = panelShape,
                        ambientColor = Color.Transparent,
                        spotColor = Color(0xFF050614).copy(alpha = 0.45f)
                    )
                    .clip(panelShape)
                    .then(
                        if (blurEnabled) {
                            Modifier.hazeEffect(state = hazeState) {
                                backgroundColor = Color.Transparent
                                blurRadius = 24.dp
                                noiseFactor = 0.04f
                                tints = listOf(
                                    HazeTint(
                                        if (isLight) Color.White.copy(alpha = 0.18f)
                                        else Color.Black.copy(alpha = 0.20f)
                                    )
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
                    .background(plateAlpha)
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = if (isLight) 0.55f else 0.25f),
                                Color.White.copy(alpha = if (isLight) 0.28f else 0.10f)
                            )
                        ),
                        shape = panelShape
                    )
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (compact) 48.dp else 60.dp)
                ) {
                    val density = LocalDensity.current
                    val knobSize = when {
                        compact && isVeryNarrow -> 38.dp
                        compact -> 44.dp
                        isVeryNarrow -> 50.dp
                        else -> 56.dp
                    }
                    val knobPadding = if (compact) 3.dp else 4.dp
                    val trackWidthPx = with(density) { maxWidth.toPx() }
                    val knobSizePx = with(density) { knobSize.toPx() }
                    val knobPaddingPx = with(density) { knobPadding.toPx() }
                    val maxOffsetPx = (trackWidthPx - knobSizePx - knobPaddingPx * 2).coerceAtLeast(0f)

                    val offsetX = remember { Animatable(if (effectiveRunning) maxOffsetPx else 0f) }
                    var dragging by remember { mutableStateOf(false) }

                    LaunchedEffect(effectiveRunning, maxOffsetPx, dragging) {
                        if (!dragging) {
                            offsetX.animateTo(
                                if (effectiveRunning) maxOffsetPx else 0f,
                                animationSpec = spring(dampingRatio = 0.7f, stiffness = 320f)
                            )
                        }
                    }

                    val toggleContentDescription = stringResource(R.string.connection_pill_toggle_description)
                    val latencyMs = acceptedPingLatencyMs

                    // line1State identifies the *kind* of label shown (independent of the per-second
                    // elapsed-time tick), so the crossfade animation only fires on meaningful state
                    // changes -- never once a second while simply connected and idle.
                    val line1State = when {
                        isTesting && !isPinging && !isWarmingUp -> Line1State.CUSTOM
                        isPinging || isWarmingUp -> Line1State.TESTING
                        // Connecting/Disconnecting get their own states rather than folding
                        // into TESTING: that string is a ping-test label ("Testing…"), and
                        // showing it while the core is merely starting or stopping made the
                        // pill look like it was ping-testing a connection that either wasn't
                        // up yet or was already going away.
                        isConnecting -> Line1State.CONNECTING
                        isDisconnecting -> Line1State.DISCONNECTING
                        pingOutcome == PingOutcome.SUCCESS && latencyMs != null -> Line1State.SUCCESS
                        pingOutcome == PingOutcome.FAILED -> Line1State.FAILED
                        effectiveRunning -> Line1State.CONNECTED
                        else -> Line1State.IDLE
                    }
                    val line1Text = when (line1State) {
                        Line1State.CUSTOM -> displayText
                        Line1State.TESTING -> stringResource(R.string.connection_test_testing)
                        Line1State.CONNECTING -> stringResource(R.string.connection_pill_connecting)
                        Line1State.DISCONNECTING -> stringResource(R.string.connection_pill_disconnecting)
                        Line1State.SUCCESS -> stringResource(R.string.connection_pill_ping_success, latencyMs ?: "")
                        Line1State.FAILED -> stringResource(R.string.connection_pill_ping_failed)
                        // Ticks every second, but line1State stays CONNECTED throughout, so
                        // CrossfadeText (keyed on line1State) updates this in place with no
                        // replayed animation -- only entering/leaving CONNECTED animates.
                        Line1State.CONNECTED -> stringResource(
                            R.string.connection_pill_connected_elapsed,
                            formatElapsed(elapsedSeconds)
                        )
                        Line1State.IDLE -> stringResource(R.string.connection_not_connected)
                    }

                    val line2Text = when {
                        isTesting && !isPinging && !isWarmingUp -> ""
                        isWarmingUp -> stringResource(R.string.connection_pill_warming_up)
                        isPinging -> stringResource(R.string.connection_pill_measuring_latency)
                        // Line 1 already says "Connecting…" / "Disconnecting…"; leave line 2
                        // blank rather than repeating it or (as before) showing the ping-test
                        // "Warming up…" caption under a connect/disconnect that has nothing to
                        // do with warming up.
                        isConnecting || isDisconnecting -> ""
                        pingOutcome == PingOutcome.FAILED -> stringResource(R.string.connection_pill_no_response)
                        // Surfaces which config Auto actually picked right here, instead of
                        // making the user dig into the server list to find out. Falls back to
                        // the normal ping hint for manual (non policy-group) connections, where
                        // this is always null since there's nothing to disambiguate.
                        effectiveRunning && !debouncedAutoMemberLabel.isNullOrBlank() -> {
                            val autoWord = if (isPersianLocale()) "خودکار" else "Auto"
                            "$autoWord · $debouncedAutoMemberLabel"
                        }
                        effectiveRunning -> stringResource(R.string.connection_pill_tap_to_test_ping)
                        !canConnect -> stringResource(R.string.connection_pill_select_config_first)
                        else -> stringResource(R.string.connection_pill_slide_to_connect)
                    }

                    val line1Color = when (pingOutcome) {
                        PingOutcome.SUCCESS -> ConnectedColor
                        PingOutcome.FAILED -> PingFailedColor
                        PingOutcome.NONE -> ink
                    }

                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .semantics(mergeDescendants = true) {
                                role = Role.Switch
                                stateDescription = if (line2Text.isNotBlank()) {
                                    "$line1Text. $line2Text"
                                } else {
                                    line1Text
                                }
                                contentDescription = toggleContentDescription
                            }
                            .draggable(
                                state = rememberDraggableState { rawDelta ->
                                    val delta = if (isRtl) -rawDelta else rawDelta
                                    val newValue = (offsetX.value + delta).coerceIn(0f, maxOffsetPx)
                                    scope.launch { offsetX.snapTo(newValue) }
                                },
                                orientation = Orientation.Horizontal,
                                onDragStarted = { dragging = true },
                                onDragStopped = {
                                    val fraction = if (maxOffsetPx > 0f) offsetX.value / maxOffsetPx else 0f
                                    val wantsRunning = fraction > 0.5f
                                    dragging = false
                                    if (wantsRunning && !latestCanConnect) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onAction(MainAction.ToggleService)
                                    } else if (wantsRunning != effectiveRunning &&
                                        (optimisticRunning == null || optimisticRunning == latestIsRunning)
                                    ) {
                                        // See requestToggle() for why a still-pending toggle must
                                        // finish (or time out) before a new one is allowed: the
                                        // real start/stop decision downstream is made from the
                                        // real service state, not this optimistic value, so a
                                        // second request now could ask for the same direction
                                        // twice instead of reversing it. The knob simply springs
                                        // back to `effectiveRunning`'s position (see the
                                        // LaunchedEffect(effectiveRunning, ...) above) when this
                                        // branch is skipped.
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        optimisticRunning = wantsRunning
                                        onAction(MainAction.ToggleService)
                                    }
                                }
                            )
                            .pointerInput(maxOffsetPx, effectiveRunning, isRtl) {
                                detectTapGestures { position ->
                                    val physicalTravel = if (isRtl) maxOffsetPx - offsetX.value else offsetX.value
                                    val knobLeft = knobPaddingPx + physicalTravel
                                    val knobRight = knobLeft + knobSizePx
                                    val onKnob = position.x in knobLeft..knobRight
                                    if (!effectiveRunning || onKnob) {
                                        requestToggle()
                                    } else if (latestIsRunning) {
                                        // Ping is a real, network-hitting action -- only ever run
                                        // it against a core the service has actually confirmed is
                                        // up. `effectiveRunning` alone isn't enough here: during
                                        // the optimistic Connecting window (or a not-yet-confirmed
                                        // Disconnect) it can be true/false ahead of reality, and a
                                        // ping fired against a core that isn't really connected
                                        // yet would just misreport as a failure.
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        startPingTest()
                                    }
                                    // else: effectiveRunning is true but the core hasn't actually
                                    // confirmed yet (isConnecting) -- ignore the tap rather than
                                    // testing a connection that isn't really there.
                                }
                            }
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                // Reserve exactly the knob's own footprint (its size plus the
                                // margin it rests at), plus a small breathing gap. Not a
                                // hand-picked number per breakpoint: those two values used to
                                // drift apart on narrow screens, and the knob would sit on top
                                // of the chevron/text at rest.
                                horizontal = knobSize + knobPadding + 6.dp
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Chevron(
                            text = if (isRtl) "》" else "《",
                            visible = effectiveRunning && !dragging && !isPinging,
                            toRight = isRtl,
                            color = inkFaint
                        )

                        // In compact/landscape mode everything -- the connected status, download,
                        // upload and IP -- renders right here in the knob's own row, so the whole
                        // pill is a single visual line. The knob still rests in the padded margins
                        // reserved on each side (see the horizontal padding above), so it never
                        // overlaps this content even though it slides across the same row.
                        if (!compact) {
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CrossfadeText(
                                    state = PillTextState(line1State, line1Text, line1Color),
                                    fontSize = if (isNarrow) 13.sp else 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    // line1Text embeds the "00:42" elapsed timer while
                                    // connected -- tabular digits keep "متصل"/"Connected"
                                    // anchored instead of nudging every second.
                                    tabularNums = true
                                )
                                CrossfadeText(
                                    state = PillTextState(line2Text, line2Text, inkFaint),
                                    fontSize = if (isNarrow) 10.sp else 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else {
                            // Same crossfade treatment as portrait's status/ip text:
                            // switching between the connected stats row and the idle
                            // caption animates in place instead of popping instantly.
                            AnimatedContent(
                                targetState = effectiveRunning,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                transitionSpec = {
                                    val spec = tween<Float>(
                                        durationMillis = PILL_TEXT_TRANSITION_MS,
                                        easing = FastOutSlowInEasing
                                    )
                                    fadeIn(animationSpec = spec)
                                        .togetherWith(fadeOut(animationSpec = spec))
                                },
                                label = "compactPillContent"
                            ) { running ->
                                if (running) {
                                    val compactStatFontSize = if (isVeryNarrow) 9.sp else 10.sp
                                    val compactIpFontSize = if (isVeryNarrow) 8.5.sp else 9.5.sp
                                    // line2Text already carries every caption portrait shows on
                                    // its second line -- warm-up, "no response", the tap-to-test
                                    // hint, and (most importantly) the active Auto/SMART member
                                    // label. Compact used to drop all of that on the floor while
                                    // connected; showing it as this item's caption keeps landscape
                                    // at full feature parity with portrait instead of being a
                                    // reduced view.
                                    val hasCaption = line2Text.isNotBlank()
                                    // Below a certain width even four slim columns start fighting
                                    // each other for space. Folding download+upload into one
                                    // column (rather than dropping either) keeps both numbers
                                    // visible -- just presented more densely -- on the narrowest
                                    // windows this pill supports (small foldables, split-screen).
                                    val mergeTraffic = isVeryNarrow
                                    Row(
                                        modifier = Modifier.fillMaxHeight(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        StatItem(
                                            arrow = "",
                                            arrowColor = Color.Transparent,
                                            value = line1Text,
                                            label = line2Text,
                                            ink = line1Color,
                                            inkFaint = inkFaint,
                                            valueFontSize = compactStatFontSize,
                                            labelFontSize = if (isVeryNarrow) 8.sp else 8.5.sp,
                                            modifier = Modifier.weight(if (mergeTraffic) 1.4f else 1.25f),
                                            showLabel = hasCaption,
                                            animateText = true,
                                            valueAnimationKey = line1State,
                                            // Same "Connected · 00:42" text can render here in
                                            // compact mode -- keep its fixed label from creeping.
                                            tabularNums = true
                                        )
                                        VerticalDivider(color = hairline)
                                        if (mergeTraffic) {
                                            val mergedTrafficValue =
                                                "↓${totalDownloadBytes.toTrafficString()} ↑${totalUploadBytes.toTrafficString()}"
                                            StatItem(
                                                arrow = "",
                                                arrowColor = Color.Transparent,
                                                value = mergedTrafficValue,
                                                // Below isVeryNarrow, download and upload share a
                                                // single StatItem/line ("↓12KB ↑3KB") instead of two
                                                // separate ones, which otherwise loses each arrow's
                                                // own color (both fall back to plain `ink`). Building
                                                // this as an AnnotatedString keeps the down/up arrows
                                                // individually colored even in the merged layout.
                                                valueAnnotated = buildAnnotatedString {
                                                    withStyle(SpanStyle(color = ArrowDownColor)) { append("↓") }
                                                    withStyle(SpanStyle(color = ink)) {
                                                        append(totalDownloadBytes.toTrafficString())
                                                    }
                                                    append(" ")
                                                    withStyle(SpanStyle(color = ArrowUpColor)) { append("↑") }
                                                    withStyle(SpanStyle(color = ink)) {
                                                        append(totalUploadBytes.toTrafficString())
                                                    }
                                                },
                                                label = "",
                                                ink = ink,
                                                inkFaint = inkFaint,
                                                valueFontSize = compactStatFontSize,
                                                modifier = Modifier.weight(1.1f),
                                                showLabel = false
                                            )
                                        } else {
                                            StatItem(
                                                arrow = "↓",
                                                arrowColor = ArrowDownColor,
                                                value = totalDownloadBytes.toTrafficString(),
                                                label = "",
                                                ink = ink,
                                                inkFaint = inkFaint,
                                                valueFontSize = compactStatFontSize,
                                                modifier = Modifier.weight(0.75f),
                                                showLabel = false
                                            )
                                            VerticalDivider(color = hairline)
                                            StatItem(
                                                arrow = "↑",
                                                arrowColor = ArrowUpColor,
                                                value = totalUploadBytes.toTrafficString(),
                                                label = "",
                                                ink = ink,
                                                inkFaint = inkFaint,
                                                valueFontSize = compactStatFontSize,
                                                modifier = Modifier.weight(0.75f),
                                                showLabel = false
                                            )
                                        }
                                        VerticalDivider(color = hairline)
                                        StatItem(
                                            arrow = "",
                                            arrowColor = Color.Transparent,
                                            value = when {
                                                isCheckingIp -> if (isNarrow) {
                                                    stringResource(R.string.connection_pill_checking_ip_short)
                                                } else {
                                                    stringResource(R.string.connection_pill_checking_ip)
                                                }
                                                exitIp.isNotBlank() && ipInfo.countryCode != null ->
                                                    "${ipInfo.flag} ${ipInfo.countryCode}  ${ipInfo.ip}"
                                                exitIp.isNotBlank() -> ipInfo.ip
                                                else -> stringResource(R.string.connection_pill_check_ip)
                                            },
                                            label = "",
                                            ink = ink,
                                            inkFaint = inkFaint,
                                            modifier = Modifier
                                                .weight(if (mergeTraffic) 1.2f else 1.35f)
                                                .clickable(
                                                    enabled = onCheckIp != null && !isCheckingIp,
                                                    onClick = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        onCheckIp?.invoke()
                                                    }
                                                ),
                                            isChecking = isCheckingIp,
                                            showLabel = false,
                                            valueFontSize = compactIpFontSize,
                                            animateText = true
                                        )
                                    }
                                } else {
                                    // line2Text is "" while a batch test is running (isTesting),
                                    // since portrait shows that progress on line1 instead -- but
                                    // compact only has this one line, so without this fallback
                                    // the batch-test progress simply disappeared in landscape.
                                    val compactIdleText = when {
                                        isTesting && !isPinging && !isWarmingUp -> displayText
                                        // line2Text is intentionally blank for Disconnecting (see
                                        // above) since portrait shows it on line 1 instead -- same
                                        // reasoning as the isTesting case just above.
                                        isDisconnecting -> line1Text
                                        else -> line2Text
                                    }
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CrossfadeText(
                                            state = PillTextState(compactIdleText, compactIdleText, inkFaint),
                                            fontSize = if (isNarrow) 10.sp else 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }

                        Chevron(
                            text = if (isRtl) "《" else "》",
                            visible = !effectiveRunning && !dragging && !isPinging,
                            toRight = !isRtl,
                            color = inkFaint
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(AbsoluteAlignment.CenterLeft)
                            .absoluteOffset {
                                val physicalTravel = if (isRtl) maxOffsetPx - offsetX.value else offsetX.value
                                IntOffset((knobPaddingPx + physicalTravel).roundToInt(), 0)
                            }
                            .size(knobSize)
                            .shadow(
                                elevation = 10.dp,
                                shape = CircleShape,
                                ambientColor = Color.Transparent,
                                spotColor = if (effectiveRunning) ConnectedColor.copy(alpha = 0.55f)
                                else Color(0xFF14141E).copy(alpha = 0.35f)
                            )
                            .clip(CircleShape)
                            .background(knobColor),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPinging) {
                            PingSpinner()
                        } else {
                            val glyphSize by animateFloatAsState(
                                targetValue = if (effectiveRunning) 20f else 9f,
                                animationSpec = tween(durationMillis = 300),
                                label = "knobGlyphSize"
                            )
                            val glyphRadius by animateFloatAsState(
                                targetValue = if (effectiveRunning) 6f else 4.5f,
                                animationSpec = tween(durationMillis = 300),
                                label = "knobGlyphRadius"
                            )
                            Canvas(modifier = Modifier.size(20.dp)) {
                                val side = glyphSize.dp.toPx()
                                val r = glyphRadius.dp.toPx()
                                drawRoundRect(
                                    color = Color.White,
                                    topLeft = Offset(
                                        (size.width - side) / 2f,
                                        (size.height - side) / 2f
                                    ),
                                    size = Size(side, side),
                                    cornerRadius = CornerRadius(r, r)
                                )
                            }
                        }
                    }
                }

                if (!compact) {
                    AnimatedVisibility(
                        visible = effectiveRunning,
                        enter = expandVertically(
                            animationSpec = tween(durationMillis = 380, easing = CubicBezierEasing(0.32f, 0.9f, 0.35f, 1f))
                        ) + fadeIn(tween(durationMillis = 300, delayMillis = 80)),
                        exit = shrinkVertically(
                            animationSpec = tween(durationMillis = 300)
                        ) + fadeOut(tween(durationMillis = 250, delayMillis = 0))
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 18.dp)
                                    .height(1.dp)
                                    .background(hairline)
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val statValueFontSize = if (isNarrow) 11.sp else 12.5.sp
                                StatItem(
                                    arrow = "↓",
                                    arrowColor = ArrowDownColor,
                                    value = totalDownloadBytes.toTrafficString(),
                                    label = stringResource(R.string.connection_pill_stat_download),
                                    ink = ink,
                                    inkFaint = inkFaint,
                                    valueFontSize = statValueFontSize,
                                    modifier = Modifier.weight(0.9f)
                                )
                                VerticalDivider(color = hairline)
                                StatItem(
                                    arrow = "↑",
                                    arrowColor = ArrowUpColor,
                                    value = totalUploadBytes.toTrafficString(),
                                    label = stringResource(R.string.connection_pill_stat_upload),
                                    ink = ink,
                                    inkFaint = inkFaint,
                                    valueFontSize = statValueFontSize,
                                    modifier = Modifier.weight(0.9f)
                                )
                                VerticalDivider(color = hairline)
                                StatItem(
                                    arrow = "",
                                    arrowColor = Color.Transparent,
                                    value = when {
                                        isCheckingIp -> stringResource(R.string.connection_pill_checking_ip)
                                        exitIp.isNotBlank() -> ipInfo.ip
                                        else -> stringResource(R.string.connection_pill_check_ip)
                                    },
                                    label = when {
                                        isCheckingIp -> stringResource(R.string.connection_pill_ip_address_label)
                                        exitIp.isNotBlank() && ipInfo.countryCode != null ->
                                            "${ipInfo.flag} ${ipInfo.countryCode}"
                                        exitIp.isNotBlank() -> ""
                                        else -> stringResource(R.string.connection_pill_tap_to_check)
                                    },
                                    ink = ink,
                                    inkFaint = inkFaint,
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .clickable(
                                            enabled = onCheckIp != null && !isCheckingIp && effectiveRunning,
                                            onClick = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                onCheckIp?.invoke()
                                            }
                                        ),
                                    isChecking = isCheckingIp,
                                    valueFontSize = if (exitIp.isNotBlank() && !isCheckingIp) {
                                        if (isNarrow) 10.sp else 11.sp
                                    } else statValueFontSize,
                                    valueLetterSpacing = if (exitIp.isNotBlank() && !isCheckingIp) (-0.2).sp else 0.sp,
                                    animateText = true
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Chevron(
    text: String,
    visible: Boolean,
    toRight: Boolean,
    color: Color
) {
    Box(
        modifier = Modifier.width(18.dp),
        contentAlignment = Alignment.Center
    ) {
        // The infinite nudge animation now lives inside this `if (visible)` branch (it
        // used to run unconditionally above it), so the two Chevron instances -- one for
        // "connected", one for "disconnected" -- only spend a frame callback while their
        // arrow is actually on screen, instead of both animating forever in the
        // background regardless of which one (if either) is currently shown.
        if (visible) {
            val infinite = rememberInfiniteTransition(label = "chevronNudge")
            val nudge by infinite.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1800, easing = LinearEasing)
                ),
                label = "chevNudge"
            )
            // These glyphs (《 / 》) have the Unicode Bidi_Mirrored property. Inside an RTL
            // layout the system automatically flips them a second time on top of the manual
            // swap the caller already did (based on isRtl), so the net result is the arrow
            // pointing the wrong way. Pinning this Text to Ltr stops that second, automatic
            // mirroring, so the caller's manual choice is what actually renders.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = color.copy(alpha = 0.5f),
                    maxLines = 1,
                    modifier = Modifier.graphicsLayer {
                        val amount = (if (toRight) 3f else -3f) * kotlin.math.sin(nudge * 2f * Math.PI.toFloat())
                        translationX = amount * density
                    }
                )
            }
        }
    }
}

@Composable
private fun PingSpinner() {
    val infinite = rememberInfiniteTransition(label = "spin")
    val spin by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 800, easing = LinearEasing)
        ),
        label = "spinProgress"
    )
    Canvas(
        modifier = Modifier
            .size(20.dp)
            .graphicsLayer { rotationZ = spin }
    ) {
        val stroke = 2.5.dp.toPx()
        drawCircle(
            color = Color.White.copy(alpha = 0.9f),
            radius = (size.minDimension - stroke) / 2f,
            style = Stroke(width = stroke)
        )
        drawArc(
            color = ConnectedColor,
            startAngle = -90f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun VerticalDivider(color: Color) {
    Box(
        modifier = Modifier
            .width(1.dp)
            .padding(vertical = 12.dp)
            .fillMaxHeight()
            .background(color)
    )
}

@Composable
private fun StatItem(
    arrow: String,
    arrowColor: Color,
    value: String,
    label: String,
    ink: Color,
    inkFaint: Color,
    modifier: Modifier = Modifier,
    isChecking: Boolean = false,
    valueFontSize: TextUnit = 12.5.sp,
    valueLetterSpacing: TextUnit = 0.sp,
    labelFontSize: TextUnit = 9.5.sp,
    // Same purpose as CrossfadeText's own `tabularNums`: only needed when [value] embeds
    // a ticking value (e.g. this item is reused to show line1Text's "Connected · 00:42"
    // in compact mode) so the fixed label text doesn't creep as the digits change width.
    tabularNums: Boolean = false,
    // Pre-styled value text, e.g. the merged "↓12KB ↑3KB" stat on the narrowest screens,
    // where the download/upload arrows need their own distinct colors (ArrowDownColor /
    // ArrowUpColor) instead of collapsing to a single `ink` color the way a plain String
    // value would. Takes precedence over [value] when present; [value] is still required
    // as the accessibility/semantics fallback text.
    valueAnnotated: AnnotatedString? = null,
    // Off by default: Download/Upload values tick very frequently, and a crossfade on every
    // byte-count update would be distracting and unnecessary. Only pass true for stats whose
    // text changes in discrete, meaningful steps (e.g. the "Check IP" state).
    animateText: Boolean = false,
    // What CrossfadeText treats as the *kind* of value being shown, independent of the live
    // text -- e.g. line1State's CONNECTED, which stays constant across every per-second timer
    // tick. Defaults to `value` itself, which is correct for text that only ever changes on
    // meaningful transitions (like the exit IP), but MUST be overridden with something stable
    // for text that updates every second (like "Connected · 00:42") -- otherwise the key
    // changes every second right along with it, and CrossfadeText replays its fade/size
    // transition every second instead of just updating the text in place.
    valueAnimationKey: Any? = null,
    // False collapses this item to a single text line (value only, no caption underneath) --
    // used in compact/landscape mode where the whole pill is meant to read as one line.
    showLabel: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (arrow.isNotEmpty()) {
                Text(
                    text = arrow,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = arrowColor
                )
            }
            if (isChecking) {
                Box(
                    modifier = Modifier.size(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val infinite = rememberInfiniteTransition(label = "ipSpin")
                    val spin by infinite.animateFloat(
                        initialValue = 0f,
                        targetValue = 360f,
                        animationSpec = infiniteRepeatable(
                            animation = tween(durationMillis = 700, easing = LinearEasing)
                        ),
                        label = "ipSpinProgress"
                    )
                    Canvas(
                        modifier = Modifier
                            .size(12.dp)
                            .graphicsLayer { rotationZ = spin }
                    ) {
                        val stroke = 2.dp.toPx()
                        val trackColor = if (ink.luminance() > 0.5f) Color(0xFF1C1D21).copy(alpha = 0.18f) else Color.White.copy(alpha = 0.18f)
                        val arcColor = if (ink.luminance() > 0.5f) Color(0xFF5A5C66) else Color(0xFFB9BCC6)
                        drawCircle(
                            color = trackColor,
                            radius = (size.minDimension - stroke) / 2f,
                            style = Stroke(width = stroke)
                        )
                        drawArc(
                            color = arcColor,
                            startAngle = -90f,
                            sweepAngle = 180f,
                            useCenter = false,
                            topLeft = Offset(stroke / 2f, stroke / 2f),
                            size = Size(size.width - stroke, size.height - stroke),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                }
            }
            if (valueAnnotated != null) {
                Text(
                    text = valueAnnotated,
                    fontSize = valueFontSize,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = valueLetterSpacing,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else if (animateText) {
                CrossfadeText(
                    state = PillTextState(valueAnimationKey ?: value, value, ink),
                    fontSize = valueFontSize,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = valueLetterSpacing,
                    maxLines = 1,
                    tabularNums = tabularNums
                )
            } else {
                Text(
                    text = value,
                    fontSize = valueFontSize,
                    fontWeight = FontWeight.Bold,
                    color = ink,
                    letterSpacing = valueLetterSpacing,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (showLabel) {
            if (animateText) {
                CrossfadeText(
                    state = PillTextState(label, label, if (label.isNotEmpty()) inkFaint else Color.Transparent),
                    fontSize = labelFontSize,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
            } else {
                Text(
                    text = label,
                    fontSize = labelFontSize,
                    fontWeight = FontWeight.SemiBold,
                    color = if (label.isNotEmpty()) inkFaint else Color.Transparent,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}