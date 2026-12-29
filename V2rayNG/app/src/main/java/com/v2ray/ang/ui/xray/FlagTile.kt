package com.v2ray.ang.ui.xray

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.glass.GlassPalette

/** Remarks split into the leading flag (if any) and the name to display. */
internal data class ParsedRemarks(val iso: String?, val emoji: String?, val title: String)

private const val RI_FIRST = 0x1F1E6
private const val RI_LAST = 0x1F1FF

private fun isRegionalIndicator(cp: Int) = cp in RI_FIRST..RI_LAST

/**
 * "🇩🇪 Germany | gRPC" -> iso "DE", emoji "🇩🇪", title "Germany | gRPC".
 * A flag ANYWHERE in the name counts (many subscriptions put it mid-name, e.g.
 * "DailyCfg 🇫🇷 | VLESS"): the first regional-indicator pair fills the flag tile
 * instead of leaving the globe placeholder, and is removed from the displayed
 * title so it is not shown twice. Cost is one linear scan of a short name,
 * remembered per row by the caller; no network or geo lookup. If removing the
 * flag would leave nothing, the original remarks are kept as the title.
 */
internal fun parseRemarks(remarks: String): ParsedRemarks {
    var i = 0
    while (i < remarks.length) {
        val a = remarks.codePointAt(i)
        val aLen = Character.charCount(a)
        if (isRegionalIndicator(a) && i + aLen < remarks.length) {
            val b = remarks.codePointAt(i + aLen)
            if (isRegionalIndicator(b)) {
                val iso = buildString {
                    append('A' + (a - RI_FIRST))
                    append('A' + (b - RI_FIRST))
                }
                val emojiEnd = i + aLen + Character.charCount(b)
                val emoji = remarks.substring(i, emojiEnd)
                // Drop the flag from the title and tidy the gap it leaves
                // ("DailyCfg  | VLESS" -> "DailyCfg | VLESS").
                val title = (remarks.substring(0, i) + remarks.substring(emojiEnd))
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .removePrefix("|").removeSuffix("|")
                    .trim()
                return ParsedRemarks(iso, emoji, title.ifEmpty { remarks.trim() })
            }
        }
        i += aLen
    }
    return ParsedRemarks(null, null, remarks)
}

/** Rounded-square tile radius from the design (~11dp on a 40dp tile). */
internal val FlagTileCorner = 11.dp

/**
 * 40dp rounded-square flag tile.
 *  1. bundled square vector flag, center-cropped edge to edge;
 *  2. else the emoji, rendered large and clipped into the tile;
 *  3. else (no flag in the name) a neutral tile with a globe.
 */
@Composable
internal fun FlagTile(
    iso: String?,
    emoji: String?,
    pal: GlassPalette,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
    corner: Dp = FlagTileCorner,
    /** Rectangular tile (Happ-style 30x22 flag); defaults keep the square tile. */
    width: Dp = size,
    height: Dp = size,
    /** Glyph of the neutral tile used when the name carries no flag. */
    fallbackIconRes: Int = R.drawable.ic_lg_language_24dp,
) {
    val shape = RoundedCornerShape(corner)
    val base = modifier.size(width, height).clip(shape)
    val res = iso?.let { FlagResources.drawableFor(it.lowercase()) }
    when {
        res != null -> Image(
            painter = painterResource(res), contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = base.border(1.dp, pal.hairline, shape),
        )
        emoji != null -> Box(
            base.background(pal.trackOff).border(1.dp, pal.hairline, shape),
            contentAlignment = Alignment.Center,
        ) {
            // Fixed in dp (not sp) so the crop stays the same at any system font scale.
            val fontSize = with(LocalDensity.current) { (height * 1.1f).toSp() }
            Text(emoji, fontSize = fontSize, maxLines = 1, softWrap = false,
                modifier = Modifier.wrapContentSize(unbounded = true))
        }
        else -> NeutralTile(fallbackIconRes, pal, base, size, width = width, height = height, corner = corner)
    }
}

/** Neutral tile with a glyph (globe for "no flag", sparkle for Auto). */
@Composable
internal fun NeutralTile(
    iconRes: Int, pal: GlassPalette, modifier: Modifier, size: Dp = 40.dp,
    width: Dp = size, height: Dp = size, corner: Dp = FlagTileCorner,
) {
    val shape = RoundedCornerShape(corner)
    Box(
        modifier.background(pal.trackOff, shape).border(1.dp, pal.hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(iconRes), contentDescription = null, tint = pal.ink,
            modifier = Modifier.size(if (width == height) size * 0.5f else height * 0.62f))
    }
}
