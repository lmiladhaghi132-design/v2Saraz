package com.v2ray.ang.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.extension.toast
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.util.LanIpUtil
import com.v2ray.ang.util.Utils

/**
 * Shown under "Allow connections from the LAN": tells the OTHER device which IP, port and
 * proxy type to enter in its own proxy settings, with copy buttons.
 *
 * @param socksPort the SOCKS port in use, or null when it is random and the core has not started yet
 * @param username  SOCKS username if authentication is configured (null/blank = none)
 * @param password  SOCKS password if authentication is configured
 */
@Composable
fun ProxyShareInfo(
    socksPort: Int?,
    username: String?,
    password: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pal = glassPalette(LocalDarkTheme.current)
    val persian = isPersianLocale()
    var addresses by remember { mutableStateOf(LanIpUtil.getLanAddresses()) }

    val copyLabel = if (persian) "کپی" else "Copy"
    val copiedMsg = if (persian) "کپی شد" else "Copied"
    fun copy(text: String) {
        Utils.setClipboard(context, text)
        context.toast("$copiedMsg: $text")
    }

    val hasAuth = !username.isNullOrBlank() && !password.isNullOrBlank()
    // Xray serves SOCKS and HTTP on the same port; other cores use socksPort + 1 for HTTP.
    val httpPort = socksPort?.plus(if (Utils.isXray()) 0 else 1)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (persian) "مشخصات پروکسی برای دستگاه مقصد" else "Proxy details for the other device",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = pal.ink,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (persian) "بروزرسانی" else "Refresh",
                style = MaterialTheme.typography.bodySmall,
                color = pal.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { addresses = LanIpUtil.getLanAddresses() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Spacer(Modifier.height(6.dp))

        when {
            addresses.isEmpty() -> Text(
                text = if (persian) "آیپی شبکه محلی پیدا نشد. به Wi-Fi وصل شوید یا هات‌اسپات را روشن کنید و «بروزرسانی» را بزنید."
                else "No local IP found. Connect to Wi-Fi or turn on the hotspot, then tap Refresh.",
                style = MaterialTheme.typography.bodySmall,
                color = pal.muted
            )

            socksPort == null -> Text(
                text = if (persian) "پورت تصادفی است و بعد از اتصال مشخص می‌شود. پس از وصل شدن، این صفحه را دوباره باز کنید."
                else "The port is random and is only known after connecting. Reopen this screen once connected.",
                style = MaterialTheme.typography.bodySmall,
                color = pal.muted
            )

            else -> {
                addresses.forEachIndexed { index, addr ->
                    if (index > 0) Spacer(Modifier.height(10.dp))
                    if (addresses.size > 1) {
                        Text(
                            text = addr.iface,
                            style = MaterialTheme.typography.labelSmall,
                            color = pal.muted
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    ProxyRow("SOCKS5", addr.ip, socksPort, copyLabel, ::copy)
                    Spacer(Modifier.height(6.dp))
                    ProxyRow("HTTP", addr.ip, httpPort ?: socksPort, copyLabel, ::copy)
                }

                if (hasAuth) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (persian) "نام کاربری / رمز (فقط SOCKS5)" else "Username / password (SOCKS5 only)",
                            style = MaterialTheme.typography.bodySmall,
                            color = pal.muted,
                            modifier = Modifier.weight(1f)
                        )
                        CopyChip(username.orEmpty(), username.orEmpty()) { copy(username.orEmpty()) }
                        CopyChip("••••", password.orEmpty()) { copy(password.orEmpty()) }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = if (persian) "روی IP یا پورت بزنید تا فقط همان کپی شود؛ دکمه «$copyLabel» هر دو را به‌صورت IP:Port کپی می‌کند."
            else "Tap the IP or the port to copy just that part; \"$copyLabel\" copies both as IP:Port.",
            style = MaterialTheme.typography.labelSmall,
            color = pal.muted
        )
    }
}

@Composable
private fun ProxyRow(
    type: String,
    ip: String,
    port: Int,
    copyLabel: String,
    onCopy: (String) -> Unit
) {
    val pal = glassPalette(LocalDarkTheme.current)
    // IP addresses must always read left-to-right, even in a Persian (RTL) layout.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(pal.ink.copy(alpha = 0.05f))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = type,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = pal.accent,
                modifier = Modifier.width(64.dp)
            )
            Text(
                text = ip,
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                color = pal.ink,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onCopy(ip) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
            Text(text = ":", fontFamily = FontFamily.Monospace, fontSize = 14.sp, color = pal.muted)
            Text(
                text = port.toString(),
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                color = pal.ink,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { onCopy(port.toString()) }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = copyLabel,
                style = MaterialTheme.typography.labelMedium,
                color = pal.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onCopy("$ip:$port") }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun CopyChip(label: String, @Suppress("UNUSED_PARAMETER") value: String, onClick: () -> Unit) {
    val pal = glassPalette(LocalDarkTheme.current)
    Text(
        text = label,
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        color = pal.ink,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(pal.ink.copy(alpha = 0.05f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}
