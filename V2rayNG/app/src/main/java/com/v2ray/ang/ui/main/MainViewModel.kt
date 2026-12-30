package com.v2ray.ang.ui.main

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.matchesPattern
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.ui.base.BaseViewModel
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.PatternSyntaxException
import kotlin.time.Duration.Companion.milliseconds

class MainViewModel(
    application: Application,
    private val dataSource: MainDataSource
) : BaseViewModel(application) {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
    private val preloadDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val disconnectedText: String = dataSource.getString(R.string.connection_not_connected)
    private val connectedText: String = dataSource.getString(R.string.connection_connected)
    private val initialRunningState: Boolean = dataSource.getLastKnownServiceRunning()

    // ---------- UI state ----------
    private val _uiState = MutableStateFlow(
        run {
            // If the VPN was already running when this ViewModel was (re)created - e.g. the app
            // was reopened after being closed - restore the usage the service accumulated in the
            // background instead of showing 0 until the next broadcast tick.
            val persistedTotals = if (initialRunningState) dataSource.getPersistedTrafficTotals() else 0L to 0L
            val persistedSelectedGroupId = dataSource.getSelectedSubscriptionId()
            val initialGroups = mapSubscriptionsToGroups(dataSource.getSubscriptions())
            val initialSelectedGroupId = when {
                initialGroups.any { it.id == persistedSelectedGroupId } -> persistedSelectedGroupId
                initialGroups.isNotEmpty() -> initialGroups.first().id
                else -> ""
            }
            LogUtil.d(
                AppConfig.TAG,
                "MainViewModel init: persisted selectedGroupId=\"$persistedSelectedGroupId\" " +
                    "initialGroupIds=${initialGroups.map { it.id }} initialSelected=\"$initialSelectedGroupId\""
            )
            MainUiState(
                groups = initialGroups,
                selectedGroupId = initialSelectedGroupId,
                selectedGuid = dataSource.getSelectServer(),
                // Reopening the app while still connected: show the persisted exit IP
                // for this config instantly instead of "Checking IP..." again.
                exitIp = if (initialRunningState) {
                    dataSource.getSelectServer()?.let { cachedExitIp(it) } ?: ""
                } else "",
                isRunning = initialRunningState,
                statusText = if (initialRunningState) connectedText else disconnectedText,
                confirmRemove = dataSource.getConfirmRemove(),
                doubleColumnDisplay = dataSource.getDoubleColumnDisplay(),
                pinnedGuids = dataSource.getPinnedGuids(),
                totalDownloadBytes = persistedTotals.first,
                totalUploadBytes = persistedTotals.second
            )
        }
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // ---------- Keyword filtering ----------
    @Volatile
    private var keywordFilter: String = ""
    private var filterJob: Job? = null

    // Last traffic-counter sample, for deriving instantaneous up/down speed.
    private var lastTrafficSampleMs: Long = 0L
    private var lastSampleDownloadBytes: Long = -1L
    private var lastSampleUploadBytes: Long = -1L

    // ---------- Groups & cache ----------
    private val cacheMutex = Mutex()
    private val groupDataCache = mutableMapOf<String, List<ServersCache>>()
    private val groupPageFlows = ConcurrentHashMap<String, MutableStateFlow<List<ServersCache>>>()
    private val groupLoadMutexes = ConcurrentHashMap<String, Mutex>()
    private val serverOrderPersistenceJobs = mutableMapOf<String, Job>()

    private var setupGroupJob: Job? = null
    private var preloadJob: Job? = null
    private var selectedGroupLoadJob: Job? = null
    private var reloadJob: Job? = null

    @Volatile
    private var testingGroupId: String? = null

    /** Last Auto on/off value the group list was synced with; null = never (sync on first load). */
    @Volatile
    private var lastAutoEnabled: Boolean? = null

    /** Only a response carrying this token may complete the active Connect Pill test. */
    @Volatile
    private var activeCurrentPingRequestId: Long = 0L

    /**
     * The single exit-IP lookup (island auto-check and manual Check IP share it).
     * [ipCheckGeneration] invalidates a lookup that was started for a previous
     * connection / Auto server so its late result can never overwrite the new one.
     */
    private var ipCheckJob: Job? = null

    @Volatile
    private var ipCheckGeneration: Long = 0L

    /** Config whose cached exit IP was already silently revalidated this session. */
    @Volatile
    private var ipSilentRevalidatedGuid: String? = null

    private val initialPageReady = CompletableDeferred<Unit>()

    // ---------- Service events ----------
    init {
        collectServiceEvents()
        setupGroupTab()
    }

    private fun collectServiceEvents() {
        viewModelScope.launch {
            dataSource.mainServiceEvent.collect { event ->
                handleServiceEvent(event)
            }
        }
        viewModelScope.launch {
            delay(1.milliseconds)
            dataSource.requestServiceState()
        }
    }

    private fun handleServiceEvent(event: MainServiceEvent) {
        when (event) {
            MainServiceEvent.StateRunning -> updateRunningState(true, clearTestingText = false)
            MainServiceEvent.StateNotRunning -> updateRunningState(false, clearTestingText = false)
            MainServiceEvent.StateStartSuccess -> {
                toastSuccess(R.string.toast_services_success)
                updateRunningState(true, requestAutoTest = true)
            }

            is MainServiceEvent.StateStartFailure -> {
                val error = event.errorMessage
                if (error.isNotBlank()) {
                    toastError(error)
                } else {
                    toastError(R.string.toast_services_failure)
                }
                updateRunningState(false)
            }

            MainServiceEvent.StateStopSuccess -> updateRunningState(false)
            is MainServiceEvent.MeasureDelaySuccess -> {
                if (event.requestId == activeCurrentPingRequestId && event.requestId != 0L) {
                    activeCurrentPingRequestId = 0L
                    val content = event.content
                    val latencyMs = parseLatencyMs(content)
                    // Ping and Check-IP are strictly independent. Never mine an IP
                    // from a ping response — that would make the pill falsely reveal
                    // the IP as if the user pressed Check-IP.
                    val cleanText = if (latencyMs != null) "${latencyMs}ms" else content
                    _uiState.update {
                        it.copy(
                            statusText = cleanText,
                            pingResultRequestId = event.requestId,
                            pingResultText = cleanText
                        )
                    }
                }
            }

            is MainServiceEvent.MeasureConfigSuccess -> {
                _uiState.update { it.copy(testingGuids = it.testingGuids - event.guid) }
                viewModelScope.launch(ioDispatcher) {
                    val gid = testingGroupId ?: uiState.value.selectedGroupId
                    cacheMutex.withLock { groupDataCache.remove(gid) }
                    updateGroupUi(gid, loadGroup(gid, forceRefresh = true))
                }
            }

            is MainServiceEvent.MeasureConfigNotify -> {
                _uiState.update {
                    it.copy(
                        statusText = "${dataSource.getString(R.string.connection_test_testing)} ${event.progress}"
                    )
                }
            }

            is MainServiceEvent.MeasureConfigFinish -> {
                if (event.finishedCount == "0") {
                    onTestsFinished()
                }
            }

            is MainServiceEvent.UsageUpdate -> {
                val now = System.currentTimeMillis()
                var downloadSpeed: Long? = null
                var uploadSpeed: Long? = null
                if (lastSampleDownloadBytes < 0L || lastTrafficSampleMs <= 0L) {
                    // First sample of a session: baseline only, no speed yet.
                    lastTrafficSampleMs = now
                    lastSampleDownloadBytes = event.totalDownloadBytes
                    lastSampleUploadBytes = event.totalUploadBytes
                    downloadSpeed = 0L
                    uploadSpeed = 0L
                } else {
                    val dtMs = now - lastTrafficSampleMs
                    if (dtMs >= 500L) {
                        // Counter reset (service restart) shows as a negative delta: report
                        // 0 for that window and re-baseline instead of a bogus spike.
                        downloadSpeed = speedBps(event.totalDownloadBytes - lastSampleDownloadBytes, dtMs)
                        uploadSpeed = speedBps(event.totalUploadBytes - lastSampleUploadBytes, dtMs)
                        lastTrafficSampleMs = now
                        lastSampleDownloadBytes = event.totalDownloadBytes
                        lastSampleUploadBytes = event.totalUploadBytes
                    }
                    // Samples closer than 500 ms keep the old baseline, so the next
                    // computation covers a longer, less jittery window.
                }
                _uiState.update {
                    it.copy(
                        totalDownloadBytes = event.totalDownloadBytes,
                        totalUploadBytes = event.totalUploadBytes,
                        downloadSpeedBps = downloadSpeed ?: it.downloadSpeedBps,
                        uploadSpeedBps = uploadSpeed ?: it.uploadSpeedBps
                    )
                }
            }

            is MainServiceEvent.AutoStatusUpdate -> {
                // Detect the switch outside the state update (no side effects in
                // update{}): a new switch timestamp means Auto moved to another
                // server, so the exit IP must be re-checked for the island.
                val prevAuto = uiState.value.autoStatus
                val nextAuto = event.status
                val autoSwitched = nextAuto != null && nextAuto.lastSwitchWallMs > 0L &&
                    nextAuto.lastSwitchWallMs != prevAuto?.lastSwitchWallMs
                // Null status = Auto not running. Switch events are written to logcat by AutoRuntime.
                _uiState.update { it.copy(autoStatus = event.status) }
                if (autoSwitched) {
                    // New exit server: drop the stale IP and re-check (retrying
                    // until the new tunnel answers). Flag/country/ms already
                    // follow live.current / live.latencyMs in the island.
                    checkCurrentServerIp(forceRestart = true, waitForAutoSettle = true)
                }
            }
        }
    }

    // ---------- Public state accessors ----------
    fun serversForGroup(groupId: String): StateFlow<List<ServersCache>> =
        groupPageFlows.computeIfAbsent(groupId) { MutableStateFlow(emptyList()) }
            .asStateFlow()

    private fun mutableServersForGroup(groupId: String): MutableStateFlow<List<ServersCache>> =
        groupPageFlows.computeIfAbsent(groupId) { MutableStateFlow(emptyList()) }

    private fun currentServers(): List<ServersCache> =
        mutableServersForGroup(uiState.value.selectedGroupId).value

    // ---------- Action handler ----------
    fun onAction(action: MainAction) {
        when (action) {
            MainAction.Initialize -> initialize()
            MainAction.RefreshGroups -> setupGroupTab(forceRefresh = true)
            MainAction.TestAllServers -> testAllRealPing(true)
            MainAction.TestRealAllServers -> testAllRealPing()
            MainAction.CancelTesting -> cancelAllPing()
            MainAction.RemoveAllServers -> removeAllServerAsync()
            MainAction.RemoveDuplicateServers -> removeDuplicateServerAsync()
            MainAction.RemoveInvalidServers -> removeInvalidServerAsync()
            MainAction.SortByTestResults -> sortByTestResultsAsync()
            MainAction.UpdateSubscriptions -> importConfigViaSub()
            MainAction.ExportAll -> exportAllAsync()
            MainAction.CheckIpCurrentServer -> checkCurrentServerIp(forceRestart = true)
            MainAction.RevalidateIpCurrentServer -> checkCurrentServerIp(silent = true)
            is MainAction.SelectGroup -> subscriptionIdChanged(action.groupId)
            is MainAction.SelectServer -> updateSelectedGuid(action.guid)
            is MainAction.RemoveServer -> removeServerAndRefresh(action.guid)
            is MainAction.TestSingleServer -> testSingleServerRealPing(action.guid)
            is MainAction.TogglePinServer -> togglePinnedServer(action.guid)
            is MainAction.Search -> filterConfig(action.query)
            is MainAction.ImportBatchConfig -> importBatchConfig(action.configText)
            is MainAction.LocateHandled -> consumeLocateTarget(action.target)
            is MainAction.ShareQRCode -> {
                val bitmap = dataSource.share2QRCode(action.guid)
                _uiState.update { it.copy(shareQRCodeBitmap = bitmap) }
            }

            MainAction.DismissQRCodeDialog -> {
                _uiState.update { it.copy(shareQRCodeBitmap = null) }
            }

            MainAction.ToggleService,
            MainAction.CancelConnecting,
            is MainAction.TestCurrentServer,
            MainAction.ImportQRcode,
            MainAction.ImportClipboard,
            MainAction.ImportConfigLocal,
            is MainAction.ImportManually,
            MainAction.RestartService,
            MainAction.LocateSelectedServer,
            is MainAction.EditServer,
            is MainAction.ShareClipboard,
            is MainAction.ShareFullContent -> {
                // Handled by Activity via its onAction lambda
            }
        }
    }

    // ---------- Initialization ----------
    fun initialize() {
        viewModelScope.launch(preloadDispatcher) {
            try {
                initialPageReady.await()
                delay(32.milliseconds)
                dataSource.initAssets()
                dataSource.syncSubscriptions()
                // Existing default-group servers get their Auto group on first launch after update.
                if (AngConfigManager.findSmartPolicyGroupGuid(AppConfig.DEFAULT_SUBSCRIPTION_ID) == null &&
                    AngConfigManager.refreshSmartPolicyGroup(AppConfig.DEFAULT_SUBSCRIPTION_ID, "Default")
                ) {
                    setupGroupTab(forceRefresh = true)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Main background initialization failed", error)
            }
        }
    }

    fun refreshUiSettings() {
        _uiState.update {
            it.copy(
                confirmRemove = dataSource.getConfirmRemove(),
                doubleColumnDisplay = dataSource.getDoubleColumnDisplay()
            )
        }
    }

    // ---------- Group & server loading ----------
    private suspend fun buildServersCache(guids: List<String>): List<ServersCache> =
        guids.mapNotNull { guid ->
            currentCoroutineContext().ensureActive()
            val profile = dataSource.decodeServerConfig(guid) ?: return@mapNotNull null
            val affiliation = dataSource.decodeAffiliationInfo(guid)
            ServersCache(
                guid = guid,
                profile = profile.copy(),
                testDelayMillis = affiliation?.testDelayMillis ?: 0L,
                testDelayString = affiliation?.getTestDelayString().orEmpty()
            )
        }

    private suspend fun loadGroup(
        groupId: String,
        forceRefresh: Boolean = false
    ): List<ServersCache> {
        val loadMutex = groupLoadMutexes.computeIfAbsent(groupId) { Mutex() }
        return loadMutex.withLock {
            if (!forceRefresh) {
                cacheMutex.withLock { groupDataCache[groupId]?.let { return@withLock it } }
            }
            val servers = buildServersCache(dataSource.getServerGuidList(groupId))
            currentCoroutineContext().ensureActive()
            cacheMutex.withLock { groupDataCache[groupId] = servers }
            servers
        }
    }

    private fun applyKeywordFilter(servers: List<ServersCache>): List<ServersCache> {
        val keyword = keywordFilter.trim()
        if (keyword.isEmpty()) return servers
        val regex = try {
            Regex(keyword, RegexOption.IGNORE_CASE)
        } catch (_: PatternSyntaxException) {
            return servers
        }
        return servers.filter { cache ->
            val profile = cache.profile
            profile.remarks.matchesPattern(regex, keyword) ||
                    profile.description.orEmpty().matchesPattern(regex, keyword) ||
                    profile.server.orEmpty().matchesPattern(regex, keyword) ||
                    profile.configType.name.matchesPattern(regex, keyword)
        }
    }

    /**
     * The Auto entry is always fixed at the very top of its group; pinned configs
     * float below it; the rest keep their order. Sorting by test results, drag
     * reorder and unpinning can never move Auto away from the top.
     */
    private fun applyPinOrder(servers: List<ServersCache>): List<ServersCache> {
        val pinned = uiState.value.pinnedGuids
        return servers.sortedWith(
            compareByDescending<ServersCache> { AutoGroupManager.isAutoManaged(it.profile) }
                .thenByDescending { it.guid in pinned }
        )
    }

    private fun updateGroupUi(groupId: String, servers: List<ServersCache>) {
        mutableServersForGroup(groupId).value = applyPinOrder(applyKeywordFilter(servers))
    }

    fun togglePinnedServer(guid: String) {
        // Auto is permanently pinned at the top; it cannot be unpinned.
        val profile = MmkvManager.decodeServerConfig(guid)
        if (profile != null && AutoGroupManager.isAutoManaged(profile)) {
            if (guid !in uiState.value.pinnedGuids) {
                val updated = uiState.value.pinnedGuids + guid
                _uiState.update { it.copy(pinnedGuids = updated) }
                viewModelScope.launch(ioDispatcher) { dataSource.setPinnedGuids(updated) }
            }
            return
        }
        val current = uiState.value.pinnedGuids
        val updated = if (guid in current) current - guid else current + guid
        _uiState.update { it.copy(pinnedGuids = updated) }
        viewModelScope.launch(ioDispatcher) {
            dataSource.setPinnedGuids(updated)
            val snapshot = cacheMutex.withLock { groupDataCache.toMap() }
            snapshot.forEach { (cachedGroupId, servers) ->
                updateGroupUi(cachedGroupId, servers)
            }
        }
    }

    private fun subscriptionInfoFor(groupId: String): SubscriptionInfoUi? {
        if (groupId.isBlank()) return null
        val item = dataSource.getSubscriptionItem(groupId) ?: return null
        if (!item.subscriptionUserInfoAvailable) return null
        val hasTraffic = item.trafficUploadBytes >= 0L ||
                item.trafficDownloadBytes >= 0L ||
                item.trafficTotalBytes >= 0L
        val hasExpiry = item.expireEpochSeconds > 0L
        if (!hasTraffic && !hasExpiry) return null
        return SubscriptionInfoUi(
            subscriptionId = groupId,
            remarks = item.remarks,
            url = item.url,
            uploadBytes = item.trafficUploadBytes,
            downloadBytes = item.trafficDownloadBytes,
            totalBytes = item.trafficTotalBytes,
            expireEpochSeconds = item.expireEpochSeconds
        )
    }

    private fun mapSubscriptionsToGroups(subscriptions: List<SubscriptionCache>): List<GroupMapItem> =
        subscriptions.map { GroupMapItem(id = it.guid, remarks = it.subscription.remarks) }

    /**
     * Reads subscriptions and resolves which group should be selected.
     *
     * No delays, no retries: this is a synchronous, deterministic read.
     * If it resolves to the wrong group, that means the underlying data
     * (dataSource.getSubscriptions() or dataSource.getSelectedSubscriptionId())
     * was already wrong *before* this ran -- the LogUtil.d calls below are
     * there to prove exactly what this function saw, instead of guessing.
     *
     * groups and the resolved selection always come from the same read, so
     * selectedGroupId never points at a group missing from the groups list
     * the UI renders.
     */
    private fun loadGroupsAndResolveSelection(): Pair<List<GroupMapItem>, String> {
        val groups = mapSubscriptionsToGroups(dataSource.getSubscriptions())
        val current = uiState.value.selectedGroupId

        LogUtil.d(
            AppConfig.TAG,
            "loadGroupsAndResolveSelection: persistedCurrent=$current " +
                    "groupIds=${groups.map { it.id }}"
        )

        val resolved = when {
            groups.isEmpty() -> ""
            groups.any { it.id == current } -> current
            else -> groups.first().id
        }

        if (resolved != current) {
            LogUtil.d(
                AppConfig.TAG,
                "loadGroupsAndResolveSelection: FALLBACK current=\"$current\" not found in " +
                        "groupIds=${groups.map { it.id }} -> resolved=\"$resolved\" (persisting)"
            )
            dataSource.setSelectedSubscriptionId(resolved)
        }

        return groups to resolved
    }

    private fun radialPreloadOrder(groups: List<GroupMapItem>, selectedIndex: Int): List<String> {
        if (groups.isEmpty()) return emptyList()
        val result = ArrayList<String>((groups.size - 1).coerceAtLeast(0))
        for (distance in 1 until groups.size) {
            val right = selectedIndex + distance
            val left = selectedIndex - distance
            if (right in groups.indices) result += groups[right].id
            if (left in groups.indices) result += groups[left].id
        }
        return result
    }

    /**
     * Applies the Settings Auto toggle to every group: refresh() removes the Auto entry
     * when disabled and (re)creates it pinned at the top when enabled. Returns true when
     * the setting had changed since the last sync. If the selected server was a removed
     * Auto entry, selection falls back to the first remaining server of its group
     * (or of any group), never leaving a dangling guid.
     */
    private fun syncAutoSettingIfChanged(): Boolean {
        val enabled = MmkvManager.decodeSettingsBool("pref_smart_group_enabled", true)
        if (lastAutoEnabled == enabled) return false
        lastAutoEnabled = enabled
        val subscriptions = dataSource.getSubscriptions()
        subscriptions.forEach { AngConfigManager.refreshSmartPolicyGroupFor(it.guid) }
        // Default group may not appear as a subscription row.
        if (subscriptions.none { it.guid == AppConfig.DEFAULT_SUBSCRIPTION_ID }) {
            AngConfigManager.refreshSmartPolicyGroupFor(AppConfig.DEFAULT_SUBSCRIPTION_ID)
        }
        val selected = dataSource.getSelectServer()
        if (!selected.isNullOrEmpty() && MmkvManager.decodeServerConfig(selected) == null) {
            val fallback = subscriptions.firstNotNullOfOrNull { sub ->
                dataSource.getServerGuidList(sub.guid).firstOrNull()
            } ?: dataSource.getServerGuidList(AppConfig.DEFAULT_SUBSCRIPTION_ID).firstOrNull()
            if (fallback != null) dataSource.setSelectServer(fallback)
        }
        return true
    }

    fun setupGroupTab(forceRefresh: Boolean = false): Job {
        LogUtil.d(
            AppConfig.TAG,
            "setupGroupTab called: forceRefresh=$forceRefresh currentUiState.selectedGroupId=" +
                    "\"${uiState.value.selectedGroupId}\""
        )
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()

        return viewModelScope.launch(ioDispatcher) {
            try {
                // Turning Auto off/on in Settings only flips a pref; nothing rebuilt the
                // Auto entries, so a disabled Auto stayed in the list. Sync on change
                // (and once on first load, to heal state left by older versions).
                if (syncAutoSettingIfChanged()) {
                    cacheMutex.withLock { groupDataCache.clear() }
                }
                if (forceRefresh) {
                    cacheMutex.withLock { groupDataCache.clear() }
                }
                val (groups, selectedGroup) = loadGroupsAndResolveSelection()
                val validIds = groups.mapTo(HashSet()) { it.id }
                groupPageFlows.keys.removeAll { it !in validIds }
                groupLoadMutexes.keys.removeAll { it !in validIds }

                _uiState.update {
                    it.copy(
                        groups = groups,
                        selectedGroupId = selectedGroup,
                        selectedGuid = dataSource.getSelectServer(),
                        pinnedGuids = dataSource.getPinnedGuids(),
                        subscriptionInfoByGroup = groups.mapNotNull { group ->
                            subscriptionInfoFor(group.id)?.let { info -> group.id to info }
                        }.toMap()
                    )
                }
                groups.forEach { mutableServersForGroup(it.id) }

                if (groups.isEmpty()) {
                    cacheMutex.withLock { groupDataCache.clear() }
                    return@launch
                }

                val selectedServers = loadGroup(selectedGroup, forceRefresh)
                updateGroupUi(selectedGroup, selectedServers)

                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }

                val selectedIndex =
                    groups.indexOfFirst { it.id == selectedGroup }.coerceAtLeast(0)
                val preloadOrder = radialPreloadOrder(groups, selectedIndex)
                preloadJob = viewModelScope.launch(preloadDispatcher) {
                    preloadOrder.forEach { groupId ->
                        ensureActive()
                        delay(32.milliseconds)
                        val servers = loadGroup(groupId, forceRefresh)
                        updateGroupUi(groupId, servers)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to set up group tabs", error)
            } finally {
                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }
            }
        }.also { setupGroupJob = it }
    }

    // ---------- Business actions (coroutine-based) ----------
    private fun importBatchConfig(configText: String) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    // Plain configs (clipboard / QR / file, one or many) always land in the
                    // Default group, never in whichever subscription is selected. Subscription
                    // links in the same text are still parsed separately by AngConfigManager
                    // and create/use their own subscription group.
                    val (count, countSub) = dataSource.importBatchConfig(
                        configText, AppConfig.DEFAULT_SUBSCRIPTION_ID, true
                    )
                    when {
                        count > 0 -> {
                            toast(dataSource.getString(R.string.title_import_config_count, count))
                            setupGroupTab(forceRefresh = true)
                        }

                        countSub > 0 -> setupGroupTab(forceRefresh = true)
                        else -> toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Failed to import batch config", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    /** Update one subscription (Happ-style group header refresh), without changing the selected group. */
    fun updateSubscription(groupId: String) = importConfigViaSub(groupId)

    private fun importConfigViaSub(subId: String = uiState.value.selectedGroupId) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val result = if (subId.isEmpty()) {
                        dataSource.updateConfigViaSubAll()
                    } else {
                        val item = dataSource.getSubscriptionItem(subId) ?: return@withContext
                        dataSource.updateConfigViaSub(SubscriptionCache(subId, item))
                    }
                    when {
                        result.successCount + result.failureCount + result.skipCount == 0 ->
                            toast(R.string.title_update_subscription_no_subscription)

                        result.successCount > 0 && result.failureCount + result.skipCount == 0 ->
                            toast(dataSource.getString(R.string.title_update_config_count, result.configCount))

                        else ->
                            toast(dataSource.getString(R.string.title_update_subscription_result, result.configCount, result.successCount, result.failureCount, result.skipCount))
                    }
                    if (result.configCount > 0) {
                        setupGroupTab(forceRefresh = true)
                        refreshSelectedGuid()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Subscription update failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun exportAllAsync(groupId: String = uiState.value.selectedGroupId) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val list = if (groupId.isEmpty() && keywordFilter.isEmpty()) {
                        dataSource.getServerGuidList("")
                    } else {
                        mutableServersForGroup(groupId).value.map { it.guid }
                    }
                    val ret = dataSource.shareNonCustomConfigsToClipboard(list)
                    if (ret > 0) {
                        toast(dataSource.getString(R.string.title_export_config_count, ret))
                    } else {
                        toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Export failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun removeAllServerAsync(groupId: String = uiState.value.selectedGroupId) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count =
                        if (groupId.isEmpty() && keywordFilter.isEmpty()) {
                            dataSource.removeAllServer()
                        } else {
                            val guids = mutableServersForGroup(groupId).value
                                .filter { !AutoGroupManager.isAutoManaged(it.profile) }
                                .map { it.guid }
                                .filter { it != dataSource.getSelectServer() }
                            val subIds = guids.mapNotNull { MmkvManager.decodeServerConfig(it)?.subscriptionId }.toSet()
                            guids.forEach { dataSource.removeServer(it) }
                            subIds.forEach { AngConfigManager.refreshSmartPolicyGroupFor(it) }
                            guids.size
                        }
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                    }
                    setupGroupTab(forceRefresh = true)
                    toast(dataSource.getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete all failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun removeDuplicateServerAsync(groupId: String = uiState.value.selectedGroupId) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val seen = HashSet<ProfileItem>()
                    val duplicates = ArrayList<String>()
                    // The selected server goes first, so it is the copy that survives.
                    val selected = dataSource.getSelectServer()
                    mutableServersForGroup(groupId).value.sortedByDescending { it.guid == selected }.forEach { server ->
                        val profile = server.profile
                        if (!AutoGroupManager.isAutoManaged(profile) &&
                            !profile.configType.isComplexType()
                        ) {
                            val identity = profile.duplicateIdentity()
                            if (!seen.add(identity)) duplicates += server.guid
                        }
                    }
                    val dupSubIds = duplicates.mapNotNull { MmkvManager.decodeServerConfig(it)?.subscriptionId }.toSet()
                    duplicates.forEach { dataSource.removeServer(it) }
                    dupSubIds.forEach { AngConfigManager.refreshSmartPolicyGroupFor(it) }
                    setupGroupTab(forceRefresh = true)
                    toast(dataSource.getString(R.string.title_del_duplicate_config_count, duplicates.size))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete duplicate failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    fun removeInvalidServerAsync(groupId: String = uiState.value.selectedGroupId) {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count = removeInvalidServerInternal(groupId)
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                        setupGroupTab(forceRefresh = true)
                    }
                    toast(dataSource.getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete invalid failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerInternal(groupId: String): Int {
        val visibleServersOnly = groupId.isNotEmpty() || keywordFilter.isNotBlank()
        return if (visibleServersOnly) {
            mutableServersForGroup(groupId).value
                .filter { !AutoGroupManager.isAutoManaged(it.profile) }
                .sumOf { server ->
                    dataSource.removeInvalidServerByGuid(server.guid)
                }
        } else {
            dataSource.removeInvalidServersInGroup("")
        }
    }

    private fun sortByTestResultsAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    sortByTestResultsInternal()
                    cacheMutex.withLock { groupDataCache.clear() }
                    setupGroupTab(forceRefresh = true)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Sort by test results failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun sortByTestResultsInternal() {
        val subs = if (uiState.value.selectedGroupId.isEmpty()) {
            dataSource.getSubsList()
        } else {
            listOf(uiState.value.selectedGroupId)
        }
        subs.forEach { dataSource.sortByTestResultsForSub(it) }
    }

    fun subscriptionIdChanged(id: String) {
        if (_uiState.value.groups.none { it.id == id }) {
            LogUtil.d(
                AppConfig.TAG,
                "subscriptionIdChanged: IGNORED id=\"$id\" not in current groups=" +
                        "${_uiState.value.groups.map { it.id }}"
            )
            return
        }
        mutableServersForGroup(id)
        if (uiState.value.selectedGroupId != id) {
            LogUtil.d(
                AppConfig.TAG,
                "subscriptionIdChanged: PERSIST \"${uiState.value.selectedGroupId}\" -> \"$id\""
            )
            dataSource.setSelectedSubscriptionId(id)
        }
        _uiState.update { it.copy(selectedGroupId = id) }
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            try {
                updateGroupUi(id, loadGroup(id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load selected group: $id", error)
            }
        }
    }

    fun reloadAllGroups(groupIds: List<String>) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch(preloadDispatcher) {
            val selected = uiState.value.selectedGroupId
            val order = buildList {
                if (selected in groupIds) add(selected)
                addAll(groupIds.filter { it != selected })
            }
            order.forEachIndexed { index, groupId ->
                ensureActive()
                if (index > 0) delay(32.milliseconds)
                updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
            }
        }
    }

    fun filterConfig(keyword: String) {
        if (keyword == keywordFilter) return
        keywordFilter = keyword
        filterJob?.cancel()
        filterJob = viewModelScope.launch(defaultDispatcher) {
            delay(300.milliseconds)
            val snapshot = cacheMutex.withLock { groupDataCache.toMap() }
            ensureActive()
            snapshot.forEach { (groupId, servers) ->
                ensureActive()
                updateGroupUi(groupId, servers)
            }
        }
    }

    fun updateSelectedGuid(guid: String) {
        dataSource.setSelectServer(guid)
        if (guid != uiState.value.selectedGuid) ipSilentRevalidatedGuid = null
        _uiState.update {
            it.copy(
                selectedGuid = guid,
                // New config: its own cached exit IP (instant) or blank (fresh check).
                exitIp = if (it.isRunning) cachedExitIp(guid) ?: "" else it.exitIp,
                isCheckingIp = if (it.isRunning) false else it.isCheckingIp
            )
        }
    }

    /** Re-syncs the UI with the real service state (broadcasts can be missed while backgrounded). */
    fun refreshServiceState() {
        dataSource.requestServiceState()
    }

    fun refreshSelectedGuid() {
        _uiState.update { it.copy(selectedGuid = dataSource.getSelectServer()) }
    }

    fun removeServerAndRefresh(guid: String) {
        // Auto can never be deleted, by swipe or any other option.
        val target = MmkvManager.decodeServerConfig(guid)
        if (target != null && AutoGroupManager.isAutoManaged(target)) {
            toast(R.string.toast_action_not_allowed)
            return
        }
        if (guid == uiState.value.selectedGuid) {
            toast(R.string.toast_action_not_allowed)
            return
        }
        viewModelScope.launch(ioDispatcher) {
            val removed = MmkvManager.decodeServerConfig(guid)
            dataSource.removeServer(guid)
            if (removed != null && !AutoGroupManager.isAutoManaged(removed)) {
                AngConfigManager.refreshSmartPolicyGroupFor(removed.subscriptionId)
            }
            cacheMutex.withLock { groupDataCache.clear() }
            setupGroupTab(forceRefresh = true).join()
        }
    }

    fun moveServer(groupId: String, fromPosition: Int, toPosition: Int) {
        val servers = mutableServersForGroup(groupId).value.toMutableList()
        if (!servers.moveItem(fromPosition, toPosition)) return
        // Dragging can never move Auto away from the top (or push another row above it).
        val autoFirst = servers.sortedByDescending {
            AutoGroupManager.isAutoManaged(it.profile)
        }
        servers.clear()
        servers.addAll(autoFirst)
        val guids = servers.map { it.guid }
        mutableServersForGroup(groupId).value = servers
        val previousPersistenceJob = serverOrderPersistenceJobs[groupId]
        serverOrderPersistenceJobs[groupId] = viewModelScope.launch(ioDispatcher) {
            previousPersistenceJob?.join()
            dataSource.encodeServerList(guids, groupId)
            cacheMutex.withLock { groupDataCache[groupId] = servers }
        }
    }

    /**
     * Applies a new display order for the real subscriptions (the virtual "All" entry, id "",
     * always stays first). The UI updates immediately; the order is persisted off the main
     * thread. Subscriptions missing from [orderedIds] keep their relative position at the end,
     * so a stale list can never drop one.
     */
    fun reorderGroups(orderedIds: List<String>) {
        val current = uiState.value.groups
        val byId = current.associateBy { it.id }
        val reordered = buildList {
            current.firstOrNull { it.id.isEmpty() }?.let { add(it) }
            orderedIds.forEach { id -> if (id.isNotEmpty()) byId[id]?.let { add(it) } }
            current.forEach { g -> if (g.id.isNotEmpty() && none { it.id == g.id }) add(g) }
        }
        if (reordered.map { it.id } == current.map { it.id }) return
        _uiState.update { it.copy(groups = reordered) }
        val realIds = reordered.map { it.id }.filter { it.isNotEmpty() }
        viewModelScope.launch(ioDispatcher) { dataSource.setSubsList(realIds) }
    }

    /**
     * Sort one group's servers by measured ping, ascending. Auto stays pinned at
     * the top, pinned configs keep floating below it (existing invariant), and
     * untested / failed configs (no positive delay) go last in their old order.
     * The new order is persisted like a drag reorder.
     */
    fun sortGroupByPing(groupId: String) {
        if (groupId.isEmpty()) return // virtual "All" has no own order to persist
        viewModelScope.launch(ioDispatcher) {
            val servers = buildServersCache(dataSource.getServerGuidList(groupId))
            val pinned = uiState.value.pinnedGuids
            val sorted = servers.sortedWith(
                compareByDescending<ServersCache> { AutoGroupManager.isAutoManaged(it.profile) }
                    .thenByDescending { it.guid in pinned }
                    .thenBy { if (it.testDelayMillis > 0L) 0 else 1 }
                    .thenBy { if (it.testDelayMillis > 0L) it.testDelayMillis else Long.MAX_VALUE }
            )
            dataSource.encodeServerList(sorted.map { it.guid }, groupId)
            cacheMutex.withLock { groupDataCache[groupId] = sorted }
            updateGroupUi(groupId, sorted)
        }
    }

    /** Rename a real subscription group; persisted in its SubscriptionItem. */
    fun renameGroup(groupId: String, newName: String) {
        val name = newName.trim()
        if (groupId.isEmpty() || groupId == AppConfig.DEFAULT_SUBSCRIPTION_ID || name.isEmpty()) return
        viewModelScope.launch(ioDispatcher) {
            val item = MmkvManager.decodeSubscription(groupId) ?: return@launch
            item.remarks = name
            MmkvManager.encodeSubscription(groupId, item)
            _uiState.update { state ->
                state.copy(
                    groups = state.groups.map {
                        if (it.id == groupId) it.copy(remarks = name) else it
                    },
                    subscriptionInfoByGroup = state.subscriptionInfoByGroup.mapValues { (id, info) ->
                        if (id == groupId) info.copy(remarks = name) else info
                    }
                )
            }
        }
    }

    /** Subscription link for "Copy subscription link"; null for Default / All / no URL. */
    fun subscriptionUrl(groupId: String): String? {
        if (groupId.isEmpty() || groupId == AppConfig.DEFAULT_SUBSCRIPTION_ID) return null
        return MmkvManager.decodeSubscription(groupId)?.url?.takeIf { it.isNotBlank() }
    }

    // ---------- Testing ----------
    fun cancelAllPing() {
        dataSource.cancelAllPing()
        testingGroupId = null
        _uiState.update {
            it.copy(
                isTesting = false,
                testingGuids = emptySet(),
                statusText = if (it.isRunning) connectedText else disconnectedText
            )
        }
    }

    /** Ping every server of one group (Happ-style group header), without changing the selected group. */
    fun testGroupServers(groupId: String) = testAllRealPing(onlyTcp = false, groupIdOverride = groupId)

    fun testAllRealPing(onlyTcp: Boolean = false, groupIdOverride: String? = null) {
        dataSource.cancelAllPing()
        val groupId = groupIdOverride ?: uiState.value.selectedGroupId
        val servers = if (groupIdOverride != null) {
            mutableServersForGroup(groupId).value
        } else {
            currentServers()
        }
        dataSource.clearAllTestDelayResults(servers.map { it.guid })
        if (servers.isEmpty()) {
            _uiState.update { it.copy(isTesting = false, testingGuids = emptySet()) }
            return
        }
        testingGroupId = groupId
        _uiState.update {
            it.copy(
                isTesting = true,
                testingGuids = servers.map { s -> s.guid }.toSet(),
                statusText = dataSource.getString(R.string.connection_test_testing)
            )
        }
        viewModelScope.launch(ioDispatcher) {
            cacheMutex.withLock { groupDataCache.remove(groupId) }
            dataSource.sendMsg2TestService(
                TestServiceMessage(
                    key = AppConfig.MSG_MEASURE_CONFIG_START,
                    subscriptionId = groupId,
                    serverGuids = if (keywordFilter.isNotEmpty()) servers.map { it.guid } else emptyList(),
                    onlyTcp = onlyTcp
                )
            )
        }
    }

    /** Real-delay test for a single config, triggered from its own card. */
    fun testSingleServerRealPing(guid: String, groupIdOverride: String? = null) {
        dataSource.cancelAllPing()
        val groupId = groupIdOverride ?: uiState.value.selectedGroupId
        dataSource.clearAllTestDelayResults(listOf(guid))
        testingGroupId = groupId
        _uiState.update {
            it.copy(
                isTesting = true,
                testingGuids = setOf(guid),
                statusText = dataSource.getString(R.string.connection_test_testing)
            )
        }
        viewModelScope.launch(ioDispatcher) {
            cacheMutex.withLock { groupDataCache.remove(groupId) }
            updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
            dataSource.sendMsg2TestService(
                TestServiceMessage(
                    key = AppConfig.MSG_MEASURE_CONFIG_START,
                    subscriptionId = groupId,
                    serverGuids = listOf(guid),
                    onlyTcp = false
                )
            )
        }
    }

    fun testCurrentServerRealPing(requestId: Long) {
        activeCurrentPingRequestId = requestId
        _uiState.update {
            it.copy(
                statusText = dataSource.getString(R.string.connection_test_testing)
            )
        }
        dataSource.testCurrentServerRealPing(requestId)
    }

    /**
     * Queries the current proxy exit IP through the running tunnel. This is the
     * one mechanism behind both the island's automatic check on connect and the
     * manual Check IP in Details.
     *
     * It retries with backoff until it succeeds (while still connected): the
     * first attempt often runs before the tunnel can actually carry traffic,
     * and the old one-shot version then stored "unknown" and never tried
     * again, leaving the island stuck on "Checking IP..." while a later manual
     * check worked. A failed attempt therefore never writes exitIp.
     *
     * [forceRestart] is for an Auto server switch: any in-flight lookup belongs
     * to the old exit server, so it is cancelled, its result invalidated via
     * the generation token, and the stale IP cleared before re-checking.
     */
    fun checkCurrentServerIp(
        forceRestart: Boolean = false,
        waitForAutoSettle: Boolean = false,
        silent: Boolean = false
    ) {
        if (!uiState.value.isRunning) return
        if (ipCheckJob?.isActive == true && !forceRestart) return
        val guid = uiState.value.selectedGuid
        // Silent revalidation runs once per config per session; the cached value
        // stays on screen meanwhile (no "Checking..." flicker on app reopen).
        if (silent && !forceRestart && uiState.value.exitIp.isNotBlank() &&
            guid != null && guid == ipSilentRevalidatedGuid
        ) return
        if (guid != null) ipSilentRevalidatedGuid = guid
        ipCheckJob?.cancel()
        val generation = ++ipCheckGeneration
        _uiState.update {
            it.copy(
                exitIp = if (forceRestart) "" else it.exitIp,
                isCheckingIp = !(silent && it.exitIp.isNotBlank())
            )
        }
        ipCheckJob = viewModelScope.launch(ioDispatcher) {
            if (waitForAutoSettle) {
                // Auto just switched: querying now could still exit via the OLD
                // server and store its IP. Wait until Auto leaves its busy
                // phases (switch proven), capped so a stuck phase cannot
                // block the check forever; the retry loop below covers the rest.
                var waitedMs = 0L
                while (waitedMs < 30_000L && uiState.value.isRunning) {
                    val auto = uiState.value.autoStatus ?: break
                    val busy = auto.phase in BusyPhases ||
                        (auto.current == null && auto.phase in setOf("DISCOVERING", "PROBING", ""))
                    if (!busy) break
                    delay(500L.milliseconds)
                    waitedMs += 500L
                }
                if (generation != ipCheckGeneration || !uiState.value.isRunning) return@launch
            }
            var backoffMs = 1_000L
            while (true) {
                val ipInfo = try {
                    SpeedtestManager.getRemoteIPInfo()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (generation != ipCheckGeneration) return@launch
                if (!ipInfo.isNullOrBlank()) {
                    // Persist per config so reopening the app shows it instantly.
                    if (guid != null && generation == ipCheckGeneration) {
                        MmkvManager.encodeSettings(exitIpCacheKey(guid), ipInfo)
                    }
                    _uiState.update { state ->
                        if (generation == ipCheckGeneration && state.isRunning) {
                            state.copy(exitIp = ipInfo, isCheckingIp = false)
                        } else {
                            state
                        }
                    }
                    return@launch
                }
                if (!uiState.value.isRunning) return@launch
                delay(backoffMs.milliseconds)
                backoffMs = (backoffMs * 2).coerceAtMost(10_000L)
            }
        }
    }

    /** Stops any exit-IP lookup and invalidates its result (disconnect). */
    private fun cancelIpCheck() {
        ipCheckGeneration++
        ipCheckJob?.cancel()
        ipCheckJob = null
    }

    private fun onTestsFinished() {
        viewModelScope.launch(ioDispatcher) {
            cacheMutex.withLock { groupDataCache.clear() }
            testingGroupId = null
            _uiState.update {
                it.copy(
                    isTesting = false,
                    testingGuids = emptySet(),
                    statusText = if (it.isRunning) connectedText else disconnectedText
                )
            }
            reloadAllGroups(_uiState.value.groups.map { it.id })
        }
    }

    fun triggerLocateSelectedServer() {
        val selected = dataSource.getSelectServer() ?: return
        val profile = dataSource.decodeServerConfig(selected) ?: return
        val groupId = profile.subscriptionId
        val groupIndex =
            _uiState.value.groups.indexOfFirst { it.id == groupId }.takeIf { it >= 0 } ?: return
        viewModelScope.launch(ioDispatcher) {
            // Position in the list as shown (search filter + pin order), not in storage order.
            val position =
                applyPinOrder(applyKeywordFilter(loadGroup(groupId))).indexOfFirst { it.guid == selected }.takeIf { it >= 0 }
                    ?: return@launch
            _uiState.update {
                it.copy(locateTarget = LocateTarget(groupId, groupIndex, position))
            }
        }
    }

    private fun consumeLocateTarget(target: LocateTarget) {
        _uiState.update { state ->
            if (state.locateTarget == target) state.copy(locateTarget = null) else state
        }
    }

    // ---------- Running state ----------
    private fun updateRunningState(
        running: Boolean,
        clearTestingText: Boolean = true,
        requestAutoTest: Boolean = false
    ) {
        dataSource.setLastKnownServiceRunning(running)
        // Pull the freshly persisted totals right when a not-running -> running transition is
        // confirmed, rather than trusting only the ViewModel-construction-time snapshot. Covers
        // the case where the service was already running by the time this confirmation arrives.
        if (!running) {
            cancelIpCheck()
            ipSilentRevalidatedGuid = null
            // Next session's first counter sample is a fresh baseline, not a delta
            // across the disconnect gap.
            lastTrafficSampleMs = 0L
            lastSampleDownloadBytes = -1L
            lastSampleUploadBytes = -1L
        }
        val justStartedRunning = running && !uiState.value.isRunning
        val restoredTotals = if (justStartedRunning) dataSource.getPersistedTrafficTotals() else null
        _uiState.update { state ->
            state.copy(
                isRunning = running,
                serviceStateKnown = true,
                autoTestRequestId = if (requestAutoTest) state.autoTestRequestId + 1L else state.autoTestRequestId,
                statusText = if (!clearTestingText && state.isTesting) state.statusText else if (running) connectedText else disconnectedText,
                exitIp = when {
                    !running -> ""
                    state.exitIp.isNotBlank() -> state.exitIp
                    else -> state.selectedGuid?.let { cachedExitIp(it) } ?: ""
                },
                isCheckingIp = if (!running) false else state.isCheckingIp,
                // Disconnect resets the usage total; the service starts a fresh count on the
                // next connect (see CoreServiceManager.startTrafficMonitor).
                totalDownloadBytes = if (!running) 0L else restoredTotals?.first ?: state.totalDownloadBytes,
                totalUploadBytes = if (!running) 0L else restoredTotals?.second ?: state.totalUploadBytes,
                downloadSpeedBps = if (!running) 0L else state.downloadSpeedBps,
                uploadSpeedBps = if (!running) 0L else state.uploadSpeedBps,
                autoStatus = if (!running) null else state.autoStatus
            )
        }
    }

    override fun onCleared() {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()
        reloadJob?.cancel()
        filterJob?.cancel()
        cancelIpCheck()
        cancelAllPing()
        dataSource.close()
    }

    // ---------- Factory ----------
    class Factory(private val application: Application, private val dataSource: MainDataSource) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(application, dataSource) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}


/** Bytes/sec for a counter delta over [dtMs]; a reset counter (negative delta) reads as 0. */
/** Persisted exit-IP cache, one entry per config guid: "(SE) 45.83.220.212". */
private fun exitIpCacheKey(guid: String): String = "exit_ip_cache_$guid"

private fun cachedExitIp(guid: String): String? =
    MmkvManager.decodeSettingsString(exitIpCacheKey(guid))?.takeIf { it.isNotBlank() }

private fun speedBps(deltaBytes: Long, dtMs: Long): Long =
    if (deltaBytes <= 0L || dtMs <= 0L) 0L else deltaBytes * 1000L / dtMs

/** Extracts the latency value from a ping result string such as "Success · 120ms". */
private fun parseLatencyMs(text: String): String? =
    Regex("""(\d+)\s*ms""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.getOrNull(1)