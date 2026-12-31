package com.v2ray.ang.ui.logcat

import com.v2ray.ang.ui.glass.GlassSheet
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.R
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar
import com.v2ray.ang.ui.compose.currentGlassPalette
import com.v2ray.ang.ui.compose.Glass
import com.v2ray.ang.ui.compose.GlassCard
import com.v2ray.ang.ui.compose.GlassDivider
import com.v2ray.ang.ui.compose.GlassIconButton
import com.v2ray.ang.ui.compose.GlassSheetHandle
import com.v2ray.ang.ui.compose.GlassSheetBody
import com.v2ray.ang.ui.compose.GlassSheetGroup
import com.v2ray.ang.ui.compose.GlassSheetItem
import com.v2ray.ang.ui.compose.GlassSheetShape
import com.v2ray.ang.ui.compose.GlassSheetTitle
import com.v2ray.ang.ui.compose.glassInkFaint
import com.v2ray.ang.ui.compose.glassInkSoft
import com.v2ray.ang.ui.compose.glassSheetContainerColor
import com.v2ray.ang.ui.compose.glassSurface
import com.v2ray.ang.ui.compose.verticalScrollbar
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LogcatActivity : BaseComponentActivity() {
    private val viewModel: LogcatViewModel by viewModels()

    // Own launcher with text/plain so the system keeps the ".txt" extension
    // (the shared FileChooserHelper is fixed to application/zip).
    private val saveLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val logText = viewModel.filteredLogs.value.joinToString("\n")
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = try {
                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    out.write(logText.toByteArray(Charsets.UTF_8))
                } != null
            } catch (e: Exception) {
                false
            }
            withContext(Dispatchers.Main) {
                if (ok) toastSuccess(R.string.toast_success) else toastError(R.string.toast_failure)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    @Composable
    override fun ScreenContent() {
        LogcatScreen(
            viewModel = viewModel,
            onBackClick = { finish() },
            onShareLogcat = { shareLogcat() },
            onSaveLogcat = { saveLogcat() }
        )
    }

    /** Save the current (filtered) logcat to a .txt file; file name = date + hour + minute. */
    private fun saveLogcat() {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        saveLauncher.launch("$timestamp.txt")
    }

    private fun shareLogcat() {
        lifecycleScope.launch(Dispatchers.IO) {
            val logText = viewModel.filteredLogs.value.joinToString("\n")

            val result = try {
                val shareDir = File(cacheDir, "shared_logs").apply {
                    mkdirs()
                }

                shareDir.listFiles()?.forEach { it.delete() }

                val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
                val logFile = File(shareDir, "v2rayNG_logcat_$timestamp.txt")
                logFile.writeText(logText, Charsets.UTF_8)

                val uri = FileProvider.getUriForFile(
                    this@LogcatActivity,
                    "${packageName}.cache",
                    logFile
                )

                uri to logFile.name
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    toast(e.localizedMessage ?: e.toString())
                }
                return@launch
            }

            withContext(Dispatchers.Main) {
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, result.first)
                    putExtra(Intent.EXTRA_SUBJECT, result.second)
                    putExtra(Intent.EXTRA_TITLE, result.second)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData.newUri(contentResolver, result.second, result.first)
                }

                startActivity(
                    Intent.createChooser(
                        shareIntent,
                        getString(R.string.logcat_share)
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun LogcatScreen(
    viewModel: LogcatViewModel,
    onBackClick: () -> Unit,
    onShareLogcat: () -> Unit,
    onSaveLogcat: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logs by viewModel.filteredLogs.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()

    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val pal = currentGlassPalette()

    Scaffold(
        containerColor = pal.background,
        contentWindowInsets = ScaffoldDefaults.contentWindowInsets,
        topBar = {
            AppTopBar(
                title = stringResource(R.string.title_logcat),
                onBackClick = onBackClick,
                isLoading = isLoading,
                isSearchActive = showSearch,
                searchQuery = searchQuery,
                onSearchQueryChange = {
                    searchQuery = it
                    viewModel.filter(it)
                },
                onSearchClose = {
                    searchQuery = ""
                    viewModel.filter("")
                    showSearch = false
                },
                searchPlaceholder = stringResource(R.string.menu_item_search),
                actions = {
                    if (!showSearch) {
                        GlassIconButton(
                            painter = painterResource(R.drawable.ic_search_24dp),
                            contentDescription = stringResource(R.string.menu_item_search),
                            onClick = { showSearch = true },
                            modifier = Modifier.padding(end = 8.dp)
                        )
                    }
                    GlassIconButton(
                        painter = painterResource(R.drawable.ic_more_vert_24dp),
                        contentDescription = stringResource(R.string.xray_more_actions),
                        onClick = { showMenu = true },
                        modifier = Modifier.padding(end = 10.dp)
                    )
                }
            )
        },
        floatingActionButton = {
            GlassIconButton(
                painter = painterResource(R.drawable.ic_restore_24dp),
                contentDescription = stringResource(R.string.pull_down_to_refresh),
                onClick = { viewModel.loadLogcat() },
                tint = pal.navSelected,
                size = 56.dp
            )
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScrollbar(listState),
            contentPadding = PaddingValues(
                start = 14.dp,
                end = 14.dp,
                top = 6.dp,
                bottom = 96.dp
            )
        ) {
            itemsIndexed(
                items = logs,
                key = { index, _ -> index },
                contentType = { _, _ -> "logcat-row" }
            ) { _, log ->
                LogcatItem(log = log, onLongClick = { Utils.setClipboard(context, log) })
                Spacer(modifier = Modifier.height(Glass.ItemGap))
            }
        }
    }

    if (showMenu) {
        GlassSheet(
            onDismissRequest = { showMenu = false },
            shape = GlassSheetShape,
            containerColor = glassSheetContainerColor(),
            dragHandle = { GlassSheetHandle() }
        ) {
            GlassSheetBody(title = stringResource(R.string.title_logcat)) {
                GlassSheetGroup {
                    GlassSheetItem(
                        title = stringResource(R.string.logcat_copy),
                        icon = painterResource(R.drawable.ic_copy),
                        onClick = {
                            showMenu = false
                            viewModel.copyLogcat()
                        }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.logcat_share),
                        icon = painterResource(R.drawable.ic_share_24dp),
                        onClick = {
                            showMenu = false
                            onShareLogcat()
                        }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.logcat_save),
                        icon = painterResource(R.drawable.ic_save_24dp),
                        onClick = {
                            showMenu = false
                            onSaveLogcat()
                        }
                    )
                    GlassDivider()
                    GlassSheetItem(
                        title = stringResource(R.string.logcat_clear),
                        icon = painterResource(R.drawable.ic_delete_24dp),
                        danger = true,
                        onClick = {
                            showMenu = false
                            scope.launch(Dispatchers.IO) { viewModel.clearLogcat() }
                        }
                    )
                }
            }
        }
    }
}

/** .row-wrap for a single log line: tag on top, monospace body below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LogcatItem(log: String, onLongClick: () -> Unit) {
    val (tag, content) = if (log.isEmpty()) {
        "" to ""
    } else {
        val parts = log.split("):", limit = 2)
        val tagPart = parts.first().split("(", limit = 2).first().trim()
        val contentPart = if (parts.size > 1) parts.last().trim() else ""
        tagPart to contentPart
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = {}, onLongClick = onLongClick)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            if (tag.isNotEmpty()) {
                Text(
                    text = tag,
                    color = currentGlassPalette().muted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (content.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = content,
                    color = currentGlassPalette().ink,
                    fontSize = 12.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}
