package com.v2ray.ang.ui.xray

import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.main.MainAction
import com.v2ray.ang.ui.main.PREF_AUTO_TEST_AFTER_CONNECT
import com.v2ray.ang.ui.main.PREF_CONNECTED_SINCE_MILLIS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

internal enum class HeroPingOutcome { NONE, SUCCESS, FAILED }

private const val PING_WARMUP_MS = 1400L
private const val PING_MAX_ATTEMPTS = 3
// Generous: native measureDelay tries a primary then a fallback URL and can take
// several seconds on a slow tunnel. A short timeout superseded the request before
// its result arrived, so the ping looked broken while connected. Overlapping
// retries are coalesced in CoreServiceManager, so waiting longer is cheap.
private const val PING_ATTEMPT_TIMEOUT_MS = 6000L
private const val PING_RETRY_BACKOFF_MS = 700L
private const val RESULT_DISPLAY_MS = 3600L
private const val OPTIMISTIC_TIMEOUT_MS = 8000L

/** Auto connects slower (member sweep, live-config injection), so its pending window is longer. */
private const val OPTIMISTIC_TIMEOUT_AUTO_MS = 20000L

private fun selectedIsAuto(): Boolean = runCatching {
    MmkvManager.getSelectServer()
        ?.let(MmkvManager::decodeServerConfig)
        ?.let(com.v2ray.ang.core.auto.runtime.AutoGroupManager::isAutoManaged) == true
}.getOrDefault(false)
private const val CONNECT_FAILED_MS = 15000L

/**
 * Tunnel check after a fresh connect. Ping and the traffic counters are raced: the first one that
 * proves the tunnel ends the check, so a healthy connection is announced in ~1 s instead of 3-5 s.
 */
private const val VERIFY_START_DELAY_MS = 400L

/** Ping + traffic attempts before a connect is declared dead (worst case about 6-10 s, was ~25 s). */
private const val VERIFY_ATTEMPTS = 3
private const val VERIFY_PING_TIMEOUT_MS = 1800L
private const val VERIFY_RETRY_BACKOFF_MS = 300L

/** After a FAILED ping, how long to keep watching the counters (the service reports every ~1 s). */
private const val VERIFY_TRAFFIC_GRACE_MS = 1500L
private const val VERIFY_TRAFFIC_POLL_MS = 100L

/** Traffic proved the tunnel first: wait this long at most for the ping so the latency can still be shown. */
private const val VERIFY_LATENCY_GRACE_MS = 800L

// Digits may be ASCII, Persian (U+06F0..) or Arabic-Indic (U+0660..); a decimal
// part ("42.5 ms") is dropped so the integer part is reported, not the fraction.
private val LatencyRegex = Regex(
    """([\d\u06F0-\u06F9\u0660-\u0669]+)(?:[.,][\d\u06F0-\u06F9\u0660-\u0669]+)?\s*ms""",
    RegexOption.IGNORE_CASE
)

/** "Success · 42ms" / "42 ms" -> "42"; null when there is no number. */
// The status sentence is formatted with the app locale, so its digits may be Persian.
private fun latencyFrom(text: String): String? = LatencyRegex.find(text)?.groupValues?.getOrNull(1)
    ?.map { Character.digit(it, 10) }?.joinToString("")

/** 1:05:09 -> "01:05:09", 27:14 -> "27:14". */
internal fun heroElapsed(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) "%02d:%02d:%02d".format(Locale.US, h, m, s) else "%02d:%02d".format(Locale.US, m, s)
}

/**
 * Everything the old connect pill kept in local composable state, owned ONCE per screen:
 * the optimistic connect/disconnect request, the ping test (with its retries), and the
 * connected-since timer. The hero card is drawn once per pager page, so keeping this here
 * means swiping groups never restarts a timer or fires a second auto-ping.
 *
 * Behavior is the same as MainConnectPill: the optimistic value is dropped when the real state
 * catches up or after 8 s; a second toggle is ignored while one is pending; ping only ever runs
 * against a core the service has confirmed; the timer survives restarts through
 * [PREF_CONNECTED_SINCE_MILLIS].
 *
 * Fields the card reads at 1 Hz ([elapsedSeconds]) are read only inside the card, so the
 * rest of the screen does not recompose on every tick.
 */
@Stable
internal class XrayHeroState(
    private val scope: CoroutineScope,
    private val haptic: HapticFeedback,
    private val runningState: State<Boolean>,
    private val canConnectState: State<Boolean>,
    private val pingResultRequestIdState: State<Long>,
    private val pingResultTextState: State<String>,
    private val onActionState: State<(MainAction) -> Unit>,
    private val autoTestRequestIdState: State<Long>,
    private val downloadBytesState: State<Long>,
    private val uploadBytesState: State<Long>,
    private val onPendingPingChanged: (Long?) -> Unit = {},
    initialHandledVerifyId: Long? = null,
    private val onHandledVerifyIdChanged: (Long) -> Unit = {},
    initialOptimisticRunning: Boolean? = null,
    private val onOptimisticRunningChanged: (Boolean?) -> Unit = {},
    initialConnectFailed: Boolean = false,
    private val onConnectFailedChanged: (Boolean) -> Unit = {},
    initialLastPingMs: String? = null,
    private val onLastPingChanged: (String?) -> Unit = {},
    initialPingOutcome: HeroPingOutcome = HeroPingOutcome.NONE,
    private val onPingOutcomeChanged: (HeroPingOutcome) -> Unit = {},
    initialAcceptedPingLatencyMs: String? = null,
    private val onAcceptedPingLatencyChanged: (String?) -> Unit = {},
) {
    /** What the user asked for, shown ahead of the real service state. Null = nothing pending. */
    private val optimisticRunningState = mutableStateOf(initialOptimisticRunning)
    var optimisticRunning: Boolean?
        get() = optimisticRunningState.value
        set(value) { optimisticRunningState.value = value; onOptimisticRunningChanged(value) }
    var isPinging by mutableStateOf(false)
    var isWarmingUp by mutableStateOf(false)
    private val pingOutcomeState = mutableStateOf(initialPingOutcome)
    var pingOutcome: HeroPingOutcome
        get() = pingOutcomeState.value
        set(value) { pingOutcomeState.value = value; onPingOutcomeChanged(value) }

    /** Latency of the ping that just finished; cleared with the result banner after a few seconds. */
    private val acceptedPingLatencyState = mutableStateOf(initialAcceptedPingLatencyMs)
    var acceptedPingLatencyMs: String?
        get() = acceptedPingLatencyState.value
        set(value) { acceptedPingLatencyState.value = value; onAcceptedPingLatencyChanged(value) }

    /** Last successful ping this session; stays until disconnect (the hero's latency for non-Auto servers). */
    private val lastPingState = mutableStateOf(initialLastPingMs)
    var lastPingMs: String?
        get() = lastPingState.value
        set(value) { lastPingState.value = value; onLastPingChanged(value) }
    var elapsedSeconds by mutableLongStateOf(0L)

    /**
     * False while the app is not visible (user opened another app). Pings and the UI-side traffic
     * counters are unreliable then, so nothing may judge or tear down the connection in that state.
     */
    var appForeground by mutableStateOf(true)

    /** A connect request was never confirmed (dropped after the timeout (8 s, 20 s for Auto)). Cleared by retry, a late connect, a config change or 15 s. */
    private val connectFailedState = mutableStateOf(initialConnectFailed)
    var connectFailed: Boolean
        get() = connectFailedState.value
        set(value) { connectFailedState.value = value; onConnectFailedChanged(value) }

    /**
     * Id of the connect whose tunnel check already finished. A fresh connect bumps the view model's
     * autoTestRequestId in the same state update that sets isRunning, so [isVerifying] is true on the
     * very first frame the core is up (no flash of "Connected"). Restored sessions start equal = no check.
     */
    private var handledVerifyId by mutableLongStateOf(initialHandledVerifyId ?: autoTestRequestIdState.value)

    private var pingJob: Job? = null
    private var seenGuidInit = false
    private var seenGuid: String? = null

    /** Called by the cards with the selected config; a real change clears [connectFailed]. Idempotent. */
    fun noteSelectedGuid(guid: String?) {
        if (seenGuidInit && seenGuid != guid) connectFailed = false
        seenGuid = guid
        seenGuidInit = true
    }

    private var seenSwitchMs: Long? = null

    /** Auto moved to another server: the old server's ping result no longer applies. */
    fun noteAutoSwitch(switchMs: Long) {
        if (seenSwitchMs != null && seenSwitchMs != switchMs) lastPingMs = null
        seenSwitchMs = switchMs
    }

    /** The VPN permission dialog was declined: drop the pending connect without a "failed" state. */
    fun onPermissionDenied() {
        if (optimisticRunning == true) optimisticRunning = null
        connectFailed = false
    }

    /** Marks the dropped connect request as failed and tells the user with a haptic tick. */
    fun markConnectFailed() {
        connectFailed = true
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    /** Real state from the service. */
    val isRunning: Boolean get() = runningState.value
    val canConnect: Boolean get() = canConnectState.value
    val effectiveRunning: Boolean get() = optimisticRunning ?: isRunning

    /** The core is up but the tunnel has not been proven yet (ping + real download/upload traffic). */
    val isVerifying: Boolean get() = effectiveRunning && isRunning && autoTestRequestIdState.value != handledVerifyId

    /** Optimistically running but the core has not confirmed yet, or confirmed but the tunnel is still being verified. */
    val isConnecting: Boolean get() = effectiveRunning && (!isRunning || isVerifying)

    /** Stop requested, but the core is still up. */
    val isDisconnecting: Boolean get() = !effectiveRunning && isRunning

    private fun act(action: MainAction) {
        onActionState.value.invoke(action)
    }

    /** Connect / disconnect request (orb tap, tap on the idle track). */
    fun requestToggle() {
        val wantsRunning = !effectiveRunning
        if (wantsRunning && !canConnect) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            act(MainAction.ToggleService) // the Activity tells the user to pick a config first
            return
        }
        // A previous toggle is still waiting for the real state: the Activity decides start-vs-stop
        // from the REAL state, so a second request now would repeat the same direction.
        if (optimisticRunning != null && optimisticRunning != isRunning) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        connectFailed = false
        optimisticRunning = wantsRunning
        act(MainAction.ToggleService)
    }

    /**
     * Cancel while Connecting: drop the optimistic state at once (back to
     * not-connected) and tell the Activity to stop the service / abandon a pending
     * start. A plain ToggleService cannot do this: the Activity decides start-vs-stop
     * from the real state, which is still "not running" during the optimistic window,
     * so toggling would start the service a second time instead of cancelling.
     * If the core confirms running just after the cancel, the stop request still
     * lands and the UI follows the real state back to not-connected.
     */
    fun cancelConnecting() {
        if (!isConnecting) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        connectFailed = false
        // End the tunnel-verification window so it cannot later "fail" this connect
        // and toggle the service back on.
        markVerifyHandled(autoTestRequestIdState.value)
        pingJob?.cancel()
        isPinging = false
        optimisticRunning = false
        act(MainAction.CancelConnecting)
    }

    /** The slide ended with the orb on the connected ([wantsRunning] = true) or idle side. */
    fun onSlideEnd(wantsRunning: Boolean) {
        if (wantsRunning && !canConnect) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            act(MainAction.ToggleService)
        } else if (wantsRunning != effectiveRunning &&
            (optimisticRunning == null || optimisticRunning == isRunning)
        ) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            optimisticRunning = wantsRunning
            act(MainAction.ToggleService)
        }
    }

    /**
     * Tap on the status text: idle -> connect; connected -> ping test. Ping is a real network action,
     * so it only runs against a core the service has confirmed (not during the optimistic window).
     */
    fun onStatusTap() {
        // Connecting is the Connect button's job only; the status text never starts the VPN.
        if (effectiveRunning && isRunning && !isVerifying) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            runPingAttempts(0L)
        }
    }

    fun runPingAttempts(warmupMs: Long) {
        if (pingJob?.isActive == true) return
        pingJob = scope.launch { runPingSequence(warmupMs, resumeRequestId = null) }
    }

    /** Reattaches the UI poller to the same ViewModel request after Activity recreation. */
    fun resumePendingPing(requestId: Long) {
        if (pingJob?.isActive == true) return
        pingJob = scope.launch { runPingSequence(0L, resumeRequestId = requestId) }
    }

    private suspend fun runPingSequence(warmupMs: Long, resumeRequestId: Long?) {
        isPinging = true
        pingOutcome = HeroPingOutcome.NONE
        acceptedPingLatencyMs = null
        if (warmupMs > 0) {
            isWarmingUp = true
            delay(warmupMs.milliseconds)
            isWarmingUp = false
        }
        repeat(PING_MAX_ATTEMPTS) { attempt ->
            // On recreation, observe the existing request instead of issuing a duplicate ping.
            val requestId = if (attempt == 0 && resumeRequestId != null) resumeRequestId else System.nanoTime()
            onPendingPingChanged(requestId)
            if (!(attempt == 0 && resumeRequestId != null)) {
                act(MainAction.TestCurrentServer(requestId))
            }
            var waitedMs = 0L
            var matched = false
            while (waitedMs < PING_ATTEMPT_TIMEOUT_MS) {
                if (pingResultRequestIdState.value == requestId) {
                    matched = true
                    break
                }
                delay(50.milliseconds)
                waitedMs += 50L
            }
            if (matched) {
                val ms = latencyFrom(pingResultTextState.value)
                acceptedPingLatencyMs = ms
                lastPingMs = ms ?: "" // "" = the last ping failed
                pingOutcome = if (ms != null) HeroPingOutcome.SUCCESS else HeroPingOutcome.FAILED
                isPinging = false
                onPendingPingChanged(null)
                return
            }
            if (attempt < PING_MAX_ATTEMPTS - 1) {
                delay((PING_RETRY_BACKOFF_MS + attempt * 500L).milliseconds)
            }
        }
        acceptedPingLatencyMs = null
        lastPingMs = ""
        pingOutcome = HeroPingOutcome.FAILED
        isPinging = false
        onPendingPingChanged(null)
    }

    /** Waits until the app is visible again. False if the core went away meanwhile. */
    private suspend fun awaitForeground(): Boolean {
        var waited = false
        while (isRunning && !appForeground) {
            waited = true
            delay(500L.milliseconds)
        }
        if (!isRunning) return false
        // Give the network a moment to settle after the app comes back to the front.
        if (waited) delay(PING_WARMUP_MS.milliseconds)
        return isRunning
    }

    private fun trafficFlowing(): Boolean = downloadBytesState.value > 0L && uploadBytesState.value > 0L

    /** One ping attempt with a fresh id; null on a failed result or on timeout. */
    private suspend fun pingOnce(timeoutMs: Long): String? {
        val requestId = System.nanoTime()
        act(MainAction.TestCurrentServer(requestId))
        var waitedMs = 0L
        while (waitedMs < timeoutMs) {
            delay(50.milliseconds)
            waitedMs += 50L
            if (pingResultRequestIdState.value == requestId) return latencyFrom(pingResultTextState.value)
        }
        return null
    }

    private class TunnelProof(val ms: String?, val traffic: Boolean) {
        val ok: Boolean get() = ms != null || traffic
    }

    /**
     * One attempt: a ping raced against the traffic counters. Returns the moment either proves the tunnel.
     * Null = inconclusive (app went to the background or the core went away); the caller redoes it.
     */
    private suspend fun probeOnce(): TunnelProof? = coroutineScope {
        var pingDone = false
        var pingMs: String? = null
        val ping = launch {
            pingMs = pingOnce(VERIFY_PING_TIMEOUT_MS)
            pingDone = true
        }
        var graceMs = 0L
        var result: TunnelProof? = null
        while (result == null && isRunning && appForeground) {
            val ms = pingMs
            when {
                // The ping came back through the core: proven, no need to wait for the counters.
                pingDone && ms != null -> result = TunnelProof(ms, trafficFlowing())
                // Real traffic: proven. Give the ping a moment so the hero can still show a latency.
                trafficFlowing() -> {
                    withTimeoutOrNull(VERIFY_LATENCY_GRACE_MS.milliseconds) { ping.join() }
                    result = TunnelProof(pingMs, true)
                }
                // Ping failed and the counters are still 0: give them one report cycle, then give up on this attempt.
                pingDone && graceMs >= VERIFY_TRAFFIC_GRACE_MS -> result = TunnelProof(null, false)
                else -> {
                    if (pingDone) graceMs += VERIFY_TRAFFIC_POLL_MS
                    delay(VERIFY_TRAFFIC_POLL_MS.milliseconds)
                }
            }
        }
        ping.cancel()
        result
    }

    /**
     * Runs after a fresh connect while the card still shows "Connecting". The tunnel counts as working as soon
     * as EITHER the ping answered OR download and upload bytes are both above 0 (whichever comes first).
     * Otherwise, after [VERIFY_ATTEMPTS] attempts, the dead tunnel is stopped and the card shows the failed state.
     * [showResult]: show the "Success · 42ms" banner afterwards (the old auto-test setting).
     */
    suspend fun verifyTunnel(showResult: Boolean) {
        try {
            delay(VERIFY_START_DELAY_MS.milliseconds)
            var proof: TunnelProof? = null
            var attempt = 0
            while (attempt < VERIFY_ATTEMPTS) {
                // Pings time out and counters are missed in the background, so such a check proves nothing.
                // Defer it (the card keeps saying "Connecting") until the app is visible again.
                if (!awaitForeground()) return
                val p = probeOnce()
                if (!isRunning) return // the core went away meanwhile; the stop handling owns the UI now
                if (p == null) continue // backgrounded mid-check: inconclusive, redo without using up an attempt
                if (p.ok) {
                    proof = p
                    break
                }
                attempt++
                if (attempt < VERIFY_ATTEMPTS) delay(VERIFY_RETRY_BACKOFF_MS.milliseconds)
            }
            if (proof != null) {
                proof.ms?.let { lastPingMs = it }
                if (showResult && proof.ms != null) {
                    acceptedPingLatencyMs = proof.ms
                    pingOutcome = HeroPingOutcome.SUCCESS
                }
            } else {
                // Mark the check as done first so the card goes Connecting -> Disconnecting -> Failed, never via Connected.
                failVerifiedConnect()
            }
        } finally {
            // Activity recreation cancels this composition coroutine. Keep the saved request id
            // unhandled so the replacement state can resume verification instead of losing it.
            if (currentCoroutineContext().isActive) {
                markVerifyHandled(autoTestRequestIdState.value)
            }
        }
    }

    private fun markVerifyHandled(id: Long) {
        handledVerifyId = id
        onHandledVerifyIdChanged(id)
    }

    /** The core is up but carries no traffic: show it as disconnecting, stop it, and land on the failed look. */
    private fun failVerifiedConnect() {
        optimisticRunning = false
        markConnectFailed()
        act(MainAction.ToggleService) // the Activity decides from the REAL state: running -> stop
    }

    /** Called when the core stops: drop everything that only makes sense while connected. */
    fun resetWhenStopped() {
        pingJob?.cancel()
        onPendingPingChanged(null)
        isPinging = false
        isWarmingUp = false
        pingOutcome = HeroPingOutcome.NONE
        acceptedPingLatencyMs = null
        lastPingMs = null
    }
}

/**
 * Creates the screen's [XrayHeroState] and runs its effects (the same ones MainConnectPill had).
 * Call once, from [XrayScreen]; pass the result to every [XrayHeroCard].
 */
@Composable
internal fun rememberXrayHeroState(
    isRunning: Boolean,
    canConnect: Boolean,
    autoTestRequestId: Long,
    pingResultRequestId: Long,
    pingResultText: String,
    totalDownloadBytes: Long,
    totalUploadBytes: Long,
    onAction: (MainAction) -> Unit,
    restoredPendingPingRequestId: Long? = null,
    onPendingPingChanged: (Long?) -> Unit = {},
    initialHandledVerifyId: Long? = null,
    onHandledVerifyIdChanged: (Long) -> Unit = {},
    initialOptimisticRunning: Boolean? = null,
    onOptimisticRunningChanged: (Boolean?) -> Unit = {},
    initialConnectFailed: Boolean = false,
    onConnectFailedChanged: (Boolean) -> Unit = {},
    initialLastPingMs: String? = null,
    onLastPingChanged: (String?) -> Unit = {},
    initialPingOutcome: HeroPingOutcome = HeroPingOutcome.NONE,
    onPingOutcomeChanged: (HeroPingOutcome) -> Unit = {},
    initialAcceptedPingLatencyMs: String? = null,
    onAcceptedPingLatencyChanged: (String?) -> Unit = {},
): XrayHeroState {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val running = rememberUpdatedState(isRunning)
    val canConnectS = rememberUpdatedState(canConnect)
    val pingId = rememberUpdatedState(pingResultRequestId)
    val pingText = rememberUpdatedState(pingResultText)
    val actionS = rememberUpdatedState(onAction)
    val autoTestId = rememberUpdatedState(autoTestRequestId)
    val downloadS = rememberUpdatedState(totalDownloadBytes)
    val uploadS = rememberUpdatedState(totalUploadBytes)
    val state = remember {
        XrayHeroState(
            scope, haptic, running, canConnectS, pingId, pingText, actionS, autoTestId, downloadS, uploadS,
            onPendingPingChanged, initialHandledVerifyId, onHandledVerifyIdChanged,
            initialOptimisticRunning, onOptimisticRunningChanged,
            initialConnectFailed, onConnectFailedChanged,
            initialLastPingMs, onLastPingChanged,
            initialPingOutcome, onPingOutcomeChanged,
            initialAcceptedPingLatencyMs, onAcceptedPingLatencyChanged,
        )
    }

    LaunchedEffect(state, restoredPendingPingRequestId) {
        restoredPendingPingRequestId?.let(state::resumePendingPing)
    }

    // Track whether the app is visible; see XrayHeroState.appForeground.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        state.appForeground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> state.appForeground = true
                Lifecycle.Event.ON_STOP -> state.appForeground = false
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // The real state caught up with the optimistic one: drop it.
    LaunchedEffect(isRunning) {
        if (isRunning) state.connectFailed = false // also covers a late connect after the timeout (8 s, 20 s for Auto)
        if (state.optimisticRunning == isRunning) state.optimisticRunning = null
    }
    // The request never got confirmed: give up on it after 8 s (20 s for Auto).
    LaunchedEffect(state.optimisticRunning) {
        val requested = state.optimisticRunning ?: return@LaunchedEffect
        delay((if (selectedIsAuto()) OPTIMISTIC_TIMEOUT_AUTO_MS else OPTIMISTIC_TIMEOUT_MS).milliseconds)
        if (state.optimisticRunning == requested && state.isRunning != requested) {
            state.optimisticRunning = null
            // Only a dropped CONNECT is a failure. A dropped disconnect is not.
            // (and never while the app is in the background: the real state is re-synced on return)
            if (requested && !state.isRunning && state.appForeground) state.markConnectFailed()
        }
    }
    // The failed look returns to normal idle after 15 s.
    LaunchedEffect(state.connectFailed) {
        if (state.connectFailed) {
            delay(CONNECT_FAILED_MS.milliseconds)
            state.connectFailed = false
        }
    }

    // Tunnel check after a NEW successful connect (restored sessions do not change the id). The card stays on
    // "Connecting" until it passes; a failed ping or a 0 download/upload turns it into the failed state.
    LaunchedEffect(autoTestRequestId, isRunning) {
        if (isRunning && state.isVerifying) {
            state.verifyTunnel(showResult = MmkvManager.decodeSettingsBool(PREF_AUTO_TEST_AFTER_CONNECT, true))
        }
    }
    LaunchedEffect(state.effectiveRunning) {
        if (!state.effectiveRunning) state.resetWhenStopped()
    }
    // The ping banner ("Success · 42ms" / "Failed") folds back to the normal status after a while.
    LaunchedEffect(state.pingOutcome) {
        if (state.pingOutcome != HeroPingOutcome.NONE) {
            delay(RESULT_DISPLAY_MS.milliseconds)
            state.pingOutcome = HeroPingOutcome.NONE
            state.acceptedPingLatencyMs = null
        }
    }

    // Connected-since timer (persisted, so it survives the Activity being recreated).
    LaunchedEffect(isRunning) {
        if (!isRunning) {
            state.elapsedSeconds = 0L
            MmkvManager.encodeSettings(PREF_CONNECTED_SINCE_MILLIS, "")
            return@LaunchedEffect
        }
        val persisted = MmkvManager.decodeSettingsString(PREF_CONNECTED_SINCE_MILLIS, "")?.toLongOrNull()
        val start = persisted ?: System.currentTimeMillis().also {
            MmkvManager.encodeSettings(PREF_CONNECTED_SINCE_MILLIS, it.toString())
        }
        while (true) {
            state.elapsedSeconds = (System.currentTimeMillis() - start) / 1000L
            delay(1000.milliseconds)
        }
    }
    return state
}