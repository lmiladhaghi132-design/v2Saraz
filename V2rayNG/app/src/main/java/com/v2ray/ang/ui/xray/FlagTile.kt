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
 * Only a LEADING pair of regional indicators counts. If stripping would leave nothing, the
 * original remarks are kept as the title.
 */
internal fun parseRemarks(remarks: String): ParsedRemarks {
    val s = remarks.trimStart()
    if (s.length >= 4) {
        val a = s.codePointAt(0)
        val aLen = Character.charCount(a)
        val b = if (s.length > aLen) s.codePointAt(aLen) else -1
        if (isRegionalIndicator(a) && isRegionalIndicator(b)) {
            val iso = buildString {
                append('A' + (a - RI_FIRST))
                append('A' + (b - RI_FIRST))
            }
            val emoji = s.substring(0, aLen + Character.charCount(b))
            val rest = s.substring(emoji.length).trimStart()
            return ParsedRemarks(iso, emoji, rest.ifEmpty { remarks.trim() })
        }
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
    /** Glyph of the neutral tile used when the name carries no flag. */
    fallbackIconRes: Int = R.drawable.ic_lg_language_24dp,
) {
    val shape = RoundedCornerShape(corner)
    val base = modifier.size(size).clip(shape)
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
            val fontSize = with(LocalDensity.current) { (size * 1.1f).toSp() }
            Text(emoji, fontSize = fontSize, maxLines = 1, softWrap = false,
                modifier = Modifier.wrapContentSize(unbounded = true))
        }
        else -> NeutralTile(fallbackIconRes, pal, base, size)
    }
}

/** Neutral tile with a glyph (globe for "no flag", sparkle for Auto). */
@Composable
internal fun NeutralTile(iconRes: Int, pal: GlassPalette, modifier: Modifier, size: Dp = 40.dp) {
    val shape = RoundedCornerShape(FlagTileCorner)
    Box(
        modifier.background(pal.trackOff, shape).border(1.dp, pal.hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(iconRes), contentDescription = null, tint = pal.ink,
            modifier = Modifier.size(size * 0.5f))
    }
}
