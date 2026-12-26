package com.v2ray.ang.ui.xray

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.core.auto.runtime.AutoStatusUi
import com.v2ray.ang.ui.glass.GlassTier
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.main.MainAction

/*
 * Android Studio previews of the hero card in every state.
 *
 * Each group function below expands into 8 previews: dark/light x LTR(en)/RTL(fa) x font scale 1.0/1.3.
 * Compare the cards in one preview: they must all have the same height. Groups:
 *   A: idle manual, idle Auto, connecting manual, connecting Auto
 *   B: connected manual, connected Auto, Auto + weak network, Auto + switch banner
 *   C: ping testing, ping failed, connect failed (manual, Auto), no config selected
 */
@Preview(name = "dark en 1.0", widthDp = 360, heightDp = 2600, fontScale = 1.0f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "dark en 1.3", widthDp = 360, heightDp = 2600, fontScale = 1.3f, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "dark fa 1.0", widthDp = 360, heightDp = 2600, fontScale = 1.0f, locale = "fa", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "dark fa 1.3", widthDp = 360, heightDp = 2600, fontScale = 1.3f, locale = "fa", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "light en 1.0", widthDp = 360, heightDp = 2600, fontScale = 1.0f, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "light en 1.3", widthDp = 360, heightDp = 2600, fontScale = 1.3f, uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "light fa 1.0", widthDp = 360, heightDp = 2600, fontScale = 1.0f, locale = "fa", uiMode = Configuration.UI_MODE_NIGHT_NO)
@Preview(name = "light fa 1.3", widthDp = 360, heightDp = 2600, fontScale = 1.3f, locale = "fa", uiMode = Configuration.UI_MODE_NIGHT_NO)
private annotation class HeroPreviewVariants

private const val GERMANY = "🇩🇪 Germany | gRPC"
private const val ITALY = "🇮🇹 Italy"

private val SampleLive = AutoStatusUi(
    phase = "MONITORING", current = GERMANY, latencyMs = 96, health = "GOOD", healthyNodes = 5, poolSize = 6,
)

/** A throwaway [XrayHeroState]; the real one needs a view model and a screen. */
@Composable
private fun previewHero(
    running: Boolean = false,
    canConnect: Boolean = true,
    configure: XrayHeroState.() -> Unit = {},
): XrayHeroState {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    return remember {
        XrayHeroState(
            scope, haptic,
            mutableStateOf(running), mutableStateOf(canConnect),
            mutableStateOf(0L), mutableStateOf(""),
            mutableStateOf<(MainAction) -> Unit>({}),
            mutableStateOf(0L), mutableStateOf(0L), mutableStateOf(0L),
        ).apply { elapsedSeconds = 1634; configure() }
    }
}

@Composable
private fun PreviewCase(name: String, dark: Boolean, content: @Composable () -> Unit) {
    val pal = glassPalette(dark)
    Text(name, color = pal.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
    content()
}

@Composable
private fun PreviewGroup(content: @Composable (dark: Boolean) -> Unit) {
    val dark = isSystemInDarkTheme()
    Column(
        Modifier.background(glassPalette(dark).background).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content(dark) }
}

@Composable
private fun Card(hero: XrayHeroState, inputs: HeroInputs, dark: Boolean) =
    HeroCardBody(hero, inputs, GlassTier.C, dark, onCheckIp = {}, onDetails = {})

private val Manual = HeroInputs(selectedGuid = "g1", selectedRemarks = ITALY, savedDelayMs = "137")
private val AutoIdle = HeroInputs(selectedGuid = "auto", selectedRemarks = "Auto", autoSelected = true)
private val ManualLive = Manual.copy(downloadText = "501.1 KB", uploadText = "1.2 MB")
private fun autoLive(live: AutoStatusUi) = AutoIdle.copy(live = live, downloadText = "24.7 MB", uploadText = "3.4 MB")

@HeroPreviewVariants
@Composable
private fun HeroGroupA() = PreviewGroup { dark ->
    PreviewCase("idle manual", dark) { Card(previewHero(), Manual, dark) }
    PreviewCase("idle Auto", dark) { Card(previewHero(), AutoIdle, dark) }
    PreviewCase("connecting manual", dark) { Card(previewHero { optimisticRunning = true }, Manual, dark) }
    PreviewCase("connecting Auto", dark) { Card(previewHero { optimisticRunning = true }, AutoIdle, dark) }
}

@HeroPreviewVariants
@Composable
private fun HeroGroupB() = PreviewGroup { dark ->
    PreviewCase("connected manual", dark) {
        Card(previewHero(running = true) { lastPingMs = "96" }, ManualLive.copy(exitIp = "(DE) 162.35.224.100"), dark)
    }
    PreviewCase("connected Auto", dark) { Card(previewHero(running = true), autoLive(SampleLive), dark) }
    PreviewCase("Auto + weak network notice", dark) {
        Card(previewHero(running = true), autoLive(SampleLive.copy(networkDegraded = true)), dark)
    }
    PreviewCase("Auto + switch banner", dark) {
        Card(
            previewHero(running = true),
            autoLive(
                SampleLive.copy(
                    lastSwitchWallMs = System.currentTimeMillis(), lastSwitchKind = "FAILOVER",
                    lastSwitchFrom = "Italy", lastSwitchTo = "Germany",
                ),
            ),
            dark,
        )
    }
}

@HeroPreviewVariants
@Composable
private fun HeroGroupC() = PreviewGroup { dark ->
    PreviewCase("ping testing", dark) { Card(previewHero(running = true) { isPinging = true }, ManualLive, dark) }
    PreviewCase("ping failed", dark) {
        Card(previewHero(running = true) { pingOutcome = HeroPingOutcome.FAILED }, ManualLive, dark)
    }
    PreviewCase("connect failed manual", dark) { Card(previewHero { connectFailed = true }, Manual, dark) }
    PreviewCase("connect failed Auto", dark) { Card(previewHero { connectFailed = true }, AutoIdle, dark) }
    PreviewCase("no config selected", dark) { Card(previewHero(canConnect = false), HeroInputs(), dark) }
}

/**
 * Responsive layout smoke preview. This is intentionally a preview harness (not a second screen
 * implementation): it uses the real XrayDimens and HeroCardBody, with placeholder server rows.
 */
@Composable
private fun XrayResponsiveWindowPreview() {
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val mode = xrayLayoutModeFor(
        configuration.screenWidthDp.toFloat(),
        configuration.screenHeightDp.toFloat(),
    )
    val useTwoPane = xrayUsesTwoPane(mode, configuration.screenWidthDp.toFloat())
    val dimens = xrayDimensFor(mode)
    val dark = isSystemInDarkTheme()
    val hero = previewHero(running = true) { lastPingMs = "96" }
    androidx.compose.runtime.CompositionLocalProvider(
        LocalXrayLayoutMode provides mode,
        LocalXrayDimens provides dimens,
    ) {
        androidx.compose.foundation.layout.Row(
            Modifier
                .fillMaxSize()
                .background(glassPalette(dark).background)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (mode != XrayLayoutMode.Normal) {
                Column(
                    Modifier
                        .width(56.dp)
                        .background(glassPalette(dark).card, RoundedCornerShape(20.dp))
                        .padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(4) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .background(glassPalette(dark).background, RoundedCornerShape(12.dp)),
                        )
                    }
                }
            }
            Column(
                Modifier.weight(1f).fillMaxSize().then(
                    if (!useTwoPane) Modifier.verticalScroll(
                        androidx.compose.foundation.rememberScrollState(),
                    ) else Modifier
                ),
            ) {
                Text(
                    "v2Saraz   ·   ${mode.name}",
                    color = glassPalette(dark).ink,
                    fontSize = dimens.headerTitleSize,
                    maxLines = 1,
                )
                if (!useTwoPane) {
                    Card(hero, ManualLive, dark)
                    PreviewServerRows(dark)
                } else {
                    androidx.compose.foundation.layout.Row(
                        Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(dimens.listGap),
                    ) {
                        Column(
                            Modifier
                                .fillMaxHeight()
                                .weight(0.43f)
                                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                        ) { Card(hero, ManualLive, dark) }
                        Column(
                            Modifier
                                .fillMaxHeight()
                                .weight(0.57f)
                                .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(dimens.serverRowGap),
                        ) {
                            Text("Servers", color = glassPalette(dark).ink)
                            PreviewServerRows(dark)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewServerRows(dark: Boolean) {
    val pal = glassPalette(dark)
    repeat(5) { index ->
        androidx.compose.foundation.layout.Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 3.dp)
                .background(pal.card, RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text("🇩🇪  Server ${index + 1}", color = pal.ink, modifier = Modifier.weight(1f), maxLines = 1)
            Text("${42 + index * 8} ms", color = pal.muted, maxLines = 1)
        }
    }
}

@Preview(name = "Portrait 411x891", widthDp = 411, heightDp = 891)
@Composable
private fun PreviewPortrait411x891() = XrayResponsiveWindowPreview()

@Preview(name = "Landscape 891x411", widthDp = 891, heightDp = 411)
@Composable
private fun PreviewLandscape891x411() = XrayResponsiveWindowPreview()

@Preview(name = "Floating 360x300", widthDp = 360, heightDp = 300)
@Composable
private fun PreviewFloating360x300() = XrayResponsiveWindowPreview()

@Preview(name = "Tiny 320x240", widthDp = 320, heightDp = 240)
@Composable
private fun PreviewTiny320x240() = XrayResponsiveWindowPreview()

@Preview(name = "Portrait font 1.3", widthDp = 411, heightDp = 891, fontScale = 1.3f)
@Composable
private fun PreviewFontScale13() = XrayResponsiveWindowPreview()

@Preview(name = "Split-screen half height", widthDp = 411, heightDp = 445)
@Composable
private fun PreviewSplitScreenHalfHeight() = XrayResponsiveWindowPreview()
