package com.v2ray.ang.ui.apppicker

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.GlassCard
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.glassInkFaint
import com.v2ray.ang.ui.compose.glassIsLight
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.verticalScrollbar
import android.graphics.Canvas as AndroidCanvas

class AppPickerActivity : BaseComponentActivity() {

    companion object {
        private const val EXTRA_SELECTED_PACKAGES = "selected_packages"
        private const val EXTRA_PICKER_TITLE = "picker_title"

        fun createIntent(
            context: Context,
            selectedPackages: Collection<String> = emptyList(),
            title: String? = null
        ): Intent = Intent(context, AppPickerActivity::class.java).apply {
            putStringArrayListExtra(EXTRA_SELECTED_PACKAGES, ArrayList(selectedPackages))
            title?.let { putExtra(EXTRA_PICKER_TITLE, it) }
        }

        fun getSelectedPackages(intent: Intent?): List<String> {
            return intent?.getStringArrayListExtra(EXTRA_SELECTED_PACKAGES).orEmpty()
        }
    }

    private val viewModel: AppPickerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initial = intent.getStringArrayListExtra(EXTRA_SELECTED_PACKAGES).orEmpty()
        viewModel.initialize(initial)
        viewModel.loadApps(this)
    }

    override fun finish() {
        setResult(
            RESULT_OK,
            Intent().apply {
                putStringArrayListExtra(EXTRA_SELECTED_PACKAGES, ArrayList(viewModel.getSelectedPackages()))
            }
        )
        super.finish()
    }

    @Composable
    override fun ScreenContent() {
        val apps by viewModel.displayedApps.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val selectedPackages by viewModel.selectedPackages.collectAsStateWithLifecycle()

        AppPickerScreen(
            title = resolveScreenTitle(),
            apps = apps,
            isLoading = isLoading,
            selectedPackages = selectedPackages,
            onBackClick = { finish() },
            onToggleApp = { viewModel.toggleApp(it) },
            onSearch = { viewModel.filterApps(it) },
            onSelectAll = { viewModel.selectAll() },
            onInvertSelection = { viewModel.invertSelection() }
        )
    }

    private fun resolveScreenTitle(): String {
        return intent.getStringExtra(EXTRA_PICKER_TITLE) ?: getString(R.string.per_app_proxy_settings)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppPickerScreen(
    title: String,
    apps: List<AppInfo>,
    isLoading: Boolean,
    selectedPackages: Set<String>,
    onBackClick: () -> Unit,
    onToggleApp: (String) -> Unit,
    onSearch: (String) -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit
) {
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val menuSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(searchQuery) {
        onSearch(searchQuery)
    }

    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            AppTopBar(
                title = title,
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
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScrollbar(listState),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 24.dp)
        ) {
            items(
                items = apps,
                key = { it.packageName },
                contentType = { "app-row" }
            ) { app ->
                PickerAppRow(
                    appName = app.appName,
                    packageName = app.packageName,
                    icon = app.appIcon,
                    checked = selectedPackages.contains(app.packageName),
                    onToggle = { onToggleApp(app.packageName) }
                )
                Spacer(modifier = Modifier.height(8.dp))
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
                GlassSheetTitle(text = title)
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
            }
        }
    }
}

/** .row-wrap plate for one selectable app. */
@Composable
private fun PickerAppRow(
    appName: String,
    packageName: String,
    icon: Any?,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val isLight = glassIsLight()
    val selectedTint = if (isLight) Color(0xFFE6F7EE) else Color(0xFF17301F)

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        shape = PickerRowShape,
        elevated = true
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(PickerRowShape)
                .background(if (checked) selectedTint.copy(alpha = 0.9f) else Color.Transparent)
                .clickable { onToggle() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(PickerIconShape)
                    .background(if (isLight) Color(0xFFF1F3F7) else Color(0xFF2E323B)),
                contentAlignment = Alignment.Center
            ) {
                PickerAppIcon(icon = icon)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = appName,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = packageName,
                    fontSize = 11.5.sp,
                    color = glassInkFaint(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(
                    checkedColor = Color(0xFF2FB26A),
                    uncheckedColor = glassInkFaint(),
                    checkmarkColor = Color.White
                )
            )
        }
    }
}

@Composable
private fun PickerAppIcon(icon: Any?, modifier: Modifier = Modifier) {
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
            val bitmap = remember(icon) { pickerDrawableToBitmap(icon) }
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = modifier.then(size),
                contentScale = ContentScale.Fit
            )
        }

        else -> Spacer(modifier = modifier.then(size))
    }
}

private fun pickerDrawableToBitmap(drawable: Drawable): Bitmap {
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

// Hoisted: the picker list can hold hundreds of rows and these shapes are
// identical for every one of them.
private val PickerRowShape = RoundedCornerShape(18.dp)
private val PickerIconShape = RoundedCornerShape(11.dp)
