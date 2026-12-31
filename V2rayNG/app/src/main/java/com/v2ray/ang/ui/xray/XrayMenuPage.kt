package com.v2ray.ang.ui.xray

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.glass.GlassPalette
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.glass.SheetScrollFadeBox
import com.v2ray.ang.ui.glass.glassClickable

private class MenuEntry(
    @DrawableRes val icon: Int,
    @StringRes val label: Int,
    val route: String,
)

// Same routes as the old drawer; MainActivity.navigateTo() is unchanged.
// AmneziaWG tunnels and Settings used to be drawer rows too; they now live on the
// nav bar tabs (1 and 3), so they are not repeated here.
private val SettingsEntries = listOf(
    MenuEntry(R.drawable.ic_subscriptions_24dp, R.string.title_sub_setting, "sub_setting"),
    MenuEntry(R.drawable.ic_per_apps_24dp, R.string.per_app_proxy_settings, "per_app_proxy"),
    MenuEntry(R.drawable.ic_routing_24dp, R.string.routing_settings_title, "routing_setting"),
    MenuEntry(R.drawable.ic_file_24dp, R.string.title_user_asset_setting, "user_asset"),
)

private val AboutEntries = listOf(
    MenuEntry(R.drawable.ic_logcat_24dp, R.string.title_logcat, "logcat"),
    MenuEntry(R.drawable.ic_check_update_24dp, R.string.update_check_for_update, "check_update"),
    MenuEntry(R.drawable.ic_restore_24dp, R.string.title_configuration_backup_restore, "backup_restore"),
)

/**
 * Menu tab: one flat page of grouped cards with hairline separators.
 * Scroll position lives in a rememberSaveable ScrollState; XrayScreen wraps this page in a
 * SaveableStateProvider so it is restored when the tab is selected again.
 */
@Composable
internal fun XrayMenuPage(
    dark: Boolean,
    title: String,
    bottomClearance: Dp,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pal = glassPalette(dark)
    val mode = LocalXrayLayoutMode.current
    val dimens = LocalXrayDimens.current
    val windowSize = LocalWindowInfo.current.containerSize
    val windowWidthDp = with(LocalDensity.current) { windowSize.width.toDp() }
    val windowHeightDp = with(LocalDensity.current) { windowSize.height.toDp() }
    val twoColumns = xrayIsExpandedWidth(windowWidthDp.value) ||
        (mode != XrayLayoutMode.Normal && xrayIsWideLandscape(windowWidthDp.value, windowHeightDp.value))
    val scroll = rememberScrollState()
    SheetScrollFadeBox(
        scrollState = scroll,
        modifier = modifier.fillMaxSize(),
        fadeColor = pal.background,
        bottomInset = bottomClearance,
        alwaysShowBottomFade = true,
    ) {
    Column(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .verticalScroll(scroll)
            .padding(start = dimens.contentHorizontalPadding, end = dimens.contentHorizontalPadding, top = dimens.menuTopPadding, bottom = bottomClearance),
    ) {
        Text(
            text = title,
            color = pal.ink,
            fontSize = dimens.menuTitleSize,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = dimens.menuTitleStartPadding),
        )
        Text(
            text = stringResource(R.string.app_name) + "  v" + BuildConfig.VERSION_NAME,
            color = pal.muted,
            fontSize = dimens.menuMetaSize,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = dimens.menuTitleStartPadding, top = dimens.menuMetaTopPadding),
        )

        Spacer(Modifier.height(dimens.menuSectionGap))
        if (twoColumns) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(dimens.listGap)) {
                Column(Modifier.weight(1f)) {
                    SectionLabel(pal, stringResource(R.string.title_settings), dimens)
                    MenuCard(pal, SettingsEntries, onNavigate, dimens)
                }
                Column(Modifier.weight(1f)) {
                    SectionLabel(pal, stringResource(R.string.title_about), dimens)
                    MenuCard(pal, AboutEntries, onNavigate, dimens)
                }
            }
        } else {
            SectionLabel(pal, stringResource(R.string.title_settings), dimens)
            MenuCard(pal, SettingsEntries, onNavigate, dimens)
            Spacer(Modifier.height(dimens.menuAboutSectionGap))
            SectionLabel(pal, stringResource(R.string.title_about), dimens)
            MenuCard(pal, AboutEntries, onNavigate, dimens)
        }
    }
    }
}

@Composable
private fun SectionLabel(pal: GlassPalette, text: String, dimens: XrayDimens) {
    Text(
        text = text.uppercase(),
        color = pal.muted,
        fontSize = dimens.menuSectionLabelSize,
        fontWeight = FontWeight.Bold,
        letterSpacing = dimens.menuSectionLabelLetterSpacing,
        modifier = Modifier.padding(start = dimens.menuSectionLabelStartPadding, bottom = dimens.menuSectionLabelBottomPadding),
    )
}

/** Flat card: solid palette fill + hairline border, no shadow. */
@Composable
private fun MenuCard(
    pal: GlassPalette,
    entries: List<MenuEntry>,
    onNavigate: (String) -> Unit,
    dimens: XrayDimens,
) {
    val shape = RoundedCornerShape(dimens.menuCardCorner)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(pal.card)
            .border(dimens.menuCardBorderWidth, pal.hairline, shape),
    ) {
        entries.forEachIndexed { i, entry ->
            if (i > 0) Hairline(pal.hairline)
            MenuRow(pal, entry, dimens) { onNavigate(entry.route) }
        }
    }
}

@Composable
private fun MenuRow(
    pal: GlassPalette,
    entry: MenuEntry,
    dimens: XrayDimens,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .glassClickable(RoundedCornerShape(0.dp), pal.dark, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = dimens.menuRowMinHeight)
            .padding(horizontal = dimens.menuRowHorizontalPadding, vertical = dimens.menuRowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(dimens.menuIconTileSize)
                .clip(RoundedCornerShape(dimens.menuIconTileCorner))
                .background(pal.ink.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(entry.icon),
                contentDescription = null,
                tint = pal.muted,
                modifier = Modifier.size(dimens.menuIconSize),
            )
        }
        Spacer(Modifier.width(dimens.menuIconGap))
        Text(
            text = stringResource(entry.label),
            color = pal.ink,
            fontSize = dimens.menuRowTextSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(dimens.menuTrailingGap))
        Chevron(pal.muted)
    }
}

/** Hairline inset to the label (14 padding + 34 chip + 14 gap). */
@Composable
private fun Hairline(color: Color) {
    val dimens = LocalXrayDimens.current
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = dimens.menuDividerStartPadding)
            .height(LocalXrayDimens.current.menuDividerHeight)
            .background(color),
    )
}

/** Forward chevron drawn by hand so it mirrors in RTL without an icon dependency. */
@Composable
private fun Chevron(color: Color) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dimens = LocalXrayDimens.current
    Canvas(Modifier.size(width = dimens.menuChevronWidth, height = dimens.menuChevronHeight)) {
        val w = size.width
        val h = size.height
        val (x0, x1) = if (rtl) w to 0f else 0f to w
        val p = Path().apply {
            moveTo(x0, 0f)
            lineTo(x1, h / 2f)
            lineTo(x0, h)
        }
        drawPath(
            p, color,
            style = Stroke(width = dimens.menuChevronStrokeWidth.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
