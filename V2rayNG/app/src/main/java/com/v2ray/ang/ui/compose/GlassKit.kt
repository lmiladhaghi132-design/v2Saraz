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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassPalette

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
    val RadiusCard = 24.dp
    val RadiusField = 16.dp
    val RadiusChip = 10.dp
    val ItemGap = 10.dp
}

/** The palette for the current app theme (dark flag comes from [LocalDarkTheme]). */
@Composable
fun currentGlassPalette(): GlassPalette = glassPalette(LocalDarkTheme.current)

/** Selected row fill: accent at 6% (same as XrayServerRow). Pair with a 1.5 dp accent border. */
fun GlassPalette.rowSelectedFill(): Color = accent.copy(alpha = 0.06f)

@Composable
fun glassIsLight(): Boolean = !LocalDarkTheme.current

/** .ink-soft: delegates to the palette's muted ink. */
@Composable
fun glassInkSoft(): Color = currentGlassPalette().muted

/** .ink-faint: delegates to the palette's muted ink. */
@Composable
fun glassInkFaint(): Color = currentGlassPalette().muted

/** Flat solid screen background from the palette. No gradients. */
@Composable
fun AppBackdrop(modifier: Modifier = Modifier) {
    val pal = currentGlassPalette()
    Box(modifier = modifier.fillMaxSize().background(pal.background))
}

/**
 * Flat card: palette card fill + hairline border. No shadow, no gradient.
 * (Name kept so every existing screen picks up the new look. [elevated] and [strength] are ignored.)
 */
@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(Glass.RadiusCard),
    elevated: Boolean = true,
    strength: Float = 1f,
    tint: Color = Color.Unspecified
): Modifier {
    val pal = currentGlassPalette()
    val fill = if (tint != Color.Unspecified) tint else pal.card
    return this
        .clip(shape)
        .background(fill)
        .border(1.dp, pal.hairline, shape)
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

/** Header circle button: Prismal glass when a glass source is available, flat circle otherwise. */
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
    val pal = currentGlassPalette()
    val resolved = if (tint == Color.Unspecified) pal.ink else tint
    val glass = com.v2ray.ang.ui.glass.LocalLiquidGlass.current
    val icon: @Composable () -> Unit = {
        Icon(
            painter = painter,
            contentDescription = null,
            tint = if (enabled) resolved else resolved.copy(alpha = 0.38f),
            modifier = Modifier.size(size * 20f / 44f)
        )
    }
    if (glass != null && com.v2ray.ang.ui.glass.isPrismalGlassSupported()) {
        com.v2ray.ang.ui.glass.PrismalCircleButtonBase(
            onClick = onClick, glass = glass,
            modifier = modifier.semantics { if (contentDescription != null) this.contentDescription = contentDescription },
            enabled = enabled, size = size, content = icon,
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .glassSurface(shape = CircleShape)
                .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center
        ) { icon() }
    }
}

/** .title — 800 weight, tight tracking. Pass a smaller [fontSize] for compact bars. */
@Composable
fun GlassScreenTitle(text: String, modifier: Modifier = Modifier, fontSize: TextUnit = 22.sp) {
    Text(
        text = text,
        modifier = modifier,
        color = currentGlassPalette().ink,
        fontSize = fontSize,
        fontWeight = FontWeight.Bold,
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
        color = currentGlassPalette().muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp
    )
}

/**
 * Canonical sheet-list divider: hairline inset 18 dp from the start edge (right in RTL),
 * matching the unified SelectListDialog list. Use between rows inside [GlassSheetGroup].
 */
@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    val pal = currentGlassPalette()
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 18.dp)
            .height(1.dp)
            .background(pal.hairline)
    )
}

/**
 * Canonical sheet-list row (same metrics as SelectListDialog): plain row inside a
 * [GlassSheetGroup] surface — no own card/border — 18/14 dp padding, 20 dp icon + 14 dp gap,
 * 15 sp Medium label, >= 52 dp tall. Danger = red icon AND red label.
 */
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
    val pal = currentGlassPalette()
    val content = when {
        danger -> pal.danger
        enabled -> pal.ink
        else -> pal.disabledInk
    }
    val iconTint = content
    val shape = RoundedCornerShape(0.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .glassClickable(shape, pal.dark, enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 52.dp)
            .padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null || glyph != null) {
            if (icon != null) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            } else if (glyph != null) {
                Text(text = glyph, color = iconTint, fontSize = 20.sp)
            }
            Spacer(Modifier.width(14.dp))
        }
        Text(
            text = title,
            color = content,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        trailing?.invoke()
    }
}

/** One flat card (card fill + 1 dp hairline, 22 dp radius) that holds a group of [GlassSheetItem]s and [GlassDivider]s. */
@Composable
fun GlassSheetGroup(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val pal = currentGlassPalette()
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(pal.card)
            .border(1.dp, pal.hairline, shape),
        content = content
    )
}

/** Sheet body: title + content with the same 16 dp edge as the main-screen sheets. */
@Composable
fun GlassSheetBody(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
        GlassSheetTitle(text = title, modifier = Modifier.padding(horizontal = 2.dp))
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), content = content)
    }
}

/** Vector icons for sheet rows that have no drawable resource (all 24 dp outlined, tinted by [GlassSheetItem]). */
object GlassSheetIcons {
    @Composable fun selectAll(): Painter = rememberVectorPainter(Icons.Outlined.SelectAll)
    @Composable fun invert(): Painter = rememberVectorPainter(Icons.Outlined.SwapHoriz)
    @Composable fun autoSelect(): Painter = rememberVectorPainter(Icons.Outlined.AutoAwesome)
    @Composable fun paste(): Painter = rememberVectorPainter(Icons.Outlined.ContentPaste)
    @Composable fun copy(): Painter = rememberVectorPainter(Icons.Outlined.ContentCopy)
    @Composable fun settings(): Painter = rememberVectorPainter(Icons.Outlined.Settings)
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
    val pal = currentGlassPalette()
    val tint = if (accent == Color.Unspecified) pal.accent else accent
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
                color = if (enabled) pal.ink else pal.disabledInk,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrEmpty()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = subtitle,
                    color = pal.muted,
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
    val pal = currentGlassPalette()
    Box(
        modifier = modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(pal.ink.copy(alpha = 0.22f))
        )
    }
}

/** .sheet-title */
@Composable
fun GlassSheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
        color = currentGlassPalette().ink,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold
    )
}

/** Container colour for fallback sheets / dialogs: solid palette card. */
@Composable
fun glassSheetContainerColor(): Color =
    currentGlassPalette().card

val GlassSheetShape: Shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
val GlassDialogShape: Shape = RoundedCornerShape(24.dp)