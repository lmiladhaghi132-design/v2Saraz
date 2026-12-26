package com.v2ray.ang.ui.xray

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.LiquidGlassState
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.main.MainAction
import com.v2ray.ang.ui.main.MainViewModel

/**
 * Floating mini connect bar, docked above the bottom navigation. Shown by XrayScreen only while
 * the hero card (and its Connect button) is scrolled off-screen in a long server list, so the
 * user never has to scroll back to the top to Connect / Disconnect / Cancel.
 *
 * The action button is the very same [HeroConnectButton] as the hero card (same state mapping,
 * same per-state colors for dark/light, same glass/reduce treatment), just narrower. The bar
 * surface is the solid card token in both glass and reduce modes, matching the server rows.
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
    val pal = glassPalette(dark)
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

    val shape = RoundedCornerShape(28.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            // No drop shadow: it costs a full offscreen blur pass on every frame the list
            // scrolls under the bar. The hairline border keeps the bar defined on its own.
            .background(pal.card, shape)
            .border(1.dp, pal.hairline, shape)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .semantics { contentDescription = "$serverName. $detailText" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = serverName,
                color = pal.ink,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = detailText,
                color = pal.muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
            modifier = Modifier.width(140.dp),
            height = 52.dp,
            fillWidth = false,
            // No button shadow inside the floating bar either (see bar surface above).
            showShadow = false,
        )
    }
}
