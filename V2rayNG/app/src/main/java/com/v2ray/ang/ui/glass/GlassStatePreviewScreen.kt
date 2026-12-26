package com.v2ray.ang.ui.glass

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The seven states every shared component must show. */
enum class PreviewState(val label: String) {
    Default("Default"), Pressed("Pressed"), Focused("Focused"), Hovered("Hovered"),
    Selected("Selected"), Disabled("Disabled"), Loading("Loading"),
}

/**
 * Drives the REAL interaction path: emits Press / Focus / Hover into the component's own
 * InteractionSource, so the preview exercises the same indication + focus-ring code as the app.
 */
@Composable
private fun rememberForcedSource(state: PreviewState): MutableInteractionSource {
    val source = remember { MutableInteractionSource() }
    LaunchedEffect(state) {
        delay(150) // let the indication node attach and start collecting
        when (state) {
            PreviewState.Pressed -> source.emit(PressInteraction.Press(Offset.Zero))
            PreviewState.Focused -> source.emit(FocusInteraction.Focus())
            PreviewState.Hovered -> source.emit(HoverInteraction.Enter())
            else -> Unit
        }
    }
    return source
}

private enum class ThemeChoice(val label: String) { Dark("Dark"), Light("Light"), Both("Both") }
private enum class TierChoice(val label: String) { A("A"), B("B"), C("C"), All("All") }

@Composable
fun GlassStatePreviewScreen() {
    var theme by remember { mutableStateOf(ThemeChoice.Both) }
    var tier by remember { mutableStateOf(TierChoice.All) }
    val chrome = glassPalette(true)

    val themes = when (theme) {
        ThemeChoice.Dark -> listOf(true)
        ThemeChoice.Light -> listOf(false)
        ThemeChoice.Both -> listOf(true, false)
    }
    val tiers = when (tier) {
        TierChoice.A -> listOf(GlassTier.A)
        TierChoice.B -> listOf(GlassTier.B)
        TierChoice.C -> listOf(GlassTier.C)
        TierChoice.All -> GlassTier.entries.toList()
    }

    Column(Modifier.fillMaxSize().background(chrome.background).statusBarsPadding()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Glass states", color = chrome.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Theme", color = chrome.muted, fontSize = 12.sp, modifier = Modifier.width(44.dp))
                ThemeChoice.entries.forEach { c -> Chip(c.label, theme == c, chrome) { theme = c } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Tier", color = chrome.muted, fontSize = 12.sp, modifier = Modifier.width(44.dp))
                TierChoice.entries.forEach { c -> Chip(c.label, tier == c, chrome) { tier = c } }
            }
            Text(
                "Pressed / Focused / Hovered are real interaction events. Tap, Tab or hover any cell too.",
                color = chrome.muted, fontSize = 11.sp,
            )
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            themes.forEach { dark ->
                item(key = "flat-$dark") { FlatPanel(dark) }
                tiers.forEach { t -> item(key = "tier-$dark-${t.name}") { TierPanel(t, dark) } }
            }
        }
    }
}

@Composable
private fun Chip(text: String, on: Boolean, pal: GlassPalette, onClick: () -> Unit) {
    Text(
        text, color = if (on) pal.onAccent else pal.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (on) pal.accent else pal.card)
            .border(1.dp, pal.hairline, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

@Composable
private fun PanelTitle(text: String, pal: GlassPalette) =
    Text(text, color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)

@Composable
private fun GroupLabel(text: String, pal: GlassPalette) =
    Text(text, color = pal.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)

@Composable
private fun Cell(label: String, pal: GlassPalette, width: Int = 76, content: @Composable () -> Unit) {
    Column(Modifier.width(width.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        content()
        Text(label, color = pal.muted, fontSize = 10.sp, maxLines = 1)
    }
}

// ----------------------------------------------------------------------------- flat components

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlatPanel(dark: Boolean) {
    val pal = glassPalette(dark)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(pal.background)
            .border(1.dp, pal.hairline, RoundedCornerShape(24.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PanelTitle("${if (dark) "Dark" else "Light"} · flat components (tier independent)", pal)

        GroupLabel("Pill", pal)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PreviewState.entries.forEach { st ->
                val src = rememberForcedSource(st)
                GlassPill(
                    text = st.label, onClick = {}, dark = dark,
                    enabled = st != PreviewState.Disabled, selected = st == PreviewState.Selected,
                    loading = st == PreviewState.Loading, interactionSource = src,
                )
            }
        }

        GroupLabel("Row", pal)
        PreviewState.entries.forEach { st ->
            val src = rememberForcedSource(st)
            GlassRow(
                title = "Server 1 | gRPC", subtitle = "162.35.224.*** : 8443 · ${st.label}", onClick = {}, dark = dark,
                enabled = st != PreviewState.Disabled, selected = st == PreviewState.Selected,
                loading = st == PreviewState.Loading, interactionSource = src,
            )
        }

        GroupLabel("Toggle", pal)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // (state, checked, label)
            listOf(
                Triple(PreviewState.Default, false, "Default"),
                Triple(PreviewState.Selected, true, "On / selected"),
                Triple(PreviewState.Pressed, false, "Pressed"),
                Triple(PreviewState.Focused, true, "Focused"),
                Triple(PreviewState.Hovered, false, "Hovered"),
                Triple(PreviewState.Disabled, false, "Disabled"),
                Triple(PreviewState.Disabled, true, "Disabled on"),
                Triple(PreviewState.Loading, true, "Loading"),
            ).forEach { (st, initial, label) ->
                val src = rememberForcedSource(st)
                var checked by remember { mutableStateOf(initial) }
                Cell(label, pal, 84) {
                    GlassToggle(
                        checked = checked, onCheckedChange = { checked = it }, contentDescription = "Toggle $label",
                        dark = dark, enabled = st != PreviewState.Disabled, loading = st == PreviewState.Loading,
                        interactionSource = src,
                    )
                }
            }
        }
    }
}

// ----------------------------------------------------------------------------- glass components

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TierPanel(tier: GlassTier, dark: Boolean) {
    val pal = glassPalette(dark)
    val title = "${if (dark) "Dark" else "Light"} · tier ${tier.label}"
    if (!tier.supported) {
        Text("$title: not supported on this device (API ${Build.VERSION.SDK_INT}), skipped.",
            color = pal.muted, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
        return
    }
    val glass = rememberLiquidGlassState()
    val stripes = remember(dark) {
        listOf(Color(0xFF34C778), Color(0xFFF5AA32), Color(0xFFE0584F), Color(0xFF4C7DFF))
    }

    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).border(1.dp, pal.hairline, RoundedCornerShape(24.dp))) {
        // SOURCE: sibling drawn BEFORE the glass, never an ancestor of it.
        Box(Modifier.matchParentSize().liquidGlassSource(glass).background(pal.background)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = 22.dp.toPx()
                var x = 0f
                var i = 0
                while (x < size.width) {
                    drawRect(stripes[i % stripes.size].copy(alpha = if (dark) 0.85f else 0.9f), Offset(x, 0f), Size(w, size.height))
                    x += w + 10.dp.toPx()
                    i++
                }
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Title on a flat chip so it stays readable over the stripes.
            Text(title, color = pal.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(pal.card)
                    .padding(horizontal = 12.dp, vertical = 6.dp))

            LabelChip("Circle button", pal)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PreviewState.entries.forEach { st ->
                    val src = rememberForcedSource(st)
                    Cell(st.label, pal, 80, labelChip = true) {
                        GlassCircleButton(
                            icon = Icons.Outlined.Settings, contentDescription = "Settings (${st.label})", onClick = {},
                            glass = glass, tier = tier, dark = dark,
                            enabled = st != PreviewState.Disabled, selected = st == PreviewState.Selected,
                            loading = st == PreviewState.Loading, interactionSource = src,
                        )
                    }
                }
            }

            LabelChip("Orb (selected = connected, loading = connecting)", pal)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PreviewState.entries.forEach { st ->
                    val src = rememberForcedSource(st)
                    Cell(st.label, pal, 104, labelChip = true) {
                        GlassOrb(
                            onClick = {}, glass = glass, contentDescription = "Connect (${st.label})",
                            tier = tier, dark = dark, size = 96.dp,
                            enabled = st != PreviewState.Disabled, selected = st == PreviewState.Selected,
                            loading = st == PreviewState.Loading, interactionSource = src,
                        )
                    }
                }
            }

            LabelChip("Nav bar", pal)
            NavStatesBar(glass, dark, "Default (interactive)", initial = 0)
            NavStatesBar(glass, dark, "Last tab selected", initial = 3)
        }
    }
}

@Composable
private fun LabelChip(text: String, pal: GlassPalette) =
    Text(text, color = pal.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(pal.card).padding(horizontal = 10.dp, vertical = 4.dp))

/** Cell variant whose caption sits on a flat chip (readable over the stripes). */
@Composable
private fun Cell(label: String, pal: GlassPalette, width: Int, labelChip: Boolean, content: @Composable () -> Unit) {
    Column(Modifier.width(width.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        content()
        if (labelChip) {
            Text(label, color = pal.ink, fontSize = 10.sp, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(pal.card).padding(horizontal = 8.dp, vertical = 2.dp))
        } else Text(label, color = pal.muted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun NavStatesBar(glass: LiquidGlassState, dark: Boolean, caption: String, initial: Int) {
    val pal = glassPalette(dark)
    var selected by remember { mutableIntStateOf(initial) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        GlassNavBar(selected = selected, onSelect = { selected = it }, glass = glass, dark = dark, insets = false)
        Text(caption, color = pal.ink, fontSize = 10.sp,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(pal.card).padding(horizontal = 8.dp, vertical = 2.dp))
    }
}
