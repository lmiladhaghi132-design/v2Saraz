package com.v2ray.ang.ui.perappproxy

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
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
import com.v2ray.ang.ui.compose.GlassCard
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.util.Utils

private val AccentGreen = Color(0xFF2FB26A)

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
    val menuSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(searchQuery) {
        onSearch(searchQuery)
    }

    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val pageBrush = Brush.verticalGradient(
        if (isLight) {
            listOf(Color(0xFFF5F7FB), Color(0xFFEBEEF4))
        } else {
            listOf(Color(0xFF15171B), Color(0xFF1B1E24))
        }
    )

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBrush),
        containerColor = Color.Transparent,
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
                            contentDescription = null,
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
        ModalBottomSheet(
            onDismissRequest = { showMenu = false },
            sheetState = menuSheetState,
            shape = GlassSheetShape,
            containerColor = glassSheetContainerColor(),
            tonalElevation = 0.dp,
            dragHandle = { GlassSheetHandle() }
        ) {
            Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 28.dp)) {
                GlassSheetTitle(text = stringResource(R.string.per_app_proxy_settings))
                GlassSheetItem(
                    title = stringResource(R.string.menu_item_select_all),
                    glyph = "\u2713",
                    onClick = { showMenu = false; onSelectAll() }
                )
                GlassSheetItem(
                    title = stringResource(R.string.menu_item_invert_selection),
                    glyph = "\u21C4",
                    onClick = { showMenu = false; onInvertSelection() }
                )
                GlassSheetItem(
                    title = stringResource(R.string.menu_item_select_proxy_app),
                    glyph = "\u2726",
                    onClick = { showMenu = false; onSelectProxyAuto() }
                )
                GlassDivider()
                GlassSheetItem(
                    title = stringResource(R.string.menu_item_import_proxy_app),
                    glyph = "\u2913",
                    onClick = { showMenu = false; onImportProxyApp() }
                )
                GlassSheetItem(
                    title = stringResource(R.string.menu_item_export_proxy_app),
                    glyph = "\u29C9",
                    onClick = { showMenu = false; onExportProxyApp() }
                )
            }
        }
    }
}

/** Glass card holding the two mode switches plus the info bubble. */
@Composable
private fun ModeCard(
    perAppProxyEnabled: Boolean,
    bypassApps: Boolean,
    onPerAppProxyChanged: (Boolean) -> Unit,
    onBypassAppsChanged: (Boolean) -> Unit,
    onInfoClick: () -> Unit
) {
    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 10.dp),
        shape = RoundedCornerShape(18.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.per_app_proxy_settings_enable),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = perAppProxyEnabled,
                onCheckedChange = onPerAppProxyChanged,
                modifier = Modifier.scale(0.8f),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AccentGreen
                )
            )
            GlassIconButton(
                painter = painterResource(R.drawable.ic_about_24dp),
                contentDescription = stringResource(R.string.summary_pref_per_app_proxy),
                onClick = onInfoClick,
                modifier = Modifier.padding(start = 4.dp)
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
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = bypassApps,
                onCheckedChange = onBypassAppsChanged,
                modifier = Modifier.scale(0.8f),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AccentGreen
                )
            )
        }
    }
}

/** Concept `.row-wrap`: white glass card, 36dp icon tile, green selection dot. */
@Composable
private fun AppGlassRow(
    appName: String,
    packageName: String,
    icon: Any?,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val selectedTint = if (isLight) Color(0xFFE6F7EE) else Color(0xFF17301F)
    val shape = AppRowShape

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        elevated = true
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (checked) selectedTint.copy(alpha = 0.9f) else Color.Transparent)
                .clickable { onToggle() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(AppIconShape)
                    .background(
                        if (isLight) Color(0xFFF1F3F7) else Color(0xFF2E323B)
                    ),
                contentAlignment = Alignment.Center
            ) {
                AppIcon(icon = icon)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = appName,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = packageName,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SelectDot(checked = checked)
        }
    }
}

/** Round selection indicator: green filled tick when on, thin ring when off. */
@Composable
private fun SelectDot(checked: Boolean) {
    val ring = MaterialTheme.colorScheme.outline
    Canvas(modifier = Modifier.size(22.dp)) {
        if (checked) {
            drawCircle(color = AccentGreen)
            val w = size.width
            val h = size.height
            val stroke = w * 0.11f
            drawLine(
                color = Color.White,
                start = Offset(w * 0.28f, h * 0.52f),
                end = Offset(w * 0.44f, h * 0.68f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(w * 0.44f, h * 0.68f),
                end = Offset(w * 0.73f, h * 0.34f),
                strokeWidth = stroke,
                cap = StrokeCap.Round
            )
        } else {
            val stroke = size.width * 0.08f
            drawCircle(
                color = ring.copy(alpha = 0.55f),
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
private val AppRowShape = RoundedCornerShape(18.dp)
private val AppIconShape = RoundedCornerShape(11.dp)
