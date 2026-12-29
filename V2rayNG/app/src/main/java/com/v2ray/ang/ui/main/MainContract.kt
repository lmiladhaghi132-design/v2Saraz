package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget

/** Persisted quota/expiry metadata for the subscription currently on screen. */
data class SubscriptionInfoUi(
    val subscriptionId: String,
    val remarks: String,
    val url: String,
    val uploadBytes: Long,
    val downloadBytes: Long,
    val totalBytes: Long,
    val expireEpochSeconds: Long
)

/**
 * One Auto event for the Auto log in the details sheet (session-only, capped in the
 * ViewModel). [kind] is the switch kind from the runtime ("FAILOVER" for an unavailable
 * server) or "DEGRADED" for a weak-network notice; the sheet renders the localized text.
 */
data class AutoLogEntry(
    val wallMs: Long,
    val kind: String?,
    val from: String? = null,
    val to: String? = null,
    val reason: String? = null
)

/**
 * Main UI state
 */
data class MainUiState(
    val groups: List<GroupMapItem> = emptyList(),
    val selectedGroupId: String = "",
    val selectedGuid: String? = null,
    val isRunning: Boolean = false,
    /** False only while waiting for the service's initial running/not-running snapshot. */
    val serviceStateKnown: Boolean = false,
    /** Increments only after a new tunnel start succeeds; restored sessions do not change it. */
    val autoTestRequestId: Long = 0L,
    /** Token and payload of the latest current-connection ping response. */
    val pingResultRequestId: Long = 0L,
    val pingResultText: String = "",
    /** Exit IP discovered by the last Check-IP request or mined from a ping response. */
    val exitIp: String = "",
    /** True while the async Check-IP request is in flight. */
    val isCheckingIp: Boolean = false,
    val isTesting: Boolean = false,
    val statusText: String = "",
    val locateTarget: LocateTarget? = null,
    val confirmRemove: Boolean = false,
    val doubleColumnDisplay: Boolean = false,
    val pinnedGuids: Set<String> = emptySet(),
    /** Each pager page owns its bar, so the bar travels with that page while swiping. */
    val subscriptionInfoByGroup: Map<String, SubscriptionInfoUi> = emptyMap(),
    /** Guids whose real-ping/tcping result hasn't come back yet for the current bulk test. */
    val testingGuids: Set<String> = emptySet(),
    val shareQRCodeBitmap: android.graphics.Bitmap? = null,
    /** Cumulative proxy bytes since the current VPN connection started; 0 when not connected. */
    val totalDownloadBytes: Long = 0L,
    val totalUploadBytes: Long = 0L,
    /** Instantaneous proxy throughput (bytes/sec), derived from counter deltas; 0 when idle. */
    val downloadSpeedBps: Long = 0L,
    val uploadSpeedBps: Long = 0L,
    /** Live status of the Auto system (null when not running). */
    val autoStatus: com.v2ray.ang.core.auto.runtime.AutoStatusUi? = null,
    /** Auto switch / unavailable / weak-network events, oldest first (session-only). */
    val autoLog: List<AutoLogEntry> = emptyList()
)

/**
 * All possible user interaction intents
 */
sealed interface MainAction {
    data object Initialize : MainAction
    data object RefreshGroups : MainAction
    data object ToggleService : MainAction
    /** Cancel an in-flight connect attempt (connecting state), back to not-connected. */
    data object CancelConnecting : MainAction
    data class TestCurrentServer(val requestId: Long) : MainAction
    data object CheckIpCurrentServer : MainAction
    data object TestAllServers : MainAction
    data object TestRealAllServers : MainAction
    data object CancelTesting : MainAction
    data object RemoveAllServers : MainAction
    data object RemoveDuplicateServers : MainAction
    data object RemoveInvalidServers : MainAction
    data object SortByTestResults : MainAction
    data object UpdateSubscriptions : MainAction
    data object ExportAll : MainAction

    data object ImportQRcode : MainAction
    data object ImportClipboard : MainAction
    data object ImportConfigLocal : MainAction
    data class ImportManually(val type: Int) : MainAction
    data object RestartService : MainAction
    data object LocateSelectedServer : MainAction

    data class SelectGroup(val groupId: String) : MainAction
    data class SelectServer(val guid: String) : MainAction
    data class RemoveServer(val guid: String) : MainAction

    /** Real-delay test for one single config, triggered from its card. */
    data class TestSingleServer(val guid: String) : MainAction

    /** Pin/unpin one config so it sticks to the top of its group. */
    data class TogglePinServer(val guid: String) : MainAction
    data class EditServer(val guid: String, val profile: com.v2ray.ang.dto.entities.ProfileItem) : MainAction
    data class Search(val query: String) : MainAction
    data class ShareQRCode(val guid: String) : MainAction
    data class ShareClipboard(val guid: String) : MainAction
    data class ShareFullContent(val guid: String) : MainAction
    data object DismissQRCodeDialog : MainAction

    data class ImportBatchConfig(val configText: String) : MainAction

    data class LocateHandled(val target: LocateTarget) : MainAction
}