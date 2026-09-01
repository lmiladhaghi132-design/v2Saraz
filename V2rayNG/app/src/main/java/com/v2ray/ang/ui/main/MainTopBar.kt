package com.v2ray.ang.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.GlassIconButton

/**
 * Top bar plus the Add (+) and More (⋮) actions.
 *
 * The Add/More menus are real bottom sheets (not popup dropdowns) so they
 * match the concept's `.sheet` treatment: rounded top corners, items grouped
 * with thin dividers, destructive rows painted red. See [ImportMenuContent]
 * and [MoreMenuContent] in MainImportMenu.kt for the row content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainTopBar(
    isLoading: Boolean,
    showSearch: Boolean,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSearchClose: () -> Unit,
    onSearchToggle: (Boolean) -> Unit,
    onMenuClick: () -> Unit,
    onAction: (MainAction) -> Unit,
    onDelAllConfig: () -> Unit,
    onDelDuplicateConfig: () -> Unit,
    onDelInvalidConfig: () -> Unit,
    // Short/landscape screens: shrinks the bar itself (via AppTopBar's own
    // compact mode) and the icon buttons/spacing built here, so the whole
    // top bar claims noticeably less height without losing any action.
    compact: Boolean = false
) {
    var showImportMenu by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    val importSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val moreSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val screenHeightDp = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    // Capped so a long sheet never fills the whole screen, matching the concept's 72vh cap.
    val maxSheetHeight =
        (screenHeightDp - statusBarHeight - navBarHeight - 20.dp) * 0.72f
    val isLight = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val sheetContainerColor = if (isLight) Color.White.copy(alpha = 0.97f) else Color(0xFF1B1F27).copy(alpha = 0.97f)
    val sheetShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)

    AppTopBar(
        title = stringResource(R.string.title_server),
        onBackClick = {},
        isLoading = isLoading,
        isSearchActive = showSearch,
        searchQuery = searchQuery,
        onSearchQueryChange = onSearchQueryChange,
        onSearchClose = onSearchClose,
        searchPlaceholder = stringResource(R.string.menu_item_search),
        // Transparent so the soft page gradient runs behind the bar.
        containerColor = Color.Transparent,
        compact = compact,
        // Every action is a 44dp frosted "bubble" (concept `.icon-btn`), shrunk
        // to 36dp in compact mode to match CompactTopBar's own icon sizing.
        navigationIcon = {
            Box(Modifier.padding(start = if (compact) 4.dp else 8.dp, end = 2.dp)) {
                if (showSearch) {
                    GlassIconButton(
                        painter = painterResource(R.drawable.ic_arrow_back_24dp),
                        contentDescription = "Back",
                        onClick = onSearchClose,
                        size = if (compact) 36.dp else 44.dp
                    )
                } else {
                    GlassIconButton(
                        painter = painterResource(R.drawable.ic_menu_24dp),
                        contentDescription = "Menu",
                        onClick = onMenuClick,
                        size = if (compact) 36.dp else 44.dp
                    )
                }
            }
        },
        actions = {
            if (!showSearch) {
                Box(Modifier.padding(end = if (compact) 4.dp else 6.dp)) {
                    GlassIconButton(
                        painter = painterResource(R.drawable.ic_search_24dp),
                        contentDescription = "filter",
                        onClick = { onSearchToggle(true) },
                        size = if (compact) 36.dp else 44.dp
                    )
                }
            }
            Box(Modifier.padding(end = if (compact) 4.dp else 6.dp)) {
                GlassIconButton(
                    painter = painterResource(R.drawable.ic_add_24dp),
                    contentDescription = "Add",
                    onClick = { showImportMenu = true },
                    size = if (compact) 36.dp else 44.dp
                )
            }
            Box(Modifier.padding(end = if (compact) 6.dp else 10.dp)) {
                GlassIconButton(
                    painter = painterResource(R.drawable.ic_more_vert_24dp),
                    contentDescription = "More",
                    onClick = { showMenu = true },
                    size = if (compact) 36.dp else 44.dp
                )
            }
        }
    )

    if (showImportMenu) {
        ModalBottomSheet(
            onDismissRequest = { showImportMenu = false },
            sheetState = importSheetState,
            shape = sheetShape,
            containerColor = sheetContainerColor,
            tonalElevation = 0.dp
        ) {
            Box(
                Modifier
                    .heightIn(max = maxSheetHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp)
            ) {
                ImportMenuContent(
                    onAction = { action ->
                        showImportMenu = false
                        onAction(action)
                    }
                )
            }
        }
    }

    if (showMenu) {
        ModalBottomSheet(
            onDismissRequest = { showMenu = false },
            sheetState = moreSheetState,
            shape = sheetShape,
            containerColor = sheetContainerColor,
            tonalElevation = 0.dp
        ) {
            Box(
                Modifier
                    .heightIn(max = maxSheetHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp)
            ) {
                MoreMenuContent(
                    onAction = { action ->
                        showMenu = false
                        onAction(action)
                    },
                    onDelAllConfig = { showMenu = false; onDelAllConfig() },
                    onDelDuplicateConfig = { showMenu = false; onDelDuplicateConfig() },
                    onDelInvalidConfig = { showMenu = false; onDelInvalidConfig() }
                )
            }
        }
    }
}