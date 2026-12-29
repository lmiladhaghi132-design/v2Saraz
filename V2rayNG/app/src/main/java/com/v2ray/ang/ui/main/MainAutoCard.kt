package com.v2ray.ang.ui.main

import com.v2ray.ang.R
import androidx.compose.ui.res.stringResource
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
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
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
import com.v2ray.ang.core.auto.runtime.AutoStatusUi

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
 *   a progress bar while it is switching. Switch/unavailable/weak-network messages
 *   are not shown here; they collect in the Auto log of the details sheet.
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
                        HealthPill(live.health, healthLabel(live.health))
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
            AutoLiveBody(live, expanded, compact)
        }
    }
}

@Composable
internal fun AutoLiveBody(live: AutoStatusUi, expanded: Boolean, compact: Boolean) {
    val busy = live.phase in BusyPhases || (live.current == null && live.phase in setOf("DISCOVERING", "PROBING", ""))
    val statusText = when (live.phase) {
        "FAILOVER" -> stringResource(R.string.ui_switching_server)
        "RECONNECTING" -> stringResource(R.string.ui_reconnecting)
        "NETWORK_CHANGED", "REVALIDATE" -> stringResource(R.string.ui_network_changed_re_checking_servers)
        "SELECTING" -> stringResource(R.string.ui_choosing_the_best_server)
        else -> stringResource(R.string.ui_checking_servers)
    }

    val summary = buildString {
        append(stringResource(R.string.ui_auto)).append(": ")
        append(live.current ?: stringResource(R.string.ui_selecting))
        live.latencyMs?.let { append(", $it ms") }
        append(", ").append(healthLabel(live.health))
    }

    Column(Modifier.padding(top = 10.dp).semantics(mergeDescendants = true) { contentDescription = summary }) {
        // Server + latency
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.ui_current_server), fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.7f), maxLines = 1,
                )
                Text(
                    live.current ?: stringResource(R.string.ui_selecting_2),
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
            StatChip(stringResource(R.string.ui_jitter) + " " + (live.jitterMs?.let { "$it ms" } ?: "—"))
            StatChip(stringResource(R.string.ui_loss) + " " + (live.lossPercent?.let { "%.1f%%".format(it) } ?: "—"))
            if (!compact) StatChip("${live.healthyNodes}/${live.poolSize} " + stringResource(R.string.ui_healthy))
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

        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.2f)))
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DetailLine(stringResource(R.string.ui_standby), live.standby ?: "—")
                if (compact) DetailLine(stringResource(R.string.ui_healthy_servers), "${live.healthyNodes}/${live.poolSize}")
                DetailLine(stringResource(R.string.ui_failovers), live.failovers.toString())
                agoText(live.lastSwitchWallMs)?.let { DetailLine(stringResource(R.string.ui_last_switch), it) }
                if (!live.lastSwitchReason.isNullOrBlank()) {
                    DetailLine(stringResource(R.string.ui_reason), live.lastSwitchReason)
                }
                if (live.stableExit) {
                    Text(
                        stringResource(R.string.ui_stable_exit_the_server_changes),
                        fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f),
                    )
                }
                Text(
                    if (live.liveControl) stringResource(R.string.ui_switching_keeps_existing_connections_alive)
                    else stringResource(R.string.ui_switching_restarts_the_core_existing),
                    fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (expanded) stringResource(R.string.ui_hide_details) else stringResource(R.string.ui_details),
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

@Composable
private fun healthLabel(health: String): String = when (health) {
    "EXCELLENT" -> stringResource(R.string.ui_excellent)
    "GOOD" -> stringResource(R.string.ui_good)
    "FAIR" -> stringResource(R.string.ui_fair)
    "POOR" -> stringResource(R.string.ui_poor)
    "DOWN" -> stringResource(R.string.ui_down)
    else -> stringResource(R.string.ui_checking)
}

@Composable
private fun agoText(wallMs: Long): String? {
    if (wallMs <= 0) return null
    val s = ((System.currentTimeMillis() - wallMs) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> stringResource(R.string.ui_ago_seconds, (s).toString())
        s < 3600 -> stringResource(R.string.ui_ago_minutes, (s / 60).toString())
        else -> stringResource(R.string.ui_ago_hours, (s / 3600).toString())
    }
}
