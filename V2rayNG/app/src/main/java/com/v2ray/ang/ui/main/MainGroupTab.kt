package com.v2ray.ang.ui.main

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.ui.compose.colorFabActive
import kotlinx.coroutines.flow.StateFlow

@Composable
fun GroupTabBar(
    groups: List<GroupMapItem>,
    selectedTabIndex: Int,
    mainViewModel: MainViewModel,
    onTabClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    // True on short/landscape screens: trims the bar's own padding and each
    // pill's height so the tab row takes less of the limited vertical space,
    // without dropping any group or its tap/long-press behavior.
    compact: Boolean = false
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scrollState = rememberScrollState()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState)
            .padding(
                horizontal = 12.dp,
                vertical = if (compact) 4.dp else 10.dp
            ),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        groups.forEachIndexed { index, group ->
            GroupTabItem(
                group = group,
                selected = index == selectedTabIndex,
                serverFlowProvider = { mainViewModel.serversForGroup(group.id) },
                onClick = { onTabClick(index) },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    createOrUpdateSmartPolicyGroup(
                        context = context,
                        subscriptionId = group.id,
                        subRemarks = group.remarks,
                        onComplete = { mainViewModel.onAction(MainAction.RefreshGroups) }
                    )
                },
                compact = compact
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupTabItem(
    group: GroupMapItem,
    selected: Boolean,
    serverFlowProvider: () -> StateFlow<List<ServersCache>>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    compact: Boolean = false
) {
    val serverFlow = remember(group.id) { serverFlowProvider() }
    val servers by serverFlow.collectAsStateWithLifecycle()

    val scheme = MaterialTheme.colorScheme
    val isLight = scheme.surface.luminance() > 0.5f
    val accent = colorFabActive

    val plateTop = if (isLight) Color(0xFFFFFFFF) else Color(0xFF2B2F36)
    val plateBottom = if (isLight) Color(0xFFE9ECF1) else Color(0xFF20242A)
    val darkShadow = if (isLight) Color(0xFFB6BCC7) else Color(0xFF05070A)

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    // Concept `.pill`: fully round (border-radius: 999px), 44dp tall.
    val pillShape = CircleShape

    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 700f),
        label = "groupPillScale"
    )
    val elevation by animateDpAsState(
        targetValue = if (isPressed) 1.dp else if (selected) 10.dp else 5.dp,
        label = "groupPillElevation"
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) Color.White else scheme.onSurface.copy(alpha = 0.72f),
        label = "groupPillLabel"
    )
    val countBg by animateColorAsState(
        targetValue = if (selected) Color.White.copy(alpha = 0.26f) else accent.copy(alpha = 0.14f),
        label = "groupPillCountBackground"
    )
    val countFg by animateColorAsState(
        targetValue = if (selected) Color.White else accent,
        label = "groupPillCountForeground"
    )

    val fill = if (selected) {
        Brush.horizontalGradient(listOf(accent, accent.copy(alpha = 0.82f)))
    } else {
        Brush.verticalGradient(listOf(plateTop, plateBottom))
    }

    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .shadow(
                elevation = elevation,
                shape = pillShape,
                ambientColor = Color.Transparent,
                spotColor = if (selected) accent.copy(alpha = 0.7f) else darkShadow.copy(alpha = 0.6f)
            )
            .liquidGlass(
                shape = pillShape,
                radius = 24.dp,
                overlay = if (selected) fill else null,
                highlight = if (selected) 0.45f else 1f
            )
            .combinedClickable(
                interactionSource = interactionSource,
                indication = androidx.compose.material3.ripple(),
                onClick = onClick,
                onLongClick = if (group.id.isEmpty()) null else onLongClick
            )
            .heightIn(min = if (compact) 34.dp else 44.dp)
            .padding(
                horizontal = if (compact) 14.dp else 18.dp,
                vertical = if (compact) 7.dp else 11.dp
            )
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = group.remarks,
                color = labelColor,
                fontSize = if (compact) 12.5.sp else 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            if (group.id.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(countBg)
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = servers.size.toString(),
                        color = countFg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}