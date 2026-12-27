package com.v2ray.ang.ui.settings

import com.v2ray.ang.ui.glass.SHEET_MAX_HEIGHT_FRACTION
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.styropyr0.prismal.components.PrismalSegmentedControl
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.isPersianLocale
import com.v2ray.ang.ui.glass.GlassSheet
import com.v2ray.ang.ui.glass.LocalGlassSheetBackdrop
import com.v2ray.ang.ui.glass.LocalGlassSheetHost
import com.v2ray.ang.ui.glass.LocalLiquidGlass
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.isPrismalGlassSupported
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pools bigger than this get the "large subscription" hint. */
private const val LARGE_POOL_THRESHOLD = 30

private val SheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
private val CardShape = RoundedCornerShape(22.dp)
private val ChipShape = RoundedCornerShape(16.dp)

private fun Int.localized(fa: Boolean): String {
    val s = toString()
    return if (!fa) s else buildString { for (c in s) append('\u06F0' + (c - '0')) }
}

/** "All" (fa: "همه") for 0 and unknown values, otherwise the number (Persian digits in fa). Used by the sheet chips. */
fun autoLiveLimitLabel(value: String, fa: Boolean): String {
    val n = value.trim().toIntOrNull() ?: 0
    return if (n <= 0) (if (fa) "همه" else "All") else n.localized(fa)
}

/** Settings row summary, e.g. "همه" / "۲۰ سرور" / "20 servers". */
fun autoLiveLimitValueText(value: String, fa: Boolean): String {
    val n = value.trim().toIntOrNull() ?: 0
    return when {
        n <= 0 -> autoLiveLimitLabel(value, fa)
        fa -> "${n.localized(true)} سرور"
        else -> "$n servers"
    }
}

/**
 * Picker for how many Auto members stay live in Core ("0" = all, the default).
 *
 * The stored value is only read when a connection starts, so a change here applies to the next connection;
 * the sheet says so. The counter and the "large subscription" card describe the current subscription and
 * the card is shown only for pools above [LARGE_POOL_THRESHOLD].
 * Row order follows the layout direction, so in Persian the smallest value sits on the right.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoLiveLimitSheet(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val fa = isPersianLocale()
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val currentLimit = current.trim().toIntOrNull()?.takeIf { it in AutoGroupManager.ALLOWED_LIVE_LIMITS } ?: 0

    // Eligible servers of the CURRENT subscription. Decodes profiles, so it runs off the main thread.
    // null = still loading, 0 = the current subscription has no Auto pool.
    val loadedPool by produceState<Int?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { runCatching { AutoGroupManager.currentPoolSize() }.getOrDefault(0) }
    }
    val pool = loadedPool ?: 0

    // Same condition GlassSheet uses to pick the glass panel over the Material fallback sheet.
    val sheetGlass = LocalGlassSheetBackdrop.current ?: LocalLiquidGlass.current
    val usePrismal = LocalGlassSheetHost.current != null && sheetGlass != null && isPrismalGlassSupported()
    val scope = rememberCoroutineScope()
    val limits = AutoGroupManager.ALLOWED_LIVE_LIMITS.filter { it > 0 } + 0

    val density = LocalDensity.current
    val windowHeightDp = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val available = (windowHeightDp - insets.calculateTopPadding() - insets.calculateBottomPadding() - 20.dp).coerceAtLeast(0.dp)

    GlassSheet(
        onDismissRequest = onDismiss,
        shape = SheetShape,
        containerColor = glassSheetContainerColor(),
        tonalElevation = 0.dp,
        dragHandle = { GlassSheetHandle() },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = available * SHEET_MAX_HEIGHT_FRACTION)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (fa) "سرورهای فعال در حالت خودکار" else "Live servers in Auto",
                color = pal.ink, fontWeight = FontWeight.Bold,
                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
            )
            Text(
                if (fa) "فقط این تعداد از بهترین سرورها در هسته فعال می‌مانند. بقیه حذف نمی‌شوند و در اتصال‌های بعدی دوباره بررسی می‌شوند."
                else "Only this many of the best servers stay active in the core. The rest are not deleted and are re-evaluated on later connections.",
                color = pal.muted,
                style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
            )

            if (pool > LARGE_POOL_THRESHOLD) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(CardShape)
                        .background(pal.amber.copy(alpha = 0.14f))
                        .border(BorderStroke(1.dp, pal.amber.copy(alpha = 0.5f)), CardShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        if (fa) "اشتراک بزرگ" else "Large subscription",
                        color = pal.ink, fontWeight = FontWeight.Bold,
                        style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        if (fa) "نگه داشتن هر ${pool.localized(true)} سرور فعال، حافظه و زمان راه‌اندازی بیشتری مصرف می‌کند."
                        else "Keeping all $pool servers active uses more memory and slows connection start-up.",
                        color = pal.ink.copy(alpha = 0.85f),
                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (loadedPool == 0) {
                Text(
                    if (fa) "اشتراک فعلی گروه خودکار ندارد؛ این تنظیم روی اشتراک‌های دیگر اعمال می‌شود."
                    else "The current subscription has no Auto group; this setting applies to your other subscriptions.",
                    color = pal.muted,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }

            if (pool > 0) {
                val shown = if (currentLimit == 0) pool else minOf(currentLimit, pool)
                // Logical order "N / M" is kept on purpose: in RTL it renders as in the Hiddify reference.
                Text(
                    "${shown.localized(fa)} / ${pool.localized(fa)}",
                    color = pal.muted, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Start,
                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                )
            }

            if (usePrismal && sheetGlass != null) {
                // The control mirrors itself in RTL, so the smallest value stays on the right in Persian like before.
                PrismalSegmentedControl(
                    labels = limits.map { autoLiveLimitLabel(it.toString(), fa) },
                    selectedIndex = limits.indexOf(currentLimit).coerceAtLeast(0),
                    onSelected = { index ->
                        onSelect(limits[index].toString())
                        // Let the thumb settle before the sheet slides away.
                        scope.launch { delay(220); onDismiss() }
                    },
                    backdrop = sheetGlass.prismal,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                    textColor = pal.ink,
                    selectedTextColor = pal.accent,
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (limit in AutoGroupManager.ALLOWED_LIVE_LIMITS.filter { it > 0 } + 0) {
                        // The setting is global, so no chip is disabled by the size of the current subscription alone.
                        LimitChip(
                            label = autoLiveLimitLabel(limit.toString(), fa),
                            selected = limit == currentLimit,
                            dark = dark,
                            modifier = Modifier.weight(1f),
                        ) {
                            onSelect(limit.toString())
                            onDismiss()
                        }
                    }
                }
            }

            Text(
                if (fa) "تغییر در اتصال بعدی اعمال می‌شود." else "The change applies from the next connection.",
                color = pal.muted,
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun LimitChip(
    label: String,
    selected: Boolean,
    dark: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val pal = glassPalette(dark)
    val fill = if (selected) pal.selectedFill else pal.card
    val border = if (selected) pal.accent else pal.hairline
    Box(
        modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(ChipShape)
            .background(fill)
            .border(BorderStroke(if (selected) 1.5.dp else 1.dp, border), ChipShape)
            .semantics { this.selected = selected }
            .glassClickable(ChipShape, dark, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (enabled) pal.ink else pal.disabledInk,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
        )
    }
}