package com.v2ray.ang.ui.xray

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.LiquidGlassState
import com.v2ray.ang.ui.main.MainAction
import com.v2ray.ang.ui.main.MainViewModel

/**
 * Floating Connect button, docked above the bottom navigation at the end side. Shown by
 * XrayScreen only while the hero card (and its Connect button) is scrolled off-screen in a
 * long server list, so the user never has to scroll back to the top to Connect / Disconnect /
 * Cancel.
 *
 * Just the button, no bar surface and no server/status text: the very same [HeroConnectButton]
 * as the hero card (same state mapping, same per-state colors for dark/light, same glass/reduce
 * treatment), narrower and without shadow. The selected server and status are still passed as
 * accessibility state text for screen readers.
 */
@Composable
internal fun XrayMiniConnectBar(
    hero: XrayHeroState,
    mainViewModel: MainViewModel,
    glass: LiquidGlassState,
    tier: GlassTier,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val ui by mainViewModel.uiState.collectAsStateWithLifecycle()
    val persian = isPersianLocale()
    val selectedGuid = ui.selectedGuid
    val selectedProfile = remember(selectedGuid) { selectedGuid?.let { MmkvManager.decodeServerConfig(it) } }
    val autoSelected = remember(selectedProfile) {
        selectedProfile?.let { AutoGroupManager.isAutoManaged(it) } == true
    }
    val savedDelay = remember(selectedGuid, ui.pingResultRequestId, ui.isTesting) {
        selectedGuid?.let { MmkvManager.decodeServerAffiliationInfo(it)?.testDelayMillis }
            ?.takeIf { it > 0L }
    }

    val running = hero.effectiveRunning
    val failed = hero.connectFailed && !running
    // Same state -> button mapping as HeroCardBody; keep the two in sync.
    val kind = when {
        hero.isDisconnecting -> HeroButtonKind.DISCONNECTING
        hero.isConnecting -> HeroButtonKind.CONNECTING
        ui.isTesting && !running -> HeroButtonKind.TESTING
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
    val statusText = when {
        hero.isConnecting -> stringResource(R.string.connection_pill_connecting)
        hero.isDisconnecting -> stringResource(R.string.connection_pill_disconnecting)
        ui.isTesting && !running -> stringResource(R.string.connection_test_testing)
        running -> if (persian) "متصل" else "Connected"
        failed -> stringResource(R.string.hero_connect_failed_title)
        else -> stringResource(R.string.connection_not_connected)
    }
    val serverName = when {
        autoSelected -> "Auto"
        !selectedProfile?.remarks.isNullOrBlank() -> selectedProfile!!.remarks
        else -> "—"
    }
    val detailText = listOfNotNull(
        statusText,
        savedDelay?.let { "$it ms" },
    ).joinToString(" · ")

    HeroConnectButton(
        kind = kind,
        label = buttonLabel,
        onClick = {
            when (kind) {
                HeroButtonKind.CONNECTING -> hero.cancelConnecting()
                HeroButtonKind.TESTING -> mainViewModel.onAction(MainAction.CancelTesting)
                else -> hero.requestToggle()
            }
        },
        glass = glass,
        tier = tier,
        dark = dark,
        contentDescription = stringResource(R.string.connection_pill_toggle_description),
        stateText = "$serverName. $detailText",
        modifier = modifier.width(168.dp),
        height = 52.dp,
        fillWidth = false,
        // No shadow: it costs a full offscreen blur pass on every frame the list scrolls
        // under the floating button.
        showShadow = false,
        // Glass: translucent state tint/gradient over the Prismal backdrop, like the
        // bottom nav. Flat solid fallback on API 24 / reduce effects.
        floatingGlass = true,
    )
}
