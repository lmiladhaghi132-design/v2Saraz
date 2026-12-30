package com.v2ray.ang.ui.xray

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import com.v2ray.ang.ui.glass.glassFocusRing
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import com.v2ray.ang.ui.compose.isPersianLocale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.ConfigurationCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.core.auto.runtime.AutoStatusUi
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.GlassSpinner
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.liquidGlassSource
import com.v2ray.ang.ui.glass.rememberGlassIndication
import com.v2ray.ang.ui.glass.rememberLiquidGlassState
import com.v2ray.ang.ui.glass.rememberReducedMotion
import com.v2ray.ang.ui.main.BusyPhases
import com.v2ray.ang.ui.main.CrossfadeText
import com.v2ray.ang.ui.main.MainAction
import com.v2ray.ang.ui.main.MainViewModel
import com.v2ray.ang.ui.main.PillTextState
import java.util.Locale
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

// Layout sizes (row heights, gaps, text sizes, route strip height) come from LocalXrayDimens (XrayWindowMode.kt).
// Every row still has a fixed height, so the card is the same size in every state of one mode.

/** The "Details" link color: accent on dark, the deeper navSelected green on light. */
private fun heroDetailsColor(dark: Boolean): Color = glassPalette(dark).navSelected

/** Amber for TEXT: pal.amber on dark, amber pulled toward ink on light so it keeps 4.5:1 on the pale tints. */
private fun heroAmberText(pal: GlassPalette): Color =
    if (pal.dark) pal.amber else lerp(pal.amber, pal.ink, 0.5f)

private enum class Line1State { CUSTOM, TESTING, CONNECTING, DISCONNECTING, SUCCESS, FAILED, CONNECT_FAILED, CONNECTED, IDLE }

/** "(DE) 162.35.224.100" -> flag emoji + "DE" + ip. Same format the old pill parsed. */
internal data class HeroIp(val flag: String, val ip: String, val countryCode: String?)

private val ExitIpRegex = Regex("""^\(([A-Z]{2})\)\s*(.+)$""")

internal fun parseHeroIp(exitIp: String): HeroIp {
    if (exitIp.isBlank()) return HeroIp("", "", null)
    val m = ExitIpRegex.find(exitIp.trim()) ?: return HeroIp("", exitIp, null)
    val cc = m.groupValues[1]
    val flag = cc.map { Character.toChars(0x1F1E6 + (it - 'A')).concatToString() }.joinToString("")
    return HeroIp(flag, m.groupValues[2], cc)
}

/** Localized country name for an ISO code, or null when the platform only knows the code. */
internal fun countryName(iso: String, locale: Locale): String? {
    val countryLocale = Locale.Builder().setRegion(iso).build()
    val name = countryLocale.getDisplayCountry(locale)
    return name.takeIf { it.isNotBlank() && !it.equals(iso, ignoreCase = true) }
}

// ------------------------------------------------------------------ colors per phase

@Immutable
private class HeroTarget(
    val fill: Color,
    val accent: Color, val border: Color, val ink: Color, val muted: Color,
)

/** Flat state fill: [tint] at 12% laid over the palette card. */
private fun heroFill(pal: GlassPalette, tint: Color): Color = tint.copy(alpha = 0.12f).compositeOver(pal.card)

private fun heroTarget(phase: HeroPhase, pal: GlassPalette): HeroTarget =
    when (phase) {
        HeroPhase.IDLE ->
            HeroTarget(pal.card, pal.muted, pal.hairline, pal.ink, pal.muted)
        HeroPhase.CONNECTING ->
            HeroTarget(heroFill(pal, pal.amber), pal.amber, pal.amber.copy(alpha = 0.35f), pal.ink, pal.muted)
        HeroPhase.CONNECTED ->
            HeroTarget(heroFill(pal, pal.accent), pal.navSelected, pal.accent.copy(alpha = 0.35f), pal.ink, pal.muted)
        HeroPhase.CONNECT_FAILED ->
            HeroTarget(heroFill(pal, pal.danger), pal.danger, pal.danger.copy(alpha = 0.35f), pal.ink, pal.muted)
    }

private class HeroColors(
    val fill: State<Color>,
    val accent: State<Color>, val border: State<Color>, val ink: State<Color>, val muted: State<Color>,
)

@Composable
private fun rememberHeroColors(t: HeroTarget, reduced: Boolean): HeroColors {
    val spec = if (reduced) tween<Color>(150) else tween<Color>(400, easing = FastOutSlowInEasing)
    return HeroColors(
        animateColorAsState(t.fill, spec, label = "heroFill"),
        animateColorAsState(t.accent, spec, label = "heroAccent"),
        animateColorAsState(t.border, spec, label = "heroBorder"),
        animateColorAsState(t.ink, spec, label = "heroInk"),
        animateColorAsState(t.muted, spec, label = "heroMuted"),
    )
}

// ------------------------------------------------------------------ inputs

/** Everything the card reads from MainViewModel's ui state, as plain values (so previews can feed it). */
@Immutable
internal data class HeroInputs(
    val statusText: String = "",
    val isTesting: Boolean = false,
    val selectedGuid: String? = null,
    val selectedRemarks: String? = null,
    val autoSelected: Boolean = false,
    val live: AutoStatusUi? = null,
    val savedDelayMs: String? = null,
    val downloadText: String = "—",
    val uploadText: String = "—",
    val exitIp: String = "",
    val isCheckingIp: Boolean = false,
)

/**
 * The hero connection card. Normal and Landscape retain their original content-wrapped layout. Compact
 * single-pane uses a bounded card: header/server/stats scroll above a pinned full-width connect button.
 *
 * Glass: the card sits inside the screen's glass source, so its button cannot sample that source (it would
 * draw a layer into itself). The card has its own source made of just its background, placed BEFORE the content.
 *
 * All values come from [mainViewModel]'s existing state; connect / ping / timer logic is in [hero].
 * Health, jitter, loss and healthy-node counts live in [XrayDetailsSheetContent].
 */
/** Instantaneous throughput for the connected bar: "0 B/s", "12 KB/s", "1.2 MB/s". */
private fun formatSpeed(bps: Long): String {
    if (bps <= 0L) return "0 B/s"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bps < 1024L -> "$bps B/s"
        bps < 10L * 1024L -> String.format(Locale.ROOT, "%.1f KB/s", bps / kb)
        bps < mb.toLong() -> "${kotlin.math.round(bps / kb).toLong()} KB/s"
        bps < gb.toLong() -> String.format(Locale.ROOT, "%.1f MB/s", bps / mb)
        else -> String.format(Locale.ROOT, "%.1f GB/s", bps / gb)
    }
}

@Composable
internal fun XrayHeroCard(
    hero: XrayHeroState,
    mainViewModel: MainViewModel,
    tier: GlassTier,
    dark: Boolean,
    onCheckIp: () -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ui by mainViewModel.uiState.collectAsStateWithLifecycle()
    val selectedGuid = ui.selectedGuid
    val selectedProfile = remember(selectedGuid) { selectedGuid?.let { MmkvManager.decodeServerConfig(it) } }
    val autoSelected = remember(selectedProfile) {
        selectedProfile?.let { AutoGroupManager.isAutoManaged(it) } == true
    }
    // A real change of the selected config clears the "connect failed" look.
    LaunchedEffect(selectedGuid) { hero.noteSelectedGuid(selectedGuid) }

    val savedDelay = remember(selectedGuid, ui.pingResultRequestId, ui.isTesting) {
        selectedGuid?.let { MmkvManager.decodeServerAffiliationInfo(it)?.testDelayMillis }
            ?.takeIf { it > 0L }?.toString()
    }
    val inputs = HeroInputs(
        statusText = ui.statusText,
        isTesting = ui.isTesting,
        selectedGuid = selectedGuid,
        selectedRemarks = selectedProfile?.remarks,
        autoSelected = autoSelected,
        live = if (autoSelected) ui.autoStatus.takeIf { ui.isRunning } else null,
        savedDelayMs = savedDelay,
        // Live speed, not session totals (totals stay in uiState for other surfaces).
        downloadText = formatSpeed(ui.downloadSpeedBps),
        uploadText = formatSpeed(ui.uploadSpeedBps),
        exitIp = ui.exitIp,
        isCheckingIp = ui.isCheckingIp,
    )
    HeroCardBody(hero, inputs, tier, dark, onCheckIp, onDetails, modifier,
        onCancelTesting = { mainViewModel.onAction(MainAction.CancelTesting) })
}

/** Stateless body of the card (previews call this directly). Reads [XrayHeroState]; never touches the view model. */
@Composable
internal fun HeroCardBody(
    hero: XrayHeroState,
    i: HeroInputs,
    tier: GlassTier,
    dark: Boolean,
    onCheckIp: () -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
    /** Stops a running batch test (tcping / real-delay); the button is its Cancel while testing. */
    onCancelTesting: () -> Unit = {},
) {
    val pal = glassPalette(dark)
    val reduced = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current
    val glass = rememberLiquidGlassState()
    val d = LocalXrayDimens.current
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val compactMode = LocalXrayLayoutMode.current == XrayLayoutMode.Compact
    val compactSinglePane = compactMode && !xrayUsesTwoPane(LocalXrayLayoutMode.current, windowWidthDp.value)
    // Compact (single- OR two-pane) uses a bounded card: scrollable body above a pinned connect button.
    val boundedHero = compactMode
    val windowHeightDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val narrowHero = boundedHero && windowWidthDp < d.heroNarrowWindowWidth
    val veryShortHero = boundedHero && windowHeightDp < d.heroVeryShortWindowHeight
    val cardPadding = if (narrowHero) d.heroNarrowPadding else d.heroPadding
    val cardCorner = if (narrowHero) d.heroNarrowCorner else d.heroCorner
    val pinnedButtonHeight = if (veryShortHero) d.heroVeryShortButtonHeight else d.heroButtonHeight
    // Upper bound of the bounded card (also keeps a scrollable body finite if a parent were unbounded).
    val boundedMaxHeight = (windowHeightDp - d.headerHeight - d.heroCompactViewportBottomReserve).coerceAtLeast(
        pinnedButtonHeight + cardPadding * 2,
    )
    val compactCardHeight = minOf(d.heroCompactPreferredCardHeight, boundedMaxHeight)
    val heroScrollState = rememberScrollState()
    val fs = LocalDensity.current.fontScale.coerceIn(1f, d.heroFontScaleMax)

    val running = hero.effectiveRunning
    val failed = hero.connectFailed && !running
    val live = i.live
    val autoSelected = i.autoSelected
    val isPinging = hero.isPinging
    val isWarmingUp = hero.isWarmingUp
    val latencyMs = hero.acceptedPingLatencyMs

    val phase = when {
        hero.isConnecting -> HeroPhase.CONNECTING
        running -> HeroPhase.CONNECTED
        failed -> HeroPhase.CONNECT_FAILED
        else -> HeroPhase.IDLE
    }
    val started = rememberIsStarted()
    // Haptic once, only on a NEW connect (CONNECTING -> running). A session that is already running
    // when the card first composes never sets the flag, so it stays silent.
    val sawConnecting = remember { mutableStateOf(false) }
    LaunchedEffect(hero.isConnecting, running) {
        if (hero.isConnecting) sawConnecting.value = true
        else {
            if (running && sawConnecting.value) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            sawConnecting.value = false
        }
    }
    val colors = rememberHeroColors(heroTarget(phase, pal), reduced)
    val ink = colors.ink.value
    val muted = colors.muted.value
    // Card-local palette: every shared helper reads ink/muted from here, so they follow the animated colors.
    val cardPal = remember(pal, ink, muted) {
        GlassPalette(
            dark = pal.dark, background = pal.background, card = pal.card, hairline = pal.hairline,
            ink = ink, muted = muted, accent = pal.accent, onAccent = pal.onAccent,
            danger = pal.danger, amber = pal.amber, navSelected = pal.navSelected,
        )
    }

    // ---- header texts (the timer text is built inside HeroTitle only)
    val line1State = when {
        hero.isConnecting -> Line1State.CONNECTING // also while the tunnel check pings: stay "Connecting"
        hero.isDisconnecting -> Line1State.DISCONNECTING
        i.isTesting && !isPinging && !isWarmingUp -> Line1State.CUSTOM
        isPinging || isWarmingUp -> Line1State.TESTING
        hero.pingOutcome == HeroPingOutcome.SUCCESS && latencyMs != null -> Line1State.SUCCESS
        hero.pingOutcome == HeroPingOutcome.FAILED -> Line1State.FAILED
        failed -> Line1State.CONNECT_FAILED
        running -> Line1State.CONNECTED
        else -> Line1State.IDLE
    }
    val line1Base = when (line1State) {
        Line1State.CUSTOM -> i.statusText
        Line1State.TESTING -> stringResource(R.string.connection_test_testing)
        Line1State.CONNECTING -> stringResource(R.string.connection_pill_connecting)
        Line1State.DISCONNECTING -> stringResource(R.string.connection_pill_disconnecting)
        Line1State.SUCCESS -> stringResource(R.string.connection_pill_ping_success, latencyMs ?: "")
        Line1State.FAILED -> stringResource(R.string.connection_pill_ping_failed)
        Line1State.CONNECT_FAILED -> stringResource(R.string.hero_connect_failed_title)
        Line1State.CONNECTED -> stringResource(R.string.xray_connected) // HeroTitle shows the ticking version
        Line1State.IDLE -> stringResource(R.string.connection_not_connected)
    }
    val line2Text = when {
        hero.isConnecting || hero.isDisconnecting -> ""
        i.isTesting && !isPinging && !isWarmingUp -> ""
        isWarmingUp -> stringResource(R.string.connection_pill_warming_up)
        isPinging -> stringResource(R.string.connection_pill_measuring_latency)
        hero.pingOutcome == HeroPingOutcome.FAILED -> stringResource(R.string.connection_pill_no_response)
        running -> stringResource(R.string.connection_pill_tap_to_test_ping)
        failed -> stringResource(R.string.hero_connect_failed_subtitle)
        !hero.canConnect -> stringResource(R.string.connection_pill_select_config_first)
        autoSelected -> stringResource(R.string.hero_auto_ready)
        else -> stringResource(R.string.hero_ready)
    }
    val line1Color = when (hero.pingOutcome) {
        HeroPingOutcome.SUCCESS -> pal.navSelected
        HeroPingOutcome.FAILED -> heroAmberText(pal)
        HeroPingOutcome.NONE -> ink
    }

    // ---- server row data
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current).get(0) ?: Locale.US
    val showAutoTile = autoSelected && live == null
    val nodeRemarks: String? = if (live != null) live.current else i.selectedRemarks
    val parsed = remember(nodeRemarks) { nodeRemarks?.let { parseRemarks(it) } }
    val serverName = when {
        showAutoTile -> "Auto"
        else -> parsed?.iso?.let { countryName(it, locale) }
            ?: parsed?.title?.takeIf { it.isNotBlank() }
            ?: if (live != null) stringResource(R.string.xray_selecting) else "—"
    }
    val latencyText: String? = when {
        live != null -> live.latencyMs?.toString()
        showAutoTile -> null
        else -> (hero.lastPingMs ?: i.savedDelayMs)?.takeIf { it.isNotBlank() }
    }

    // ---- connect button
    val kind = when {
        hero.isDisconnecting -> HeroButtonKind.DISCONNECTING
        hero.isConnecting -> HeroButtonKind.CONNECTING
        // Batch test running while not connected: the main button is the test's Cancel.
        // While connected it stays Disconnect (stopping the tunnel wins).
        i.isTesting && !running -> HeroButtonKind.TESTING
        running -> HeroButtonKind.DISCONNECT
        failed -> HeroButtonKind.RETRY
        else -> HeroButtonKind.CONNECT
    }
    val buttonLabel = when (kind) {
        HeroButtonKind.CONNECT -> stringResource(R.string.hero_connect)
        HeroButtonKind.CONNECTING, HeroButtonKind.TESTING -> stringResource(R.string.hero_cancel_connect)
        HeroButtonKind.DISCONNECT -> stringResource(R.string.hero_disconnect)
        HeroButtonKind.DISCONNECTING -> stringResource(R.string.connection_pill_disconnecting)
        HeroButtonKind.RETRY -> stringResource(R.string.hero_retry)
    }
    val toggleDescription = stringResource(R.string.connection_pill_toggle_description)
    val stateText = if (line2Text.isNotBlank()) "$line1Base. $line2Text" else line1Base

    val onConnectClick: () -> Unit = {
        when (kind) {
            HeroButtonKind.CONNECTING -> hero.cancelConnecting()
            HeroButtonKind.TESTING -> onCancelTesting()
            else -> hero.requestToggle()
        }
    }

    // Header (tap while connected: ping test). Normal / Landscape: first child of the card body (as before).
    // Compact: pinned ABOVE the scrolling slot, so the status never scrolls out of view.
    val headerBlock: @Composable () -> Unit = {
        // ---------------- header (tap while connected: ping test)
        Column(
            Modifier.fillMaxWidth().height(d.heroHeaderHeight * fs)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    enabled = running, role = Role.Button, onClick = { hero.onStatusTap() },
                ),
            verticalArrangement = Arrangement.Center,
        ) {
            if (d.compactHero) {
                // One line: title + timer, then a short status text. The "Tap to test ping" hint is dropped
                // (the whole header is still tappable).
                val inlineSubtitle = if (running && !isPinging && !isWarmingUp &&
                    hero.pingOutcome != HeroPingOutcome.FAILED
                ) "" else line2Text
                HeroHeaderLine(hero, line1State, line1Base, line1Color, inlineSubtitle, muted, d)
            } else {
                HeroTitle(hero, line1State, line1Base, line1Color, d.heroTitleSize)
                CrossfadeText(
                    state = PillTextState(line2Text, line2Text.ifEmpty { "\u00A0" }, muted),
                    fontSize = d.heroCaptionSize, fontWeight = FontWeight.Normal, textAlign = TextAlign.Start,
                )
            }
        }
        Spacer(Modifier.height(d.heroInnerGap))
    }

    if (!boundedHero) {
        // Open layout: the orb, then ONE compact info bar under it (never more than two
        // lines). While running the bar is minimal: Connected time on line 1, live
        // up/down speed + Details on line 2. Location/ping and Check IP live in the
        // Details sheet. Same card tokens as the subscription group cards below
        // (pal.card, hairline border, 18dp corner), so it reads as part of the list.
        val notice = rememberHeroNotice(live, dark, pal)
        Box(
            modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            // Glass source for the button: a soft glow in the state colour.
            Box(
                Modifier.matchParentSize().liquidGlassSource(glass).drawBehind {
                    val radius = size.minDimension * 0.6f
                    drawCircle(
                        Brush.radialGradient(
                            listOf(colors.accent.value.copy(alpha = 0.16f), Color.Transparent),
                            center = center, radius = radius,
                        ),
                        radius = radius,
                    )
                },
            )
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                // Dynamic Island: short status only, centred above the orb in reserved
                // space (two-line height reserved). Tap while connected opens Details.
                val ipInfo = remember(i.exitIp) { parseHeroIp(i.exitIp) }
                val maskedIp = remember(ipInfo) { maskIp(ipInfo.ip) }
                // Island shows the REAL exit country (from the IP check), not the
                // country parsed from the config name: they often differ, and the
                // exit country is what websites see. Config-name country is only
                // the fallback until the first check lands.
                val islandFlagIso = ipInfo.countryCode ?: parsed?.iso
                val islandFlagEmoji = ipInfo.flag.takeIf { it.isNotBlank() } ?: parsed?.emoji
                val islandCountry = ipInfo.countryCode?.let { countryName(it, locale) ?: it }
                    ?: serverName
                // Exit-IP lookup for the island, ONLY after the tunnel is fully
                // confirmed: core really running (not the optimistic state) and
                // verification finished (isConnecting covers the ping/traffic
                // proof), and Auto not mid-switch (notice == null).
                // Root cause of the stuck "Checking IP...": this used to key on
                // `running` = effectiveRunning, which flips optimistically on
                // tap, before the core is up. The ViewModel then dropped the
                // request (isRunning still false), and since none of the effect
                // keys changed again when the core did come up, it never
                // re-fired. Manual Check IP worked because by then the tunnel
                // was really carrying traffic. Keying on `tunnelConfirmed`
                // makes the effect fire exactly when proof exists.
                val tunnelConfirmed = hero.isRunning && !hero.isConnecting &&
                    !hero.isDisconnecting && notice == null
                // Fires on first connect (blank -> visible check) and on app reopen
                // with a cached IP (silent background revalidation; the ViewModel
                // runs it once per config and keeps the cached value on screen).
                LaunchedEffect(tunnelConfirmed, i.exitIp, i.isCheckingIp, live?.lastSwitchWallMs) {
                    if (tunnelConfirmed && !i.isCheckingIp) {
                        onCheckIp()
                    }
                }
                // The lookup retries on its own; after a while say so instead of "Checking IP…".
                val ipMissing = ipInfo.ip.isBlank()
                var ipUnavailable by remember { mutableStateOf(false) }
                LaunchedEffect(tunnelConfirmed, ipMissing) {
                    ipUnavailable = false
                    if (tunnelConfirmed && ipMissing) {
                        delay(IslandIpGiveUpMs.milliseconds)
                        ipUnavailable = true
                    }
                }
                live?.let { LaunchedEffect(it.lastSwitchWallMs) { hero.noteAutoSwitch(it.lastSwitchWallMs) } }
                val pingBusy = isPinging || isWarmingUp
                val pingDead = !pingBusy && hero.lastPingMs == ""
                // Two-line connected island: line 1 = exit flag + exit country + ms
                // + timer, line 2 = masked exit IP. No second flag: the primary
                // flag already is the exit country.
                val connectedIsland = IslandContent(
                    key = "connected",
                    flagIso = islandFlagIso, flagEmoji = islandFlagEmoji,
                    primary = "\u2068$islandCountry\u2069",
                    trailing = when {
                        pingBusy -> stringResource(R.string.xray_pinging)
                        pingDead -> stringResource(R.string.connection_pill_no_response)
                        else -> latencyText?.takeIf { it.isNotBlank() }?.let { "\u2066$it ms\u2069" }
                    },
                    secondary = maskedIp ?: stringResource(
                        if (ipUnavailable) R.string.xray_ip_unavailable else R.string.xray_checking_ip,
                    ),
                    dot = if (pingDead) pal.amber else pal.navSelected,
                    showTimer = true,
                    warning = pingDead || (ipMissing && ipUnavailable),
                )
                val islandContent = when {
                    hero.isConnecting -> IslandContent(
                        "connecting", null, null,
                        stringResource(R.string.xray_connecting_short), null, pal.amber, busy = true,
                    )
                    hero.isDisconnecting -> IslandContent(
                        "disconnecting", null, null,
                        stringResource(R.string.xray_disconnecting_short), null, pal.amber, busy = true,
                    )
                    notice != null -> IslandContent(
                        "busy-${live?.phase}", null, null,
                        when (live?.phase) {
                            "FAILOVER" -> stringResource(R.string.xray_switching_server)
                            "RECONNECTING" -> stringResource(R.string.xray_reconnecting)
                            "SELECTING" -> stringResource(R.string.xray_choosing_server)
                            else -> stringResource(R.string.xray_checking_servers)
                        },
                        null, pal.amber, busy = true,
                    )
                    running -> connectedIsland
                    failed -> IslandContent(
                        "failed", null, null,
                        stringResource(R.string.xray_connection_failed), null, pal.danger,
                    )
                    i.isTesting || isPinging || isWarmingUp -> IslandContent(
                        "testing", null, null,
                        stringResource(R.string.xray_testing), null, pal.amber, busy = true,
                    )
                    else -> IslandContent(
                        "idle", null, null,
                        stringResource(R.string.xray_not_connected_title), null, pal.muted,
                    )
                }
                // Tap while connected opens Details (the old Connected card is gone;
                // live speeds live in that sheet now).
                DynamicIslandPill(
                    islandContent, { hero.elapsedSeconds }, pal, reduced,
                    onTap = if (running) onDetails else null,
                )
                Spacer(Modifier.height(6.dp))
                HeroOrbButton(
                    kind = kind, onClick = onConnectClick, glass = glass, dark = dark,
                    animate = !reduced && started,
                    contentDescription = toggleDescription, stateText = "$buttonLabel. $stateText",
                )
            }
        }
        return
    }

    Box(
        modifier.fillMaxWidth().then(
            when {
                // Wrap the content up to a cap: no empty gap above the pinned button when the body is short.
                boundedHero -> Modifier.heightIn(max = if (compactSinglePane) compactCardHeight else boundedMaxHeight)
                else -> Modifier
            },
        ),
    ) {
        // Glass source for the button: the card's own background only (see the function comment).
        Box(
            Modifier.matchParentSize()
                .liquidGlassSource(glass)
                .drawBehind {
                    val r = CornerRadius(cardCorner.toPx())
                    drawRoundRect(colors.fill.value, cornerRadius = r)
                    val half = 0.5.dp.toPx()
                    drawRoundRect(
                        colors.border.value, topLeft = Offset(half, half),
                        size = Size(size.width - 2f * half, size.height - 2f * half),
                        cornerRadius = r, style = Stroke(1.dp.toPx()),
                    )
                },
        )
        Column(
            Modifier.fillMaxWidth()
                .padding(
                    start = cardPadding,
                    top = cardPadding,
                    end = cardPadding,
                    bottom = if (veryShortHero) d.heroVeryShortBottomPadding else cardPadding,
                ),
        ) {
            // Compact uses a bounded card: pinned header, a scrolling slot, a pinned connect control.
            if (boundedHero) headerBlock()
            Column(
                Modifier.fillMaxWidth().then(
                    if (boundedHero) {
                        Modifier
                            .weight(1f, fill = false)
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                // Soft fade at the bottom edge, only while more content is below.
                                if (heroScrollState.canScrollForward) {
                                    val fade = d.heroScrollFadeHeight.toPx().coerceAtMost(size.height / 3f)
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(Color.Black, Color.Transparent),
                                            startY = size.height - fade, endY = size.height,
                                        ),
                                        topLeft = Offset(0f, size.height - fade),
                                        size = Size(size.width, fade),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                            }
                            .verticalScroll(heroScrollState)
                    } else Modifier,
                ),
            ) {
                if (!boundedHero) headerBlock()

                // ---------------- the slot (route strip, label row, server row, stats row)
                // Normal retains its original 204dp slot; Compact single-pane scrolls this content above the button.
                Column(Modifier.fillMaxWidth()) {
                    if (!boundedHero) {
                        // Normal / Landscape: the round button replaces the route strip and the wide button.
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            HeroOrbButton(
                                kind = kind, onClick = onConnectClick, glass = glass, dark = dark,
                                animate = !reduced && started,
                                contentDescription = toggleDescription, stateText = "$buttonLabel. $stateText",
                            )
                        }
                        Spacer(Modifier.height(d.heroInnerGap * fs))
                    } else if (d.heroRouteStripHeight > 0.dp) {
                        HeroRouteStrip(
                            phase = phase, auto = autoSelected,
                            line = { colors.accent.value }, cardBg = { colors.fill.value },
                            height = d.heroRouteStripHeight * fs,
                            pingFailed = running && hero.pingOutcome == HeroPingOutcome.FAILED,
                            warn = pal.amber,
                        )
                        Spacer(Modifier.height(d.heroInnerGap * fs))
                    }

                    if (!compactSinglePane) {
                        // label row
                        val connected = hero.isRunning && running && !hero.isConnecting
                        val labelText = when {
                            autoSelected && live != null -> stringResource(R.string.xray_auto_current_server)
                            autoSelected -> stringResource(R.string.hero_auto_best)
                            connected -> stringResource(R.string.xray_current_server)
                            else -> stringResource(R.string.hero_selected_server)
                        }
                        Row(
                            Modifier.fillMaxWidth().height(d.heroLabelRowHeight * fs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (autoSelected) {
                                Icon(
                                    painterResource(R.drawable.ic_lg_auto_awesome_24dp), contentDescription = null,
                                    tint = muted, modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            if (compactMode) {
                                // Never ellipsize in Compact: use the first candidate that fits, else show nothing.
                                FitOrHideText(
                                    candidates = listOfNotNull(
                                        labelText,
                                        if (autoSelected) stringResource(R.string.xray_auto) else null,
                                    ),
                                    color = muted, fontSize = d.heroCaptionSize,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                Text(
                                    labelText, color = muted, fontSize = d.heroCaptionSize, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                            }
                        }

                    }

                    // server row
                    Row(
                        Modifier.fillMaxWidth().height(d.heroServerRowHeight * fs)
                            .clip(RoundedCornerShape(d.heroServerRowCorner))
                            .then(
                                if (compactSinglePane && running) Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = rememberGlassIndication(RoundedCornerShape(14.dp), dark, reduced),
                                    role = Role.Button,
                                    onClick = onDetails,
                                ) else Modifier,
                            )
                            .background(ink.copy(alpha = 0.06f))
                            .padding(horizontal = if (narrowHero) d.heroNarrowServerRowHorizontalPadding else d.heroServerRowHorizontalPadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Flag + name crossfade (250 ms) when the server (or Auto's current node) changes.
                        Crossfade(
                            targetState = HeroServerKey(showAutoTile, parsed?.iso, parsed?.emoji, serverName),
                            animationSpec = tween(if (reduced) 150 else 250),
                            modifier = Modifier.weight(1f),
                            label = "heroServer",
                        ) { k ->
                            if (compactMode) {
                                HeroCompactServerName(k, cardPal, ink, d)
                            } else {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    if (k.auto) {
                                        NeutralTile(R.drawable.ic_lg_auto_awesome_24dp, cardPal, Modifier, size = d.heroFlagSize)
                                    } else {
                                        FlagTile(k.iso, k.emoji, cardPal, size = d.heroFlagSize, corner = 8.dp)
                                    }
                                    Spacer(Modifier.width(d.heroServerFlagGap))
                                    Text(
                                        k.name, color = ink, fontSize = d.heroServerNameSize, fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(d.heroServerRowInnerGap))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isPinging || isWarmingUp) {
                                GlassSpinner(muted, reduced || !started, 14.dp, 2f)
                                Spacer(Modifier.width(6.dp))
                            }
                            HeroLatency(
                                latencyText, ink, muted, pal, reduced, d.heroStatValueSize,
                                if (narrowHero) Modifier.widthIn(max = d.heroNarrowLatencyMaxWidth) else Modifier,
                            )
                            if (compactSinglePane && running && windowWidthDp >= d.heroVeryNarrowWindowWidth) {
                                // The whole row opens the details; this chevron only shows that it does.
                                // (Dropped below ~300dp so the server name keeps the room.)
                                Box(Modifier.width(d.heroDetailsAffordanceWidth), contentAlignment = Alignment.Center) {
                                    Text(
                                        if (LocalLayoutDirection.current == LayoutDirection.Rtl) "\u2039" else "\u203A",
                                        color = muted, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(d.heroInnerGap * fs))

                    // stats row, with the Auto notice crossfading OVER it (same box, no extra height)
                    val notice = rememberHeroNotice(live, dark, pal)
                    val lastNotice = remember { arrayOfNulls<HeroNotice>(1) }
                    if (notice != null) lastNotice[0] = notice
                    val noticeAlpha = animateFloatAsState(
                        if (notice != null) 1f else 0f, tween(if (reduced) 150 else 250), label = "heroNoticeAlpha",
                    )
                    val noticeVisible by remember { derivedStateOf { noticeAlpha.value > 0f } }
                    // Normal / Landscape: fixed height as before. Compact: the row sizes itself (it drops its
                    // subtitles, and 12dp of height, when they do not fit), the notice overlay matches it.
                    Box(Modifier.fillMaxWidth().then(if (compactMode) Modifier else Modifier.height(d.heroStatsHeight * fs))) {
                        HeroStatsRow(
                            i = i, running = running, noticeActive = notice != null, pal = cardPal, dark = dark,
                            reduced = reduced || !started, onDetails = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onDetails()
                            },
                            showSubtitles = !compactSinglePane,
                            fullHeight = d.heroStatsHeight * fs,
                            shortHeight = d.heroStatsHeightNoSubtitles * fs,
                            modifier = (if (compactMode) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                                .graphicsLayer { alpha = 1f - noticeAlpha.value },
                        )
                        if (noticeVisible) {
                            (notice ?: lastNotice[0])?.let {
                                HeroNoticeView(
                                    it, cardPal,
                                    (if (compactMode) Modifier.matchParentSize() else Modifier.fillMaxSize())
                                        .graphicsLayer { alpha = noticeAlpha.value },
                                )
                            }
                        }
                    }
                }
            }
            // ---------------- connect button (pinned in Compact single-pane only)
            if (boundedHero) {
                Spacer(Modifier.height(if (veryShortHero) d.heroVeryShortPinnedButtonGap else d.heroCompactPinnedButtonGap))
                HeroConnectButton(
                    kind = kind, label = buttonLabel, onClick = onConnectClick,
                    glass = glass, tier = tier, dark = dark,
                    contentDescription = toggleDescription, stateText = stateText,
                    height = pinnedButtonHeight,
                )
            }
        }
    }
}

@Immutable
private data class HeroServerKey(val auto: Boolean, val iso: String?, val emoji: String?, val name: String)

/**
 * Latency number + quality dot. The number animates from the old to the new value over 400 ms and
 * the dot color follows. Both are read here (own recompose scope / draw phase), never by the card.
 */
@Composable
private fun HeroLatency(
    latencyText: String?, ink: Color, muted: Color, pal: GlassPalette, reduced: Boolean,
    numberSize: TextUnit, modifier: Modifier = Modifier,
) {
    val dimens = LocalXrayDimens.current
    val ms = latencyText?.toIntOrNull()
    if (ms != null) {
        val quality = animateColorAsState(
            when {
                ms < 150 -> pal.accent
                ms < 400 -> pal.amber
                else -> pal.danger
            },
            tween(if (reduced) 150 else 400, easing = FastOutSlowInEasing), label = "heroQuality",
        )
        // Composed only while a number exists, so the first value appears directly and later changes count.
        val shown by animateIntAsState(ms, tween(if (reduced) 0 else 400, easing = FastOutSlowInEasing), label = "heroMs")
        Box(Modifier.size(9.dp).drawBehind { drawCircle(quality.value) })
        Spacer(Modifier.width(6.dp))
        Row(modifier, verticalAlignment = Alignment.Bottom) {
            if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact) {
                ShrinkToFitText(shown.toString(), ink, numberSize, minFontSize = dimens.heroTrafficMinValueSize,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            } else {
                Text(shown.toString(), color = ink, fontSize = numberSize, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Text(" ms", color = muted, fontSize = dimens.heroLatencyUnitSize, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
        }
    } else {
        Row(modifier, verticalAlignment = Alignment.Bottom) {
            if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact) {
                ShrinkToFitText(latencyText ?: "—", ink, numberSize, minFontSize = dimens.heroTrafficMinValueSize,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            } else {
                Text(latencyText ?: "—", color = ink, fontSize = numberSize, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            if (latencyText != null) {
                Text(" ms", color = muted, fontSize = dimens.heroLatencyUnitSize, maxLines = 1, modifier = Modifier.padding(bottom = 4.dp))
            }
        }
    }
}

/**
 * Title line. The ONLY place that reads [XrayHeroState.elapsedSeconds], so the 1 Hz timer recomposes this
 * composable alone. The crossfade key is the label kind, so a tick never replays the crossfade.
 */
/**
 * Compact header line. The TITLE has priority: the short status text next to it is shown only if both
 * fit on the line; otherwise the status text is dropped and the title gets the full width.
 */
@Composable
private fun HeroHeaderLine(
    hero: XrayHeroState, state: Line1State, baseText: String, color: Color,
    subtitle: String, muted: Color, d: XrayDimens,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val inherited = LocalTextStyle.current
        val titleText = if (state == Line1State.CONNECTED) {
            stringResource(R.string.connection_pill_connected_elapsed, heroElapsed(hero.elapsedSeconds))
        } else baseText
        val showSubtitle = subtitle.isNotEmpty() && run {
            val titleWidth = with(density) {
                measurer.measure(
                    text = titleText,
                    style = inherited.merge(TextStyle(fontSize = d.heroTitleSize, fontWeight = FontWeight.Bold)),
                    maxLines = 1, softWrap = false,
                ).size.width.toDp()
            }
            val subtitleWidth = with(density) {
                measurer.measure(
                    text = subtitle,
                    style = inherited.merge(TextStyle(fontSize = d.heroCaptionSize)),
                    maxLines = 1, softWrap = false,
                ).size.width.toDp()
            }
            titleWidth + 8.dp + subtitleWidth <= maxWidth
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            HeroTitle(hero, state, baseText, color, d.heroTitleSize, Modifier.weight(1f))
            if (showSubtitle) {
                Spacer(Modifier.width(8.dp))
                Text(
                    subtitle, color = muted, fontSize = d.heroCaptionSize, maxLines = 1, softWrap = false,
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun HeroTitle(
    hero: XrayHeroState, state: Line1State, baseText: String, color: Color, size: TextUnit,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,

) {
    val text = if (state == Line1State.CONNECTED) {
        stringResource(R.string.connection_pill_connected_elapsed, heroElapsed(hero.elapsedSeconds))
    } else baseText
    Box(
        modifier.fillMaxWidth().semantics {
            if (state == Line1State.CONNECT_FAILED) liveRegion = LiveRegionMode.Polite
        },
        contentAlignment = if (textAlign == TextAlign.Center) Alignment.Center else Alignment.TopStart,
    ) {
        if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact) {
            ShrinkToFitText(
                text = text, color = color, fontSize = size, minFontSize = LocalXrayDimens.current.heroTrafficMinValueSize,
                fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(),
            )
        } else {
            CrossfadeText(
                state = PillTextState(state, text, color),
                fontSize = size, fontWeight = FontWeight.Bold, textAlign = textAlign,

                tabularNums = true,
            )
        }
    }
}

// ------------------------------------------------------------------ stats row

/**
 * Compact stats row: live download speed, live upload speed, and the Details entry
 * (Check IP / location / ping live inside the details sheet now). The three subtitles
 * are shown only if ALL of them fit their cell, otherwise all are hidden together, and
 * the row then shrinks to [shortHeight] so no empty gap is left above the connect button.
 */
@Composable
private fun HeroStatsRow(
    i: HeroInputs,
    running: Boolean,
    noticeActive: Boolean,
    pal: GlassPalette,
    dark: Boolean,
    reduced: Boolean,
    onDetails: () -> Unit,
    modifier: Modifier,
    showSubtitles: Boolean = true,
    fullHeight: Dp = 60.dp,
    shortHeight: Dp = 36.dp,
) {
    if (LocalXrayLayoutMode.current != XrayLayoutMode.Compact) {
        HeroStatsRowBody(i, running, noticeActive, pal, dark, reduced, onDetails, modifier, showSubtitles)
    } else {
        val dimens = LocalXrayDimens.current
        val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        val veryNarrow = windowWidthDp < dimens.heroVeryNarrowWindowWidth
        val downloadLabel = stringResource(R.string.connection_pill_stat_download)
        val uploadLabel = stringResource(R.string.connection_pill_stat_upload)
        val detailsLabel = stringResource(R.string.xray_ip_location)
        BoxWithConstraints(modifier) {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val base = LocalTextStyle.current.merge(TextStyle(fontSize = dimens.heroSmallSize))
            val weightTraffic = if (veryNarrow) dimens.heroNarrowTrafficWeight else 1f
            val weightIp = if (veryNarrow) dimens.heroNarrowIpWeight else 1f
            val totalWeight = 2f * weightTraffic + weightIp
            val usable = maxWidth - 2.dp // the two 1dp separators
            fun cellWidth(weight: Float): Dp = usable * (weight / totalWeight) - dimens.heroTrafficCellHorizontalPadding * 2
            fun textWidth(text: String): Dp =
                if (text.isEmpty()) 0.dp
                else with(density) {
                    measurer.measure(text = text, style = base, maxLines = 1, softWrap = false).size.width.toDp()
                }
            val fits = showSubtitles &&
                textWidth(downloadLabel) <= cellWidth(weightTraffic) &&
                textWidth(uploadLabel) <= cellWidth(weightTraffic) &&
                textWidth(detailsLabel) <= cellWidth(weightIp)
            HeroStatsRowBody(
                i, running, noticeActive, pal, dark, reduced, onDetails,
                Modifier.fillMaxWidth().height(if (fits) fullHeight else shortHeight),
                fits,
            )
        }
    }
}

@Composable
private fun HeroStatsRowBody(
    i: HeroInputs,
    running: Boolean,
    noticeActive: Boolean,
    pal: GlassPalette,
    dark: Boolean,
    reduced: Boolean,
    onDetails: () -> Unit,
    modifier: Modifier,
    showSubtitles: Boolean = true,
) {
    val dimens = LocalXrayDimens.current
    val compact = LocalXrayLayoutMode.current == XrayLayoutMode.Compact
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val veryNarrow = compact && windowWidthDp < dimens.heroVeryNarrowWindowWidth
    val detailsValue = stringResource(R.string.xray_details)
    val detailsLabel = stringResource(R.string.xray_ip_location)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TrafficCell(
            arrow = "↓", value = if (running) i.downloadText else "—",
            label = stringResource(R.string.connection_pill_stat_download),
            pal = pal, modifier = Modifier.weight(if (veryNarrow) dimens.heroNarrowTrafficWeight else 1f), showSubtitle = showSubtitles,
        )
        HeroVerticalSeparator(pal)
        TrafficCell(
            arrow = "↑", value = if (running) i.uploadText else "—",
            label = stringResource(R.string.connection_pill_stat_upload),
            pal = pal, modifier = Modifier.weight(if (veryNarrow) dimens.heroNarrowTrafficWeight else 1f), showSubtitle = showSubtitles,
        )
        HeroVerticalSeparator(pal)
        val detailsSource = remember { MutableInteractionSource() }
        val detailsShape = RoundedCornerShape(16.dp)
        val detailsIndication = rememberGlassIndication(detailsShape, dark, reduced)
        Column(
            Modifier.weight(if (veryNarrow) dimens.heroNarrowIpWeight else 1f).fillMaxHeight()
                .graphicsLayer { alpha = if (running) 1f else 0.55f }
                .clip(detailsShape)
                .clickable(
                    interactionSource = detailsSource, indication = detailsIndication,
                    enabled = running && !noticeActive, role = Role.Button,
                    onClick = onDetails,
                )
                .padding(horizontal = dimens.heroTrafficCellHorizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            if (compact) {
                ShrinkToFitText(
                    text = detailsValue, color = heroDetailsColor(dark),
                    fontSize = dimens.heroIpPromptSize,
                    minFontSize = dimens.heroIpMinValueSize,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Text(
                    detailsValue, color = heroDetailsColor(dark),
                    fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                )
            }
            if (showSubtitles) {
                Text(
                    detailsLabel, color = pal.muted,
                    fontSize = LocalXrayDimens.current.heroSmallSize, fontWeight = FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ small parts

@Composable
private fun HeroVerticalSeparator(pal: GlassPalette) {
    Box(Modifier.width(1.dp).height(36.dp).background(pal.ink.copy(alpha = 0.14f)))
}

/** "↓ 24.7 MB" over "Download". Value size steps down for long values (e.g. "1023.9 MB"). */
@Composable
private fun TrafficCell(
    arrow: String,
    value: String,
    label: String,
    pal: GlassPalette,
    modifier: Modifier,
    showSubtitle: Boolean = true,
) {
    Column(
        modifier.fillMaxHeight().padding(horizontal = LocalXrayDimens.current.heroTrafficCellHorizontalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val dimens = LocalXrayDimens.current
        if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(arrow, color = pal.ink, fontSize = dimens.heroTrafficArrowSize, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(dimens.heroTrafficCellHorizontalPadding / 2))
                ShrinkToFitText(
                    text = value, color = pal.ink, fontSize = dimens.heroTrafficValueSize,
                    minFontSize = dimens.heroTrafficMinValueSize, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(arrow, color = pal.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Spacer(Modifier.width(4.dp))
                Text(
                    value, color = pal.ink, fontWeight = FontWeight.Bold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = when {
                        value.length <= 7 -> 18.sp
                        value.length <= 9 -> 16.sp
                        else -> 14.sp
                    },
                )
            }
        }
        if (showSubtitle) {
            Text(
                label, color = pal.muted, fontSize = LocalXrayDimens.current.heroSmallSize, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ShrinkToFitText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    minFontSize: TextUnit,
    fontWeight: FontWeight,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val availablePx = with(density) { maxWidth.roundToPx() }.coerceAtLeast(1)
        val inheritedStyle = LocalTextStyle.current
        val style = remember(inheritedStyle, color, fontWeight) {
            inheritedStyle.merge(TextStyle(color = color, fontWeight = fontWeight))
        }
        val chosenSize = remember(text, fontSize, minFontSize, availablePx, style) {
            var candidate = fontSize
            while (candidate > minFontSize) {
                val measured = measurer.measure(
                    text = text,
                    style = style.copy(fontSize = candidate),
                    maxLines = 1,
                    softWrap = false,
                    constraints = Constraints(maxWidth = availablePx),
                )
                if (!measured.hasVisualOverflow) break
                candidate = (candidate.value - 1f).coerceAtLeast(minFontSize.value).sp
            }
            candidate
        }
        // If even the minimum size overflows, end with an ellipsis instead of a hard clip mid-letter.
        Text(
            text = text,
            style = style.copy(fontSize = chosenSize),
            maxLines = 1,
            softWrap = true,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Shows the FIRST candidate that fits the available width on one line; shows nothing if none fits.
 * Used for secondary captions in Compact so they are hidden instead of being cut with an ellipsis.
 */
@Composable
private fun FitOrHideText(
    candidates: List<String>,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal,
) {
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val availablePx = with(LocalDensity.current) { maxWidth.roundToPx() }
        val style = LocalTextStyle.current.merge(TextStyle(color = color, fontSize = fontSize, fontWeight = fontWeight))
        val chosen = candidates.firstOrNull { c ->
            c.isNotEmpty() &&
                measurer.measure(text = c, style = style, maxLines = 1, softWrap = false).size.width <= availablePx
        }
        if (chosen != null) Text(text = chosen, style = style, maxLines = 1, softWrap = false)
    }
}

/**
 * Compact hero server row content (flag + name). When the name would get less than
 * [XrayDimens.heroFlagHideNameWidth] the flag tile is dropped FIRST, then the name shrinks, and only
 * then is it ellipsized, so the name never collapses to a single letter.
 */
@Composable
private fun HeroCompactServerName(k: HeroServerKey, pal: GlassPalette, ink: Color, d: XrayDimens) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val inherited = LocalTextStyle.current
        val minStyle = remember(inherited, ink, d.heroTrafficMinValueSize) {
            inherited.merge(
                TextStyle(color = ink, fontWeight = FontWeight.Bold, fontSize = d.heroTrafficMinValueSize),
            )
        }
        val needed = remember(k.name, minStyle, density) {
            with(density) {
                measurer.measure(text = k.name, style = minStyle, maxLines = 1, softWrap = false).size.width.toDp()
            }
        }
        val flagBlock = d.heroFlagSize + d.heroServerFlagGap
        val showFlag = maxWidth - flagBlock >= minOf(needed, d.heroFlagHideNameWidth)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (showFlag) {
                if (k.auto) {
                    NeutralTile(R.drawable.ic_lg_auto_awesome_24dp, pal, Modifier, size = d.heroFlagSize)
                } else {
                    FlagTile(k.iso, k.emoji, pal, size = d.heroFlagSize, corner = 8.dp)
                }
                Spacer(Modifier.width(d.heroServerFlagGap))
            }
            ShrinkToFitText(
                text = k.name, color = ink, fontSize = d.heroServerNameSize,
                minFontSize = d.heroTrafficMinValueSize, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
    }
}


// ------------------------------------------------------------------ Dynamic Island pill

/** One short island state. Long Auto detail never lands here (logcat only). */
@Immutable
internal data class IslandContent(
    val key: String,
    val flagIso: String?,
    val flagEmoji: String?,
    val primary: String,
    val secondary: String?,
    val dot: Color,
    val busy: Boolean = false,
    val showTimer: Boolean = false,
    val secondaryFlagIso: String? = null,
    val secondaryFlagEmoji: String? = null,
    val trailing: String? = null,
    /** Connected but something is wrong: the second line turns amber and is announced. */
    val warning: Boolean = false,
)

/** How long a connected island waits for the exit IP before it says it is unavailable. */
internal const val IslandIpGiveUpMs = 20_000L

/**
 * Island display form of the exit IP:
 * IPv4 "162.35.224.100" -> "162.35.•••.•••" (first two octets only).
 * IPv6 is shown as the real address capped at 20 characters + "…"
 * (e.g. "2a01:4f8:c17:1234:…") instead of hiding it behind bullets;
 * a short IPv6 that fits is shown whole. The full address stays in Details.
 * Leading LRM keeps the address left-to-right inside an RTL island.
 */
internal fun maskIp(ip: String): String? {
    val value = ip.trim()
    if (value.isBlank()) return null
    val parts = value.split(".")
    if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
        return "\u200E${parts[0]}.${parts[1]}.•••.•••"
    }
    if (value.contains(':')) {
        val capped = if (value.length > 20) {
            value.take(20).trimEnd(':') + "\u2026"
        } else {
            value
        }
        return "\u200E$capped"
    }
    return "•••"
}

/**
 * Dynamic Island pill above the orb, centred in a fixed-height reserved slot so
 * morphing between states never shifts the orb or the list. Width springs via
 * animateContentSize, content crossfades/scales. Flag sits at the start side in
 * both RTL and LTR (plain Row order). Tapping cycles the connected variants.
 */
@Composable
internal fun DynamicIslandPill(
    content: IslandContent,
    elapsedSeconds: () -> Long,
    pal: GlassPalette,
    reduced: Boolean,
    /** Null = not tappable (no button role, ripple or focus). */
    onTap: (() -> Unit)?,
) {
    // Same design language as the subscription group cards and the hero state
    // fills: pal.card surface with a subtle state tint (heroFill, 12% over
    // card), hairline/state border, ink primary text, muted secondary.
    // Flat in every glass tier, so Reduce effects needs no special case.
    val fg = pal.ink
    val persian = isPersianLocale()
    // The ticking timer and the ping number stay silent; server changes and warnings are spoken.
    val announcement = if (content.showTimer) {
        listOfNotNull(
            stringResource(R.string.xray_connected),
            content.primary,
            content.trailing?.takeIf { content.warning && !it.contains("ms") },
            content.secondary?.takeIf { content.warning && "•" !in it },
        ).joinToString(". ")
    } else content.primary
    val showDetailsLabel = stringResource(R.string.xray_show_details)
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val widthScale = LocalDensity.current.fontScale.coerceIn(1f, 1.3f)
    val idle = content.dot == pal.muted
    val tint = if (content.dot == pal.navSelected) pal.accent else content.dot
    val fill by animateColorAsState(
        if (idle) pal.card else heroFill(pal, tint),
        tween(if (reduced) 150 else 400, easing = FastOutSlowInEasing), label = "islandFill",
    )
    val borderColor by animateColorAsState(
        if (idle) pal.hairline else content.dot.copy(alpha = 0.35f),
        tween(if (reduced) 150 else 400, easing = FastOutSlowInEasing), label = "islandBorder",
    )
    val islandShape = RoundedCornerShape(26.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 58.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Announce state changes only; the ticking timer and ping stay silent.
        Box(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = announcement
            },
        )
        Row(
            Modifier
                .widthIn(max = 380.dp)
                .glassFocusRing({ onTap != null && focused }, islandShape, pal.focusRing)
                .clip(islandShape)
                .background(fill)
                .border(1.dp, borderColor, islandShape)
                .then(
                    if (onTap != null) {
                        Modifier.clickable(
                            interactionSource = source,
                            indication = rememberGlassIndication(islandShape, pal.dark, reduced),
                            role = Role.Button, onClickLabel = showDetailsLabel, onClick = onTap,
                        )
                    } else Modifier,
                )
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            AnimatedContent(
                modifier = Modifier.weight(1f, fill = false),
                targetState = content,
                // Animate only when the island changes state; new ping/IP text updates in place.
                contentKey = { it.key },
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    val fade = if (reduced) {
                        fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                    } else {
                        fadeIn(tween(200, delayMillis = 90)) togetherWith fadeOut(tween(90))
                    }
                    fade using SizeTransform(clip = false) { _, _ ->
                        if (reduced) tween(150)
                        else spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
                    }
                },
                label = "dynamicIsland",
            ) { c ->
                // A state written in Latin letters lays out exactly as in English.
                val direction = if (persian && !hasPersianLetters(c.primary)) LayoutDirection.Ltr
                else LocalLayoutDirection.current
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    // Fixed width while connected: a late ping or IP never resizes the pill.
                    Row(
                        if (c.showTimer) Modifier.width(272.dp * widthScale) else Modifier,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (c.flagIso != null || c.flagEmoji != null) {
                            FlagTile(c.flagIso, c.flagEmoji, pal, size = 30.dp, width = 36.dp, height = 26.dp, corner = 8.dp)
                            Spacer(Modifier.width(10.dp))
                        } else {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(c.dot))
                            Spacer(Modifier.width(8.dp))
                        }
                        Column(if (c.showTimer) Modifier.weight(1f) else Modifier) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    c.primary, color = fg, fontSize = 13.5.sp,
                                    lineHeight = 20.sp, letterSpacing = islandTracking(c.primary, persian), fontFamily = islandFont(c.primary, persian), fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 240.dp),
                                )
                                if (c.busy) {
                                    Spacer(Modifier.width(2.dp))
                                    IslandBusyDots(heroAmberText(pal), reduced)
                                }
                            }
                            if (!c.secondary.isNullOrBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        c.secondary, color = if (c.warning) heroAmberText(pal) else pal.muted, fontSize = 12.5.sp,
                                        lineHeight = 20.sp, letterSpacing = islandTracking(c.secondary, persian), fontFamily = islandFont(c.secondary, persian),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        // Screen readers skip the mask bullets.
                                        modifier = if ("•" in c.secondary) Modifier.semantics {
                                            contentDescription = c.secondary.replace(".•••", "")
                                        } else Modifier,
                                    )
                                    if (c.secondaryFlagIso != null || c.secondaryFlagEmoji != null) {
                                        Spacer(Modifier.width(7.dp))
                                        FlagTile(
                                            c.secondaryFlagIso, c.secondaryFlagEmoji, pal,
                                            size = 18.dp, width = 20.dp, height = 14.dp, corner = 4.dp,
                                        )
                                    }
                                }
                            }
                        }
                        if (c.showTimer) {
                            Spacer(Modifier.width(10.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    heroElapsed(elapsedSeconds()), color = if (c.dot == pal.amber) heroAmberText(pal) else pal.navSelected,
                                    fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                    lineHeight = 20.sp, fontFamily = islandFont("", persian),
                                    style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
                                )
                                c.trailing?.let {
                                    Text(
                                        it, color = if (c.warning) heroAmberText(pal) else pal.muted, fontSize = 12.sp, maxLines = 1,
                                        lineHeight = 20.sp, fontFamily = islandFont("", persian),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            // Hint that the connected island opens Details.
            if (onTap != null && content.showTimer) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = pal.muted,
                    modifier = Modifier.size(20.dp).rotate(if (rtl) 180f else 0f),
                )
            }
        }
    }
}

/** True when [text] holds Arabic-script letters; digits and Latin do not count. */
private fun hasPersianLetters(text: String): Boolean =
    text.any { it.isLetter() && it in '\u0600'..'\u06FF' }

/** In a Persian UI, Latin-only island text uses the same face as the English UI. */
private fun islandFont(text: String, persian: Boolean): FontFamily? =
    if (persian && !hasPersianLetters(text)) FontFamily.Default else null

/** Persian letters join, so no tracking; Latin text keeps the theme value. */
private fun islandTracking(text: String, persian: Boolean): TextUnit =
    if (persian && hasPersianLetters(text)) 0.sp else TextUnit.Unspecified

/** The "..." working state: three dots breathing in sequence. */
@Composable
private fun IslandBusyDots(color: Color, reduced: Boolean) {
    if (reduced) {
        Text("…", color = color, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        return
    }
    val transition = rememberInfiniteTransition(label = "islandDots")
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { index ->
            val alpha by transition.animateFloat(
                initialValue = 0.25f, targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(420, delayMillis = index * 140),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "islandDot$index",
            )
            Box(
                Modifier.padding(start = 3.dp).size(4.dp).clip(CircleShape)
                    .background(color.copy(alpha = alpha)),
            )
        }
    }
}

// ------------------------------------------------------------------ Auto busy progress (over the stats row)

@Immutable
private class HeroNotice(val text: String, val dot: Color)

/**
 * Busy progress only (selecting / switching / reconnecting). Switch, unavailable and
 * weak-network messages no longer banner on Home: AutoRuntime writes them to logcat. Adds NO height in Compact: drawn over the stats row.
 */
@Composable
private fun rememberHeroNotice(live: AutoStatusUi?, dark: Boolean, pal: GlassPalette): HeroNotice? {
    if (live == null) return null
    val busy = live.phase in BusyPhases ||
            (live.current == null && live.phase in setOf("DISCOVERING", "PROBING", ""))
    if (!busy) return null
    val text = when (live.phase) {
        "FAILOVER" -> stringResource(R.string.xray_switching_server_progress)
        "RECONNECTING" -> stringResource(R.string.xray_reconnecting_progress)
        "NETWORK_CHANGED", "REVALIDATE" -> stringResource(R.string.xray_network_changed_re_checking_servers)
        "SELECTING" -> stringResource(R.string.xray_choosing_the_best_server)
        else -> stringResource(R.string.xray_checking_servers_progress)
    }
    return HeroNotice(text, pal.amber)
}

@Composable
private fun HeroNoticeView(n: HeroNotice, pal: GlassPalette, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
            color = n.dot, trackColor = pal.ink.copy(alpha = 0.12f),
        )
        Spacer(Modifier.height(6.dp))
        Text(n.text, color = pal.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Details sheet for the running connection: location + ping and Check IP (moved off the
 * Home bar), Auto's live quality metrics as ONE combined card, and the Auto log
 * (switch / unavailable / weak-network events, newest first).
 */
@Composable
internal fun XrayDetailsSheetContent(
    live: AutoStatusUi?,
    dark: Boolean,
    nodeRemarks: String?,
    pingMs: String?,
    isPinging: Boolean,
    pingFailed: Boolean,
    onCheckPing: () -> Unit,
    exitIp: String,
    isCheckingIp: Boolean,
    onCheckIp: () -> Unit,
    downloadSpeedBps: Long = 0L,
    uploadSpeedBps: Long = 0L,
) {
    val pal = glassPalette(dark)
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current).get(0) ?: Locale.US

    val parsed = remember(nodeRemarks) { nodeRemarks?.let { parseRemarks(it) } }
    val ipInfo = remember(exitIp) { parseHeroIp(exitIp) }
    // Server country (parsed from the config name) and exit-IP country are
    // separate rows: they often differ and one "Location" row was misleading.
    val unknown = stringResource(R.string.xray_unknown)
    val serverCountryValue = buildString {
        parsed?.emoji?.takeIf { it.isNotBlank() }?.let { append(it).append(" ") }
        append(parsed?.iso?.let { countryName(it, locale) ?: it } ?: unknown)
    }
    val exitCountryValue = when {
        ipInfo.countryCode != null -> buildString {
            ipInfo.flag.takeIf { it.isNotBlank() }?.let { append(it).append(" ") }
            append(countryName(ipInfo.countryCode, locale) ?: ipInfo.countryCode)
        }
        isCheckingIp -> stringResource(R.string.xray_checking)
        else -> unknown
    }
    val pingValue = when {
        isPinging -> stringResource(R.string.xray_checking)
        pingFailed -> stringResource(R.string.xray_ping_failed)
        !pingMs.isNullOrBlank() -> "$pingMs ms"
        else -> stringResource(R.string.xray_check_ping)
    }
    val serverName = parsed?.title?.takeIf { it.isNotBlank() }
    val ipKnown = !isCheckingIp && ipInfo.ip.isNotBlank()
    val ipValue = when {
        isCheckingIp -> stringResource(R.string.xray_checking)
        exitIp.isBlank() -> stringResource(R.string.xray_check_ip)
        else -> ipInfo.ip
    }
    val context = LocalContext.current
    val copiedMessage = stringResource(R.string.xray_ip_copied)
    val copyIp: () -> Unit = {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("IP", ipInfo.ip))
        // Android 13+ shows its own "copied" confirmation.
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        // Height cap and scrolling come from the sheet (SheetBoundedScroll).
        Modifier.fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            if (live != null) stringResource(R.string.xray_auto_details)
            else stringResource(R.string.xray_connection_details),
            color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        )
        serverName?.let {
            HeroDetailMetric(stringResource(R.string.xray_server), it, pal, stacked = true)
        }
        HeroDetailMetric(stringResource(R.string.xray_server_country), serverCountryValue, pal)
        HeroDetailMetric(stringResource(R.string.xray_exit_ip_country), exitCountryValue, pal)
        HeroDetailMetric(
            stringResource(R.string.xray_ping), pingValue, pal,
            onClick = if (isPinging) null else onCheckPing,
            busy = isPinging,
            error = pingFailed && !isPinging,
        )
        HeroDetailMetric(
            stringResource(R.string.xray_speed),
            "↓ ${formatSpeed(downloadSpeedBps)}   ↑ ${formatSpeed(uploadSpeedBps)}", pal,
            ltr = true,
        )
        HeroDetailMetric(
            stringResource(R.string.xray_ip_address), ipValue, pal,
            onClick = onCheckIp,
            onLongClick = if (ipKnown) copyIp else null,
            longClickLabel = stringResource(R.string.xray_copy_ip),
            ltr = ipKnown,
            busy = isCheckingIp,
        )
        live?.let { auto ->
            val health = when (auto.health) {
                "EXCELLENT" -> stringResource(R.string.xray_excellent)
                "GOOD" -> stringResource(R.string.xray_good)
                "FAIR" -> stringResource(R.string.xray_fair)
                "POOR" -> stringResource(R.string.xray_poor)
                "DOWN" -> stringResource(R.string.xray_down)
                else -> stringResource(R.string.xray_checking)
            }
            // Status / Jitter / Loss / Healthy servers: ONE card row, four columns.
            val shape = RoundedCornerShape(22.dp)
            Row(
                Modifier.fillMaxWidth()
                    .clip(shape)
                    .background(pal.card)
                    .border(1.dp, pal.hairline, shape)
                    .padding(horizontal = 8.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeroDetailColumn(stringResource(R.string.xray_status), health, pal, Modifier.weight(1.15f))
                HeroDetailDivider(pal)
                HeroDetailColumn(
                    stringResource(R.string.xray_jitter),
                    auto.jitterMs?.let { "$it ms" } ?: "—", pal, Modifier.weight(1f),
                )
                HeroDetailDivider(pal)
                HeroDetailColumn(
                    stringResource(R.string.xray_loss),
                    auto.lossPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—",
                    pal, Modifier.weight(0.85f),
                )
                HeroDetailDivider(pal)
                HeroDetailColumn(
                    stringResource(R.string.xray_healthy),
                    "${auto.healthyNodes}/${auto.poolSize}", pal, Modifier.weight(0.85f),
                )
            }
            auto.standby?.takeIf { it.isNotBlank() }?.let {
                HeroDetailMetric(stringResource(R.string.xray_standby), it, pal)
            }
        }
    }
}

@Composable
private fun HeroDetailColumn(label: String, value: String, pal: GlassPalette, modifier: Modifier) {
    Column(modifier.padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label, color = pal.muted, fontSize = 11.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            value, color = pal.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun HeroDetailDivider(pal: GlassPalette) {
    Box(Modifier.width(1.dp).height(36.dp).background(pal.hairline))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroDetailMetric(
    label: String,
    value: String,
    pal: GlassPalette,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    stacked: Boolean = false,
    ltr: Boolean = false,
    busy: Boolean = false,
    error: Boolean = false,
) {
    val shape = RoundedCornerShape(22.dp)
    val reduced = rememberReducedMotion()
    // Large text: label above value, so neither gets squeezed.
    val vertical = stacked || LocalDensity.current.fontScale > 1.3f
    val container = Modifier
        .fillMaxWidth()
        .heightIn(min = 52.dp)
        .clip(shape)
        .background(pal.card)
        .border(1.dp, pal.hairline, shape)
        .then(
            if (onClick != null) Modifier.combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = rememberGlassIndication(shape, pal.dark, reduced),
                role = Role.Button,
                onLongClickLabel = longClickLabel.takeIf { onLongClick != null },
                onLongClick = onLongClick,
                onClick = onClick,
            ) else Modifier,
        )
        .semantics(mergeDescendants = true) {}
        .padding(horizontal = 16.dp, vertical = 13.dp)

    val labelText: @Composable () -> Unit = {
        Text(label, color = pal.muted, fontSize = 13.sp, maxLines = 1)
    }
    val valueText: @Composable (Modifier) -> Unit = { modifier ->
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            if (busy && !reduced) {
                CircularProgressIndicator(Modifier.size(14.dp), color = pal.muted, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                value, color = if (error) pal.danger else pal.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = if (ltr) LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                else LocalTextStyle.current,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (onClick != null) {
                Spacer(Modifier.width(6.dp))
                Text(
                    if (LocalLayoutDirection.current == LayoutDirection.Rtl) "\u2039" else "\u203A",
                    color = pal.muted, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    if (vertical) {
        Column(container, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            labelText()
            valueText(Modifier.fillMaxWidth())
        }
    } else {
        Row(container, verticalAlignment = Alignment.CenterVertically) {
            labelText()
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                valueText(Modifier)
            }
        }
    }
}
