package com.v2ray.ang.ui.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Liquid Glass design kit — the single source of truth for the app-wide
 * redesign. It mirrors the HTML concept (liquid-glass-config.html):
 *
 *   .icon-btn  -> GlassIconButton      (44dp circle, translucent, rim light)
 *   .row-wrap  -> GlassCard            (18dp radius, soft shadow)
 *   .sheet-item-> GlassSheetItem       (icon glyph + 600 weight label)
 *   .drawer-*  -> GlassSectionLabel / GlassMenuRow
 *
 * Everything here is dependency-free (no Haze required), so it can be used by
 * every screen of the app, not just MainScreen.
 */
object Glass {
    val RadiusCard = 18.dp
    val RadiusField = 16.dp
    val RadiusChip = 10.dp
    val ItemGap = 10.dp
}

@Composable
fun glassIsLight(): Boolean = MaterialTheme.colorScheme.surface.luminance() > 0.5f

/** .ink-soft */
@Composable
fun glassInkSoft(): Color = MaterialTheme.colorScheme.onSurfaceVariant

/** .ink-faint */
@Composable
fun glassInkFaint(): Color = MaterialTheme.colorScheme.outline

/**
 * The ambient wash every screen sits on:
 * radial highlight at the top + vertical gradient, exactly like the concept
 * `body` background.
 */
@Composable
fun AppBackdrop(modifier: Modifier = Modifier) {
    val light = glassIsLight()
    val top = if (light) Color(0xFFECEEF3) else Color(0xFF0F1117)
    val bottom = if (light) Color(0xFFDFE2E9) else Color(0xFF161A22)
    val glow = if (light) Color(0xFFF6F7FA) else Color(0xFF1B2130)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(top, bottom)))
            .background(
                Brush.radialGradient(
                    colors = listOf(glow.copy(alpha = 0.9f), Color.Transparent),
                    radius = 900f
                )
            )
    )
}

/**
 * Translucent glass body + rim light, the CSS equivalent of
 * `background:rgba(255,255,255,.5); border:1px solid rgba(255,255,255,.7)`.
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(Glass.RadiusCard),
    elevated: Boolean = true,
    strength: Float = 1f,
    tint: Color = Color.Unspecified
): Modifier {
    val light = glassIsLight()
    // Every glass card in the app funnels through here, so the body colour and
    // the rim gradient are cached instead of being rebuilt on each
    // recomposition of each card.
    val body = remember(light, strength, tint) {
        when {
            tint != Color.Unspecified -> tint
            light -> Color.White.copy(alpha = (0.72f * strength).coerceIn(0f, 1f))
            else -> Color.White.copy(alpha = (0.07f * strength).coerceIn(0f, 1f))
        }
    }
    val rim = remember(light) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (light) 0.95f else 0.22f),
                Color.White.copy(alpha = if (light) 0.45f else 0.08f)
            )
        )
    }
    var m: Modifier = this
    if (elevated) {
        m = m.shadow(
            elevation = if (light) 8.dp else 10.dp,
            shape = shape,
            ambientColor = Color(0x14141E1E),
            spotColor = Color(0x1A141E1E)
        )
    }
    return m
        .clip(shape)
        .background(body)
        .border(1.dp, rim, shape)
}

/** .row-wrap / generic glass container */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Glass.RadiusCard),
    elevated: Boolean = true,
    strength: Float = 1f,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.glassSurface(shape = shape, elevated = elevated, strength = strength),
        content = content
    )
}

/** .icon-btn — 44dp translucent circle with rim light. Pass a smaller [size] for compact bars. */
@Composable
fun GlassIconButton(
    painter: Painter,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.Unspecified,
    enabled: Boolean = true,
    size: Dp = 44.dp
) {
    val resolved = if (tint == Color.Unspecified) glassInkSoft() else tint
    Box(
        modifier = modifier
            .size(size)
            .glassSurface(shape = CircleShape, strength = 0.7f)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = if (enabled) resolved else resolved.copy(alpha = 0.38f),
            modifier = Modifier.size(size * 20f / 44f)
        )
    }
}

/** .title — 800 weight, tight tracking. Pass a smaller [fontSize] for compact bars. */
@Composable
fun GlassScreenTitle(text: String, modifier: Modifier = Modifier, fontSize: TextUnit = 22.sp) {
    Text(
        text = text,
        modifier = modifier,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = fontSize,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** .drawer-section — uppercase, faint, letter-spaced. */
@Composable
fun GlassSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        modifier = modifier.padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 8.dp),
        color = glassInkFaint(),
        fontSize = 11.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp
    )
}

/** .sheet-divider — hairline between item groups. */
@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    val light = glassIsLight()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .height(1.dp)
            .background(
                if (light) Color.Black.copy(alpha = 0.06f)
                else Color.White.copy(alpha = 0.10f)
            )
    )
}

/** .sheet-item — glyph/icon + 600 weight label, optional danger colour. */
@Composable
fun GlassSheetItem(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    glyph: String? = null,
    danger: Boolean = false,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null
) {
    val content = when {
        danger -> MaterialTheme.colorScheme.error
        enabled -> MaterialTheme.colorScheme.onSurface
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val iconTint = if (danger) MaterialTheme.colorScheme.error else glassInkFaint()

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            icon != null -> {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(14.dp))
            }

            glyph != null -> {
                Text(
                    text = glyph,
                    color = iconTint,
                    fontSize = 15.sp,
                    modifier = Modifier.width(20.dp)
                )
                Spacer(Modifier.width(14.dp))
            }
        }
        Text(
            text = title,
            color = content,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        trailing?.invoke()
    }
}

/** .drawer-item — tinted icon chip + label. */
@Composable
fun GlassMenuRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    subtitle: String? = null,
    accent: Color = Color.Unspecified,
    trailing: @Composable (() -> Unit)? = null,
    enabled: Boolean = true
) {
    val tint = if (accent == Color.Unspecified) MaterialTheme.colorScheme.primary else accent
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(Glass.RadiusChip))
                    .background(tint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    color = glassInkFaint(),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke()
    }
}

/** .sheet-handle — grab bar for bottom sheets. */
@Composable
fun GlassSheetHandle(modifier: Modifier = Modifier) {
    val light = glassIsLight()
    Box(
        modifier = modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(
                    if (light) Color.Black.copy(alpha = 0.15f)
                    else Color.White.copy(alpha = 0.22f)
                )
        )
    }
}

/** .sheet-title */
@Composable
fun GlassSheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 16.sp,
        fontWeight = FontWeight.ExtraBold
    )
}

/** Container colour for ModalBottomSheet / dialogs so they read as glass. */
@Composable
fun glassSheetContainerColor(): Color {
    val light = glassIsLight()
    return if (light) Color.White.copy(alpha = 0.94f)
    else MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)
}

val GlassSheetShape: Shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
val GlassDialogShape: Shape = RoundedCornerShape(26.dp)