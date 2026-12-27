package com.v2ray.ang.ui.xray

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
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
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.compose.isPersianLocale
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
import com.v2ray.ang.ui.main.SWITCH_BANNER_MS
import kotlinx.coroutines.delay
import java.util.Locale

// Layout sizes (row heights, gaps, text sizes, route strip height) come from LocalXrayDimens (XrayWindowMode.kt).
// Every row still has a fixed height, so the card is the same size in every state of one mode.

/** The "Details" link color: accent on dark, the deeper navSelected green on light. */
private fun heroDetailsColor(dark: Boolean): Color = glassPalette(dark).navSelected

/** Amber for TEXT: pal.amber on dark, amber pulled toward ink on light so it keeps 4.5:1 on the pale tints. */
private fun heroAmberText(pal: GlassPalette): Color =
    if (pal.dark) pal.amber else lerp(pal.amber, pal.ink, 0.5f)

private enum class Line1State { CUSTOM, TESTING, CONNECTING, DISCONNECTING, SUCCESS, FAILED, CONNECT_FAILED, CONNECTED, IDLE }

/** "(DE) 162.35.224.100" -> flag emoji + "DE" + ip. Same format the old pill parsed. */
private data class HeroIp(val flag: String, val ip: String, val countryCode: String?)

private val ExitIpRegex = Regex("""^\(([A-Z]{2})\)\s*(.+)$""")

private fun parseHeroIp(exitIp: String): HeroIp {
    if (exitIp.isBlank()) return HeroIp("", "", null)
    val m = ExitIpRegex.find(exitIp.trim()) ?: return HeroIp("", exitIp, null)
    val cc = m.groupValues[1]
    val flag = cc.map { Character.toChars(0x1F1E6 + (it - 'A')).concatToString() }.joinToString("")
    return HeroIp(flag, m.groupValues[2], cc)
}

/** Localized country name for an ISO code, or null when the platform only knows the code. */
private fun countryName(iso: String, locale: Locale): String? {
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
private fun compactTrafficString(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < mb.toLong() -> "${kotlin.math.round(bytes / kb).toLong()} KB"
        bytes < gb.toLong() -> String.format(Locale.ROOT, "%.1f MB", bytes / mb)
        else -> String.format(Locale.ROOT, "%.1f GB", bytes / gb)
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
        downloadText = if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact)
            compactTrafficString(ui.totalDownloadBytes) else ui.totalDownloadBytes.toTrafficString(),
        uploadText = if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact)
            compactTrafficString(ui.totalUploadBytes) else ui.totalUploadBytes.toTrafficString(),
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
    val persian = isPersianLocale()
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
    fun t(en: String, fa: String) = if (persian) fa else en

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
        Line1State.CONNECTED -> t("Connected", "متصل") // HeroTitle shows the ticking version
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
            ?: if (live != null) t("Selecting…", "در حال انتخاب…") else "—"
    }
    val latencyText: String? = when {
        live != null -> live.latencyMs?.toString()
        showAutoTile -> null
        else -> hero.lastPingMs ?: i.savedDelayMs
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

    // Header (tap: connect / ping test). Normal / Landscape: first child of the card body (as before).
    // Compact: pinned ABOVE the scrolling slot, so the status never scrolls out of view.
    val headerBlock: @Composable () -> Unit = {
        // ---------------- header (tap: connect / ping test)
        Column(
            Modifier.fillMaxWidth().height(d.heroHeaderHeight * fs)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    role = Role.Button, onClick = { hero.onStatusTap() },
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
                            autoSelected && live != null -> t("Auto  ·  Current server", "خودکار  ·  سرور فعلی")
                            autoSelected -> stringResource(R.string.hero_auto_best)
                            connected -> t("Current server", "سرور فعلی")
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
                                        if (autoSelected) t("Auto", "خودکار") else null,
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
                            if (live != null) {
                                val source = remember { MutableInteractionSource() }
                                val indication = rememberGlassIndication(RoundedCornerShape(10.dp), dark, reduced)
                                Text(
                                    t("Details", "جزئیات"), color = heroDetailsColor(dark), fontSize = d.heroCaptionSize,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(
                                            interactionSource = source, indication = indication,
                                            role = Role.Button, onClick = onDetails,
                                        )
                                        // Extra room on the start side only: a wider tap target, text still flush to the edge.
                                        .then(
                                            if (d.compactHero) {
                                                // Short label row: the link fills the whole row height instead of adding padding.
                                                Modifier.fillMaxHeight().padding(start = 16.dp)
                                                    .wrapContentHeight(Alignment.CenterVertically)
                                            } else Modifier.padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
                                        ),
                                )
                            }
                        }

                    }

                    // server row
                    Row(
                        Modifier.fillMaxWidth().height(d.heroServerRowHeight * fs)
                            .clip(RoundedCornerShape(d.heroServerRowCorner))
                            .then(
                                if (compactSinglePane && live != null) Modifier.clickable(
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
                            if (compactSinglePane && live != null && windowWidthDp >= d.heroVeryNarrowWindowWidth) {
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
                    val notice = rememberHeroNotice(live, persian, dark, pal)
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
                            reduced = reduced || !started, onCheckIp = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCheckIp()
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
) {
    val text = if (state == Line1State.CONNECTED) {
        stringResource(R.string.connection_pill_connected_elapsed, heroElapsed(hero.elapsedSeconds))
    } else baseText
    Box(
        modifier.fillMaxWidth().semantics {
            if (state == Line1State.CONNECT_FAILED) liveRegion = LiveRegionMode.Polite
        },
    ) {
        if (LocalXrayLayoutMode.current == XrayLayoutMode.Compact) {
            ShrinkToFitText(
                text = text, color = color, fontSize = size, minFontSize = LocalXrayDimens.current.heroTrafficMinValueSize,
                fontWeight = FontWeight.Bold, modifier = Modifier.fillMaxWidth(),
            )
        } else {
            CrossfadeText(
                state = PillTextState(state, text, color),
                fontSize = size, fontWeight = FontWeight.Bold, textAlign = TextAlign.Start,
                tabularNums = true,
            )
        }
    }
}

// ------------------------------------------------------------------ stats row

/**
 * Normal / Landscape: the original row, untouched. Compact: the three subtitles ("Download", "Upload",
 * "Tap to check") are shown only if ALL of them fit their cell, otherwise all are hidden together, and the
 * row then shrinks to [shortHeight] so no empty gap is left above the connect button.
 */
@Composable
private fun HeroStatsRow(
    i: HeroInputs,
    running: Boolean,
    noticeActive: Boolean,
    pal: GlassPalette,
    dark: Boolean,
    reduced: Boolean,
    onCheckIp: () -> Unit,
    modifier: Modifier,
    showSubtitles: Boolean = true,
    fullHeight: Dp = 60.dp,
    shortHeight: Dp = 36.dp,
) {
    if (LocalXrayLayoutMode.current != XrayLayoutMode.Compact) {
        HeroStatsRowBody(i, running, noticeActive, pal, dark, reduced, onCheckIp, modifier, showSubtitles)
    } else {
        val dimens = LocalXrayDimens.current
        val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
        val veryNarrow = windowWidthDp < dimens.heroVeryNarrowWindowWidth
        val downloadLabel = stringResource(R.string.connection_pill_stat_download)
        val uploadLabel = stringResource(R.string.connection_pill_stat_upload)
        val ipInfo = remember(i.exitIp) { parseHeroIp(i.exitIp) }
        val ipLabel = when {
            i.isCheckingIp -> stringResource(R.string.connection_pill_ip_address_label)
            i.exitIp.isNotBlank() && ipInfo.countryCode != null -> "${ipInfo.flag} ${ipInfo.countryCode}"
            i.exitIp.isNotBlank() -> ""
            else -> if (veryNarrow) "" else stringResource(R.string.connection_pill_tap_to_check)
        }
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
                textWidth(ipLabel) <= cellWidth(weightIp)
            HeroStatsRowBody(
                i, running, noticeActive, pal, dark, reduced, onCheckIp,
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
    onCheckIp: () -> Unit,
    modifier: Modifier,
    showSubtitles: Boolean = true,
) {
    val ipInfo = remember(i.exitIp) { parseHeroIp(i.exitIp) }
    val dimens = LocalXrayDimens.current
    val compact = LocalXrayLayoutMode.current == XrayLayoutMode.Compact
    val windowWidthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val veryNarrow = compact && windowWidthDp < dimens.heroVeryNarrowWindowWidth
    val checking = i.isCheckingIp
    val ipShown = i.exitIp.isNotBlank() && !checking
    val ipValue = when {
        checking -> stringResource(R.string.connection_pill_checking_ip)
        veryNarrow -> "IP"
        i.exitIp.isNotBlank() -> ipInfo.ip
        else -> stringResource(R.string.connection_pill_check_ip)
    }
    val ipLabel = when {
        checking -> stringResource(R.string.connection_pill_ip_address_label)
        i.exitIp.isNotBlank() && ipInfo.countryCode != null -> "${ipInfo.flag} ${ipInfo.countryCode}"
        i.exitIp.isNotBlank() -> ""
        else -> if (veryNarrow) "" else stringResource(R.string.connection_pill_tap_to_check)
    }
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
        val ipSource = remember { MutableInteractionSource() }
        val ipShape = RoundedCornerShape(16.dp)
        val ipIndication = rememberGlassIndication(ipShape, dark, reduced)
        Column(
            Modifier.weight(if (veryNarrow) dimens.heroNarrowIpWeight else 1f).fillMaxHeight()
                .graphicsLayer { alpha = if (running) 1f else 0.55f }
                .clip(ipShape)
                .clickable(
                    interactionSource = ipSource, indication = ipIndication,
                    enabled = !checking && running && !noticeActive, role = Role.Button,
                    onClick = onCheckIp,
                )
                .padding(horizontal = dimens.heroTrafficCellHorizontalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (checking) {
                    GlassSpinner(pal.muted, reduced, 14.dp, 2f)
                    Spacer(Modifier.width(6.dp))
                }
                if (compact) {
                    ShrinkToFitText(
                        text = ipValue, color = pal.ink,
                        fontSize = if (!ipShown) dimens.heroIpPromptSize else dimens.heroIpAddressSize,
                        minFontSize = dimens.heroIpMinValueSize,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    CrossfadeText(
                        state = PillTextState(ipValue, ipValue, pal.ink),
                        fontSize = when {
                            !ipShown -> 18.sp
                            ipValue.length > 15 -> 12.sp
                            else -> 15.sp
                        },
                        fontWeight = FontWeight.Bold,
                        letterSpacing = if (ipShown) (-0.2).sp else 0.sp,
                    )
                }
            }
            if (showSubtitles) {
                CrossfadeText(
                    state = PillTextState(ipLabel, ipLabel, if (ipLabel.isNotEmpty()) pal.muted else Color.Transparent),
                    fontSize = LocalXrayDimens.current.heroSmallSize, fontWeight = FontWeight.Normal,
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

// ------------------------------------------------------------------ Auto notices (over the stats row)

private enum class NoticeKind { SWITCH, DEGRADED, BUSY }

@Immutable
private class HeroNotice(val kind: NoticeKind, val text: String, val dot: Color)

/**
 * The single highest-priority Auto notice, or null: switch/failover banner > weak network > busy progress.
 * The 8-second banner timing is the same as before. Adds NO height: the card draws it over the stats row.
 */
@Composable
private fun rememberHeroNotice(live: AutoStatusUi?, fa: Boolean, dark: Boolean, pal: GlassPalette): HeroNotice? {
    fun t(en: String, faText: String) = if (fa) faText else en
    val switchMs = live?.lastSwitchWallMs ?: 0L
    var showSwitch by remember(switchMs) {
        mutableStateOf(switchMs > 0 && System.currentTimeMillis() - switchMs < SWITCH_BANNER_MS)
    }
    LaunchedEffect(switchMs) {
        if (showSwitch) {
            delay((SWITCH_BANNER_MS - (System.currentTimeMillis() - switchMs)).coerceAtLeast(0L))
            showSwitch = false
        }
    }
    if (live == null) return null
    if (showSwitch) {
        val failover = live.lastSwitchKind == "FAILOVER"
        return HeroNotice(
            NoticeKind.SWITCH,
            if (failover)
                t("${live.lastSwitchFrom ?: "?"} became unavailable. Switched to ${live.lastSwitchTo ?: "?"}.",
                    "${live.lastSwitchFrom ?: "?"} در دسترس نبود. به ${live.lastSwitchTo ?: "?"} تغییر کرد.")
            else t("Switched to ${live.lastSwitchTo ?: "?"}.", "به ${live.lastSwitchTo ?: "?"} تغییر کرد."),
            if (failover) pal.amber else heroDetailsColor(dark),
        )
    }
    if (live.networkDegraded) {
        return HeroNotice(
            NoticeKind.DEGRADED,
            t("Your network is weak - Auto keeps the current server while it recovers.",
                "شبکهٔ شما ضعیف است - Auto تا بهبود شبکه سرور فعلی را نگه می‌دارد."),
            pal.amber,
        )
    }
    val busy = live.phase in BusyPhases ||
            (live.current == null && live.phase in setOf("DISCOVERING", "PROBING", ""))
    if (busy) {
        val text = when (live.phase) {
            "FAILOVER" -> t("Switching server…", "در حال تغییر سرور…")
            "RECONNECTING" -> t("Reconnecting…", "در حال اتصال مجدد…")
            "NETWORK_CHANGED", "REVALIDATE" -> t("Network changed - re-checking servers…", "شبکه تغییر کرد - بررسی دوبارهٔ سرورها…")
            "SELECTING" -> t("Choosing the best server…", "در حال انتخاب بهترین سرور…")
            else -> t("Checking servers…", "در حال بررسی سرورها…")
        }
        return HeroNotice(NoticeKind.BUSY, text, pal.amber)
    }
    return null
}

@Composable
private fun HeroNoticeView(n: HeroNotice, pal: GlassPalette, modifier: Modifier) {
    when (n.kind) {
        NoticeKind.BUSY -> Column(modifier, verticalArrangement = Arrangement.Center) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = n.dot, trackColor = pal.ink.copy(alpha = 0.12f),
            )
            Spacer(Modifier.height(6.dp))
            Text(n.text, color = pal.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        else -> Row(
            modifier.clip(RoundedCornerShape(14.dp)).background(pal.ink.copy(alpha = 0.06f))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(6.dp).background(n.dot, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(
                n.text, color = pal.ink, fontSize = 12.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Clean technical sheet for Auto's live quality metrics. These values intentionally stay out of
 * the hero card and are shown only after the user taps its Details link.
 */
@Composable
internal fun XrayDetailsSheetContent(live: AutoStatusUi, dark: Boolean) {
    val pal = glassPalette(dark)
    val persian = isPersianLocale()
    fun t(en: String, fa: String) = if (persian) fa else en
    val health = when (live.health) {
        "EXCELLENT" -> t("Excellent", "عالی")
        "GOOD" -> t("Good", "خوب")
        "FAIR" -> t("Fair", "متوسط")
        "POOR" -> t("Poor", "ضعیف")
        "DOWN" -> t("Down", "قطع")
        else -> t("Checking…", "در حال بررسی…")
    }
    val jitter = live.jitterMs?.let { "$it ms" } ?: "—"
    val loss = live.lossPercent?.let { String.format(Locale.US, "%.1f%%", it) } ?: "—"
    val healthy = "${live.healthyNodes}/${live.poolSize}"

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            t("Auto details", "جزئیات اتصال خودکار"),
            color = pal.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
        )
        HeroDetailMetric(t("Status", "وضعیت"), health, pal)
        HeroDetailMetric(t("Jitter", "جیتر"), jitter, pal)
        HeroDetailMetric(t("Loss", "از دست رفتن بسته‌ها"), loss, pal)
        HeroDetailMetric(t("Healthy servers", "سرورهای سالم"), healthy, pal)
        live.standby?.takeIf { it.isNotBlank() }?.let {
            HeroDetailMetric(t("Standby", "آماده‌به‌کار"), it, pal)
        }
    }
}

@Composable
private fun HeroDetailMetric(label: String, value: String, pal: GlassPalette) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(pal.card)
            .border(1.dp, pal.hairline, shape)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = pal.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        Text(value, color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}