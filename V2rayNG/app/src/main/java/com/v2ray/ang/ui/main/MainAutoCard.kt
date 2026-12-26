package com.v2ray.ang.ui.main

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.R
import com.v2ray.ang.core.auto.runtime.AutoStatusUi
import com.v2ray.ang.ui.compose.isPersianLocale
import kotlinx.coroutines.delay

/**
 * Live Auto status, provided by MainScreen only while the VPN is running. The Auto row in the
 * server list is the single place that shows it (there is no separate status card any more).
 * Only the Auto row reads this local, so other rows never recompose when the status changes.
 */
val LocalAutoLive = compositionLocalOf<AutoStatusUi?> { null }

internal val BusyPhases = setOf("SELECTING", "FAILOVER", "RECONNECTING", "NETWORK_CHANGED", "REVALIDATE")
internal const val SWITCH_BANNER_MS = 8_000L

private val HealthExcellent = Color(0xFF7CF2B0)
private val HealthGood = Color(0xFFB8F27C)
private val HealthFair = Color(0xFFFFE066)
private val HealthPoor = Color(0xFFFFB86B)
private val HealthDown = Color(0xFFFF8A8A)

private fun healthColor(health: String): Color = when (health) {
    "EXCELLENT" -> HealthExcellent
    "GOOD" -> HealthGood
    "FAIR" -> HealthFair
    "POOR" -> HealthPoor
    "DOWN" -> HealthDown
    else -> Color.White.copy(alpha = 0.6f)
}

/**
 * Contents of the Auto row (replaces icon + text + chevron of a normal row). Sits on the
 * gradient drawn by ServerListItem, so everything here is white / translucent white.
 *
 * - Not connected through Auto: title + plain-language tagline (as before).
 * - Connected through Auto: current server, latency, health, jitter/loss/healthy chips,
 *   a progress bar while it is switching, notices (switch banner, weak network).
 * - [expanded] (tap while connected): standby, failovers, last switch + reason, live-control note.
 */
@Composable
fun RowScope.AutoGroupContent(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    live: AutoStatusUi?,
    expanded: Boolean,
    compact: Boolean,
    iconRes: Int,
    iconDescription: String?,
) {
    val fa = isPersianLocale()
    val connected = isSelected && live != null

    Column(
        Modifier
            .weight(1f)
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 400f))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!compact) {
                Box(
                    Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(Color.White.copy(alpha = 0.24f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(painterResource(iconRes), iconDescription, tint = Color.White, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (connected && live != null) {
                        Spacer(Modifier.width(8.dp))
                        HealthPill(live.health, healthLabel(live.health, fa))
                    }
                }
                if (!connected) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        subtitle, Modifier.fillMaxWidth(),
                        style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.85f),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            AutoRadioDot(isSelected)
        }

        if (connected && live != null) {
            AutoLiveBody(live, expanded, compact, fa)
        }
    }
}

@Composable
internal fun AutoLiveBody(live: AutoStatusUi, expanded: Boolean, compact: Boolean, fa: Boolean) {
    fun t(en: String, faText: String) = if (fa) faText else en
    val busy = live.phase in BusyPhases || (live.current == null && live.phase in setOf("DISCOVERING", "PROBING", ""))
    val statusText = when (live.phase) {
        "FAILOVER" -> t("Switching server…", "در حال تغییر سرور…")
        "RECONNECTING" -> t("Reconnecting…", "در حال اتصال مجدد…")
        "NETWORK_CHANGED", "REVALIDATE" -> t("Network changed - re-checking servers…", "شبکه تغییر کرد - بررسی دوبارهٔ سرورها…")
        "SELECTING" -> t("Choosing the best server…", "در حال انتخاب بهترین سرور…")
        else -> t("Checking servers…", "در حال بررسی سرورها…")
    }

    // Recent-switch banner: shown for a few seconds after a switch, then folds away.
    val now = System.currentTimeMillis()
    var showSwitch by remember(live.lastSwitchWallMs) {
        mutableStateOf(live.lastSwitchWallMs > 0 && now - live.lastSwitchWallMs < SWITCH_BANNER_MS)
    }
    LaunchedEffect(live.lastSwitchWallMs) {
        if (showSwitch) {
            delay((SWITCH_BANNER_MS - (System.currentTimeMillis() - live.lastSwitchWallMs)).coerceAtLeast(0L))
            showSwitch = false
        }
    }

    val summary = buildString {
        append(t("Auto", "خودکار")).append(": ")
        append(live.current ?: t("selecting", "در حال انتخاب"))
        live.latencyMs?.let { append(", $it ms") }
        append(", ").append(healthLabel(live.health, fa))
    }

    Column(Modifier.padding(top = 10.dp).semantics(mergeDescendants = true) { contentDescription = summary }) {
        // Server + latency
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    t("Current server", "سرور فعلی"), fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.7f), maxLines = 1,
                )
                Text(
                    live.current ?: t("Selecting…", "در حال انتخاب…"),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    live.latencyMs?.toString() ?: "—",
                    fontSize = if (compact) 18.sp else 24.sp, fontWeight = FontWeight.Bold, color = Color.White,
                )
                Text(" ms", fontSize = 11.sp, color = Color.White.copy(alpha = 0.75f), modifier = Modifier.padding(bottom = 3.dp))
            }
        }

        Spacer(Modifier.height(8.dp))
        // Chips: the technical detail, quietly
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatChip(t("Jitter", "جیتر") + " " + (live.jitterMs?.let { "$it ms" } ?: "—"))
            StatChip(t("Loss", "افت") + " " + (live.lossPercent?.let { "%.1f%%".format(it) } ?: "—"))
            if (!compact) StatChip("${live.healthyNodes}/${live.poolSize} " + t("healthy", "سالم"))
        }

        if (busy) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
                color = Color.White, trackColor = Color.White.copy(alpha = 0.25f),
            )
            Spacer(Modifier.height(4.dp))
            Text(statusText, fontSize = 11.sp, color = Color.White.copy(alpha = 0.85f))
        }

        if (live.networkDegraded) {
            Notice(
                t("Your network is weak - Auto keeps the current server while it recovers.",
                    "شبکهٔ شما ضعیف است - Auto تا بهبود شبکه سرور فعلی را نگه می‌دارد."),
                Color(0xFFFFE066),
            )
        }

        if (showSwitch) {
            val failover = live.lastSwitchKind == "FAILOVER"
            Notice(
                if (failover)
                    t("${live.lastSwitchFrom ?: "?"} became unavailable. Switched to ${live.lastSwitchTo ?: "?"}.",
                        "${live.lastSwitchFrom ?: "?"} در دسترس نبود. به ${live.lastSwitchTo ?: "?"} تغییر کرد.")
                else t("Switched to ${live.lastSwitchTo ?: "?"}.", "به ${live.lastSwitchTo ?: "?"} تغییر کرد."),
                if (failover) Color(0xFFFFB86B) else Color(0xFF7CF2B0),
            )
        }

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.2f)))
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DetailLine(t("Standby", "آماده‌به‌کار"), live.standby ?: "—")
                if (compact) DetailLine(t("Healthy servers", "سرورهای سالم"), "${live.healthyNodes}/${live.poolSize}")
                DetailLine(t("Failovers", "جابه‌جایی اضطراری"), live.failovers.toString())
                agoText(live.lastSwitchWallMs, fa)?.let { DetailLine(t("Last switch", "آخرین تغییر"), it) }
                if (!live.lastSwitchReason.isNullOrBlank()) {
                    DetailLine(t("Reason", "دلیل"), live.lastSwitchReason)
                }
                if (live.stableExit) {
                    Text(
                        t("Stable exit: the server changes only when it fails.", "خروجی ثابت: سرور فقط هنگام خرابی عوض می‌شود."),
                        fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f),
                    )
                }
                Text(
                    if (live.liveControl) t("Switching keeps existing connections alive.", "تغییر سرور اتصال‌های فعلی را قطع نمی‌کند.")
                    else t("Switching restarts the core (existing connections reset).", "تغییر سرور هسته را ری‌استارت می‌کند (اتصال‌های فعلی قطع می‌شوند)."),
                    fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (expanded) t("Hide details", "بستن جزئیات") else t("Details", "جزئیات"),
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.75f),
        )
    }
}

@Composable
private fun HealthPill(health: String, label: String) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.22f)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(healthColor(health)))
        Spacer(Modifier.width(5.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1)
    }
}

@Composable
private fun StatChip(text: String) {
    Text(
        text, fontSize = 11.sp, color = Color.White, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun Notice(text: String, accent: Color) {
    Spacer(Modifier.height(8.dp))
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.22f)).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(accent))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 11.sp, color = Color.White, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.width(8.dp))
        Text(
            value, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** Radio-style dot: ring always visible, inner dot scales in once Auto is the active connection. */
@Composable
private fun AutoRadioDot(isSelected: Boolean) {
    val dotScale by animateFloatAsState(
        targetValue = if (isSelected) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 500f),
        label = "autoGroupRadioDotScale"
    )
    Box(
        Modifier.size(20.dp).clip(CircleShape).border(1.6.dp, Color.White.copy(alpha = 0.9f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(10.dp)
                .graphicsLayer { scaleX = dotScale; scaleY = dotScale }
                .clip(CircleShape).background(Color.White)
        )
    }
}

private fun healthLabel(health: String, fa: Boolean): String = when (health) {
    "EXCELLENT" -> if (fa) "عالی" else "Excellent"
    "GOOD" -> if (fa) "خوب" else "Good"
    "FAIR" -> if (fa) "متوسط" else "Fair"
    "POOR" -> if (fa) "ضعیف" else "Poor"
    "DOWN" -> if (fa) "قطع" else "Down"
    else -> if (fa) "در حال بررسی…" else "Checking…"
}

private fun agoText(wallMs: Long, fa: Boolean): String? {
    if (wallMs <= 0) return null
    val s = ((System.currentTimeMillis() - wallMs) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> if (fa) "$s ثانیه پیش" else "${s}s ago"
        s < 3600 -> if (fa) "${s / 60} دقیقه پیش" else "${s / 60} min ago"
        else -> if (fa) "${s / 3600} ساعت پیش" else "${s / 3600} h ago"
    }
}
