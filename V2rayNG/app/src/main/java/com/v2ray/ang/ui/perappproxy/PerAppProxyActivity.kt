package com.v2ray.ang.ui.perappproxy

import com.v2ray.ang.ui.glass.GlassSheet
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.dto.AppInfo
import com.v2ray.ang.extension.toastInfo
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.Glass
import com.v2ray.ang.ui.compose.GlassCard
import com.v2ray.ang.ui.compose.LocalDarkTheme
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.ui.compose.glassSwitchColors
import com.v2ray.ang.ui.compose.rowSelectedFill
import com.v2ray.ang.ui.glass.glassClickable
import com.v2ray.ang.ui.glass.glassPalette
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetBody
import com.v2ray.ang.ui.compose.GlassSheetGroup
import com.v2ray.ang.ui.compose.GlassSheetIcons
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.util.Utils

class PerAppProxyActivity : BaseComponentActivity() {

    private val viewModel: PerAppProxyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.loadApps(this)
    }

    @Composable
    override fun ScreenContent() {
        val apps by viewModel.displayedApps.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val blacklist by viewModel.blacklist.collectAsStateWithLifecycle()
        val perAppProxyEnabled by viewModel.perAppProxyEnabled.collectAsStateWithLifecycle()
        val bypassApps by viewModel.bypassApps.collectAsStateWithLifecycle()

        PerAppProxyScreen(
            apps = apps,
            isLoading = isLoading,
            blacklist = blacklist,
            perAppProxyEnabled = perAppProxyEnabled,
            bypassApps = bypassApps,
            onBackClick = { finish() },
            onPerAppProxyChanged = { viewModel.setPerAppProxyEnabled(it) },
            onBypassAppsChanged = { viewModel.setBypassAppsEnabled(it) },
            onInfoClick = {
                toastInfo(R.string.summary_pref_per_app_proxy)
            },
            onToggleApp = { viewModel.toggle(it) },
            onSearch = { viewModel.filterApps(it) },
            onSelectAll = { viewModel.selectAll() },
            onInvertSelection = { viewModel.invertSelection() },
            onSelectProxyAuto = { viewModel.selectProxyAppAuto(this) },
            onImportProxyApp = {
                val content = Utils.getClipboard(applicationContext)
                viewModel.importProxyApp(content, this)
            },
            onExportProxyApp = {
                val export = viewModel.exportProxyApp()
                Utils.setClipboard(applicationContext, export)
                toastSuccess(R.string.toast_success)
            }
        )
    }
}

/**
 * Per-app proxy, rebuilt on the liquid-glass concept: a soft gradient page,
 * frosted bubble actions in the top bar, one glass card for the two mode
 * switches and one glass row per app with a green selection dot instead of the
 * old material checkbox. The overflow menu is a glass bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerAppProxyScreen(
    apps: List<AppInfo>,
    isLoading: Boolean,
    blacklist: Set<String>,
    perAppProxyEnabled: Boolean,
    bypassApps: Boolean,
    onBackClick: () -> Unit,
    onPerAppProxyChanged: (Boolean) -> Unit,
    onBypassAppsChanged: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
    onToggleApp: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onSelectProxyAuto: () -> Unit,
    onImportProxyApp: () -> Unit,
    onExportProxyApp: () -> Unit
) {
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(searchQuery) {
        onSearch(searchQuery)
    }

    val pal = currentGlassPalette()

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = pal.background,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.per_app_proxy_settings),
                onBackClick = onBackClick,
                isLoading = isLoading,
                isSearchActive = showSearch,
                searchQuery = searchQuery,
                onSearchQueryChange = { query ->
                    searchQuery = query
                },
                onSearchClose = {
                    searchQuery = ""
                    showSearch = false
                },
                searchPlaceholder = stringResource(R.string.menu_item_search),
                containerColor = Color.Transparent,
                actions = {
                    if (!showSearch) {
                        Box(Modifier.padding(end = 6.dp)) {
                            GlassIconButton(
                                painter = painterResource(R.drawable.ic_search_24dp),
                                contentDescription = stringResource(R.string.menu_item_search),
                                onClick = { showSearch = true }
                            )
                        }
                    }
                    Box(Modifier.padding(end = 10.dp)) {
                        GlassIconButton(
                            painter = painterResource(R.drawable.ic_more_vert_24dp),
                            contentDescription = stringResource(R.string.xray_more_actions),
                            onClick = { showMenu = true }
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            ModeCard(
                perAppProxyEnabled = perAppProxyEnabled,
                bypassApps = bypassApps,
                onPerAppProxyChanged = onPerAppProxyChanged,
                onBypassAppsChanged = onBypassAppsChanged,
                onInfoClick = onInfoClick
            )

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScrollbar(listState),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 4.dp,
                    bottom = 24.dp
                )
            ) {
                items(
                    items = apps,
                    key = { it.packageName },
                    contentType = { "app-glass-row" }
                ) { app ->
                    AppGlassRow(
                        appName = app.appName,
                        packageName = app.packageName,
                        icon = app.appIcon,
                        checked = blacklist.contains(app.packageName),
                        onToggle = { onToggleApp(app.packageName) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }

    if (showMenu) {
        GlassSheet(
            onDismissRequest = { showMenu = false },
            shape = GlassSheetShape,
            containerColor = glassSheetContainerColor(),
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }
        ) {
            GlassSheetBody(title = stringResource(R.string.per_app_proxy_settings)) {
                GlassSheetGroup {
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_select_all),
                        icon = GlassSheetIcons.selectAll(),
                        onClick = { showMenu = false; onSelectAll() }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_invert_selection),
                        icon = GlassSheetIcons.invert(),
                        onClick = { showMenu = false; onInvertSelection() }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_select_proxy_app),
                        icon = GlassSheetIcons.autoSelect(),
                        onClick = { showMenu = false; onSelectProxyAuto() }
                    )
                }
                Spacer(Modifier.height(12.dp))
                GlassSheetGroup {
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_import_proxy_app),
                        icon = GlassSheetIcons.paste(),
                        onClick = { showMenu = false; onImportProxyApp() }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.menu_item_export_proxy_app),
                        icon = GlassSheetIcons.copy(),
                        onClick = { showMenu = false; onExportProxyApp() }
                    )
                }
            }
        }
    }
}

/** Compact flat info button: 32 dp visual circle inside a 48 dp touch area, muted icon, no shadow. */
@Composable
private fun InfoCircleButton(contentDescription: String, onClick: () -> Unit) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .glassClickable(CircleShape, dark, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(pal.ink.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_about_24dp),
                contentDescription = null,
                tint = pal.muted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Flat card holding the two mode switches plus the info bubble. */
@Composable
private fun ModeCard(
    perAppProxyEnabled: Boolean,
    bypassApps: Boolean,
    onPerAppProxyChanged: (Boolean) -> Unit,
    onBypassAppsChanged: (Boolean) -> Unit,
    onInfoClick: () -> Unit
) {
    val pal = currentGlassPalette()
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
        shape = RoundedCornerShape(Glass.RadiusCard)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Label + compact info button sit together at the start; the switch ends the row,
            // on the same end edge as the "Bypass mode" switch below.
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.per_app_proxy_settings_enable),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = pal.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                InfoCircleButton(
                    contentDescription = stringResource(R.string.summary_pref_per_app_proxy),
                    onClick = onInfoClick
                )
            }
            Switch(
                checked = perAppProxyEnabled,
                onCheckedChange = onPerAppProxyChanged,
                modifier = Modifier.scale(0.8f),
                colors = glassSwitchColors()
            )
        }
        GlassDivider(modifier = Modifier.padding(horizontal = 14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.switch_bypass_apps_mode),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = pal.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = bypassApps,
                onCheckedChange = onBypassAppsChanged,
                modifier = Modifier.scale(0.8f),
                colors = glassSwitchColors()
            )
        }
    }
}

/** Flat app row: card fill + hairline; selected = 1.5 dp accent border + 6% accent fill. */
@Composable
private fun AppGlassRow(
    appName: String,
    packageName: String,
    icon: Any?,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val dark = LocalDarkTheme.current
    val pal = glassPalette(dark)
    val shape = AppRowShape

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(pal.card)
            .then(if (checked) Modifier.background(pal.rowSelectedFill()) else Modifier)
            .border(if (checked) 1.5.dp else 1.dp, if (checked) pal.accent else pal.hairline, shape)
            .semantics { selected = checked }
            .glassClickable(shape, dark, role = Role.Checkbox) { onToggle() }
            .heightIn(min = 56.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(AppIconShape)
                .background(pal.ink.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center
        ) {
            AppIcon(icon = icon)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = appName,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = pal.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = packageName,
                fontSize = 12.sp,
                color = pal.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        SelectDot(checked = checked)
    }
}

/** Round selection indicator: accent filled tick when on, thin muted ring when off. */
@Composable
private fun SelectDot(checked: Boolean) {
    val pal = currentGlassPalette()
    val ring = pal.muted
    val accent = pal.accent
    val tick = pal.onAccent
    Canvas(modifier = Modifier.size(22.dp)) {
        if (checked) {
            drawCircle(color = accent)
            val w = size.width
            val h = size.height
            val stroke = w * 0.11f
            drawLine(
                color = tick,
                start = Offset(w * 0.28f, h * 0.52f),
                end = Offset(w * 0.44f, h * 0.68f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = tick,
                start = Offset(w * 0.44f, h * 0.68f),
                end = Offset(w * 0.73f, h * 0.34f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        } else {
            val stroke = size.width * 0.08f
            drawCircle(
                color = ring,
                radius = (size.minDimension - stroke) / 2f,
                style = Stroke(width = stroke)
            )
        }
    }
}

@Composable
private fun AppIcon(icon: Any?, modifier: Modifier = Modifier) {
    val size = Modifier.size(28.dp)
    when (icon) {
        is Bitmap -> Image(
            bitmap = icon.asImageBitmap(),
            contentDescription = null,
            modifier = modifier.then(size),
            contentScale = ContentScale.Fit
        )

        is Int -> Image(
            painter = painterResource(id = icon),
            contentDescription = null,
            modifier = modifier.then(size),
            contentScale = ContentScale.Fit
        )

        is Drawable -> {
            val bitmap = remember(icon) { drawableToBitmap(icon) }
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = modifier.then(size),
                contentScale = ContentScale.Fit
            )
        }

        else -> Box(modifier = modifier.then(size))
    }
}

private fun drawableToBitmap(drawable: Drawable): Bitmap {
    if (drawable is BitmapDrawable) {
        return drawable.bitmap
    }
    val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 96
    val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 96
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

// Hoisted out of AppGlassRow: the per-app list can hold hundreds of rows and
// these shapes are identical for every one of them.
private val AppRowShape = RoundedCornerShape(22.dp)
private val AppIconShape = RoundedCornerShape(11.dp)
