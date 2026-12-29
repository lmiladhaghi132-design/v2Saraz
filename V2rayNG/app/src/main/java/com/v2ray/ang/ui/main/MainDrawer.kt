package com.v2ray.ang.ui.main

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.colorFabActive
import com.v2ray.ang.ui.compose.verticalScrollbar

/**
 * Liquid-glass navigation drawer.
 *
 * The sheet itself is fully transparent; the glass panel is drawn by
 * [liquidGlass], which samples the ambient backdrop provided by MainScreen
 * through [LocalBackdropHaze]. If the backdrop is missing (Compose Preview)
 * the blur is skipped silently and only the glass body + rim are drawn.
 *
 * FIX: On low-end devices the blur may not render, leaving the drawer nearly
 * invisible. We add a solid fallback colour behind the glass so the panel is
 * always readable even when the blur pipeline is disabled or too subtle.
 */
@Composable
fun MainDrawerContent(onNavigate: (String) -> Unit) {
    val drawerScrollState = rememberScrollState()
    val panelShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp)
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.surface.luminance() > 0.5f
    // Fallback solid background — used as drawerContainerColor so it shows
    // through when the blur effect is unavailable or too faint.
    val fallbackBg = if (isLight) Color(0xFFF5F7FB).copy(alpha = 0.97f)
                     else Color(0xFF1B1E24).copy(alpha = 0.97f)

    ModalDrawerSheet(
        modifier = Modifier
            .fillMaxWidth(0.82f)
            .fillMaxHeight(),
        drawerShape = panelShape,
        drawerContainerColor = fallbackBg,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        drawerTonalElevation = 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth()
                .liquidGlass(
                    shape = panelShape,
                    radius = 40.dp,
                    highlight = 0.9f
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .verticalScroll(drawerScrollState)
                    .verticalScrollbar(drawerScrollState)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp)
                    .padding(top = 8.dp, bottom = 96.dp)
            ) {
                DrawerHeader()

                Spacer(Modifier.height(14.dp))

                DrawerSectionLabel(text = stringResource(R.string.title_settings))
                DrawerMenuGroup(
                    items = listOf(
                        DrawerMenuItemData(R.drawable.ic_subscriptions_24dp, R.string.title_sub_setting, "sub_setting"),
                        DrawerMenuItemData(R.drawable.ic_per_apps_24dp, R.string.per_app_proxy_settings, "per_app_proxy"),
                        DrawerMenuItemData(R.drawable.ic_routing_24dp, R.string.routing_settings_title, "routing_setting"),
                        DrawerMenuItemData(R.drawable.ic_lock_24dp, R.string.title_awg_tunnels, "awg_tunnels"),
                        DrawerMenuItemData(R.drawable.ic_file_24dp, R.string.title_user_asset_setting, "user_asset"),
                        DrawerMenuItemData(R.drawable.ic_settings_24dp, R.string.title_settings, "settings")
                    ),
                    onNavigate = onNavigate
                )

                Spacer(Modifier.height(18.dp))

                DrawerSectionLabel(text = stringResource(R.string.title_about))
                DrawerMenuGroup(
                    items = listOf(
                        DrawerMenuItemData(R.drawable.ic_logcat_24dp, R.string.title_logcat, "logcat"),
                        DrawerMenuItemData(R.drawable.ic_check_update_24dp, R.string.update_check_for_update, "check_update"),
                        DrawerMenuItemData(R.drawable.ic_restore_24dp, R.string.title_configuration_backup_restore, "backup_restore")
                    ),
                    onNavigate = onNavigate
                )
            }
        }
    }
}
/** Logo orb + app name + version, all on glass. */
@Composable
private fun DrawerHeader() {
    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.surface.luminance() > 0.5f
    val accent = colorFabActive
    val secondaryAccent = MaterialTheme.colorScheme.tertiary

    // Concept header: plain row on the drawer glass, no inner card.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(52.dp)) {
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(accent, secondaryAccent),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height)
                    )
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.35f),
                    radius = size.minDimension * 0.16f,
                    center = Offset(size.width * 0.32f, size.height * 0.26f)
                )
            }
            Text(
                text = "V",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(verticalArrangement = Arrangement.Center) {
            Text(
                text = stringResource(R.string.app_name),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Start
            )
            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface.copy(alpha = if (isLight) 0.45f else 0.55f)
            )
        }
    }
}

@Composable
private fun DrawerSectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
        modifier = Modifier.padding(start = 14.dp, top = 4.dp, bottom = 8.dp)
    )
}

data class DrawerMenuItemData(
    val iconRes: Int,
    val labelRes: Int,
    val route: String
)

@Composable
private fun DrawerMenuGroup(
    items: List<DrawerMenuItemData>,
    onNavigate: (String) -> Unit
) {
    items.forEach { item ->
        DrawerMenuItem(
            icon = painterResource(item.iconRes),
            label = stringResource(item.labelRes),
            onClick = { onNavigate(item.route) },
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }
}

@Composable
fun DrawerMenuItem(
    icon: androidx.compose.ui.graphics.painter.Painter,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    val scheme = MaterialTheme.colorScheme
    // Keep drawer accents aligned with the Main screen's primary glass green.
    val accent = colorFabActive
    val rowShape = RoundedCornerShape(14.dp)

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 700f),
        label = "drawerRowScale"
    )

    val overlay = if (selected) {
        Brush.horizontalGradient(
            listOf(
                accent.copy(alpha = 0.84f),
                accent.copy(alpha = 0.58f)
            )
        )
    } else {
        null
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            // Concept rows are flat on the drawer panel (no per-row card).
            .clip(rowShape)
            .then(if (overlay != null) Modifier.background(overlay) else Modifier)
            .clickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (selected) Color.White.copy(alpha = 0.24f)
                    else accent.copy(alpha = 0.09f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = icon,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (selected) Color.White else accent
            )
        }

        Spacer(modifier = Modifier.width(12.dp))

        Text(
            text = label,
            fontSize = 14.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            color = if (selected) Color.White else scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
