package com.v2ray.ang.core

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.contracts.IDialerService
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.core.autoengine.AutoEngineSessionMonitor
import com.v2ray.ang.core.autoengine.HealthRecordUpdater
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServerHealthRecord
import com.v2ray.ang.enums.BrowserDialerMode
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.DialerNativeService
import com.v2ray.ang.service.DialerWebviewService
import com.v2ray.ang.service.NetworkMonitor
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.jvm.Volatile
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.ProcessFinder
import java.lang.ref.SoftReference
import java.net.InetSocketAddress

object CoreServiceManager {

    private val coreController: CoreController = CoreNativeManager.newCoreController(CoreCallback())
    private val mMsgReceive = ReceiveMessageHandler()
    private var currentConfig: ProfileItem? = null
    private var processFinder: XrayProcessFinder? = null
    private var browserDialer: IDialerService? = null
    private var networkMonitor: NetworkMonitor? = null

    @Volatile
    private var isReloading = false

    /** Tun descriptor the core was started with, null in the proxy only and root run modes. */
    private var currentVpnInterface: ParcelFileDescriptor? = null

    var serviceControl: SoftReference<ServiceControl>? = null
        set(value) {
            field = value
            val service = value?.get()?.getService()
            CoreNativeManager.initCoreEnv(service)
            if (service != null && processFinder == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                processFinder = XrayProcessFinder(service)
                coreController.registerProcessFinder(processFinder)
            }
        }

    // ---------- Traffic Monitor ----------
    private val trafficScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var trafficMonitorJob: Job? = null

    // ---------- Auto Engine session monitor ----------
    // Separate scope from trafficScope so a slow/failed AutoEngine tick (which
    // does real network probing, unlike the traffic monitor's local stats
    // reads) can never delay or starve the traffic monitor's 1s cadence.
    private val autoEngineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var autoEngineMonitorJob: Job? = null

    // ---------- Zero-throughput watchdog ----------
    // Runs for EVERY Auto/SMART (POLICYGROUP) session, unlike autoEngineMonitorJob
    // above which only runs when AutoEngine (pref_auto_engine_enabled) actually
    // pinned the membership. This is the generic, always-on safety net: if the
    // member Xray currently has traffic pinned to (fallbackTag, or whatever the
    // balancer picked) produces no real traffic for a sustained window, that
    // member is marked unhealthy and the core is reloaded — which, combined with
    // CoreConfigManager.pickHealthiestFallbackTag now consulting that same health
    // record, means the next attempt won't pin back to the same dead member.
    private var zeroThroughputWatchdogJob: Job? = null

    /** Room given after connect before the watchdog starts judging throughput,
     *  to cover DNS/handshake/Observatory warm-up on a slow link. */
    private const val ZERO_THROUGHPUT_GRACE_MILLIS = 25_000L
    /** Watchdog tick cadence. */
    private const val ZERO_THROUGHPUT_TICK_MILLIS = 15_000L
    /** Below this in BOTH directions, a tick counts as "no real traffic". */
    private const val ZERO_THROUGHPUT_THRESHOLD_KBPS = 1.0
    /** Consecutive zero ticks required before acting — i.e. roughly
     *  ZERO_THROUGHPUT_REQUIRED_TICKS * ZERO_THROUGHPUT_TICK_MILLIS of
     *  sustained silence, not one momentary lull. */
    private const val ZERO_THROUGHPUT_REQUIRED_TICKS = 2

    // Accumulates raw per-tag/direction byte counts between trafficMonitorJob ticks so that
    // NotificationManager can read them without issuing its own read-and-reset query against
    // the core (queryAllOutboundTrafficStats() resets the underlying counters on every call,
    // so a second independent poller would steal bytes from this one and vice versa).
    private val accumulatedStatsLock = Any()
    private val accumulatedStats = HashMap<Pair<String, String>, Long>()

    // Separate from accumulatedStats/consumeAccumulatedTrafficStats on purpose:
    // that one is already drained by NotificationManager's own periodic timer,
    // and consumeAccumulatedTrafficStats() clears its map on every call — a
    // second independent consumer sharing it would race NotificationManager for
    // the same bytes, each stealing samples from the other. This bucket is fed
    // from the exact same per-tick `stats` read below (no extra native calls),
    // just accumulated and drained separately for AutoEngineSessionMonitor.
    private val autoEngineStatsLock = Any()
    private val autoEngineAccumulatedStats = HashMap<Pair<String, String>, Long>()

    // Third independent bucket, same reasoning as autoEngineAccumulatedStats
    // above: zeroThroughputWatchdogJob polls on its own ~15s cadence,
    // independent of (and often concurrent with, for an AutoEngine-managed
    // session) AutoEngineSessionMonitor's own 5-minute one. Sharing either
    // existing accumulator would mean whichever consumer happens to call
    // first in a given window silently steals the other's bytes, corrupting
    // both signals rather than erroring loudly.
    private val watchdogStatsLock = Any()
    private val watchdogAccumulatedStats = HashMap<Pair<String, String>, Long>()

    // Cumulative proxy bytes for the current VPN session (see PREF_TOTAL_DOWNLOAD_BYTES /
    // PREF_TOTAL_UPLOAD_BYTES). Lives in this service-process singleton, so it survives the
    // app UI closing; persisted every tick so it also survives the ViewModel being recreated.
    private var totalDownloadBytes = 0L
    private var totalUploadBytes = 0L

    // Tag of whichever policy-group (Auto/SMART) member most recently carried real
    // traffic this session — the closest thing available to "which server AUTO
    // currently has picked", since there is no direct API to read that decision out
    // of xray-core's balancer (see AutoEngineSessionMonitor's doc comment). Fed from
    // the exact same per-tick `stats` read the traffic monitor already does below, so
    // this costs no extra native calls. Sticky across quiet ticks (only overwritten
    // when a member actually carries traffic) so a momentary lull doesn't blank the
    // label; reset on disconnect in stopTrafficMonitor().
    @Volatile
    private var lastActiveGroupMemberTag: String? = null

    /**
     * Checks if the V2Ray service is running.
     * @return True if the service is running, false otherwise.
     */
    fun isRunning() = coreController.isRunning

    /**
     * Gets the name of the currently running server.
     * @return The name of the running server.
     */
    fun getRunningServerName() = currentConfig?.remarks.orEmpty()

    /**
     * Best-effort label of the specific server a live Auto/SMART session is actually
     * routing traffic through right now (e.g. "DE - Frankfurt #2"), parsed from the
     * per-member outbound tag ("proxy-proxy-<index>-<remarks>", see
     * CoreConfigManager.handlePolicyGroupResolvedOutbound) most recently seen carrying
     * traffic.
     *
     * Returns null before any traffic has been attributed yet, when the current
     * session isn't through an Auto/SMART policy group at all (a manual single-server
     * session never produces a "proxy-proxy-N-..." tag), or once the session ends.
     */
    fun getActiveAutoMemberRemarks(): String? {
        val tag = lastActiveGroupMemberTag ?: return null
        val prefix = "${AppConfig.TAG_PROXY}-${AppConfig.TAG_PROXY}-"
        if (!tag.startsWith(prefix)) return null
        // The prefix above is fixed at generation time; what follows is always
        // "<index>-<remarks>". Split on the FIRST '-' after the prefix, not the
        // last, since remarks itself may contain hyphens.
        val afterPrefix = tag.removePrefix(prefix)
        val dash = afterPrefix.indexOf('-')
        if (dash < 0) return null
        return afterPrefix.substring(dash + 1).takeIf { it.isNotBlank() }
    }

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     * Starts the V2Ray core service.
     */
    fun startCoreLoop(vpnInterface: ParcelFileDescriptor?): Boolean {
        if (isRunning()) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core already running")
            return false
        }

        val service = getService()
        if (service == null) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Service is null")
            return false
        }

        try {
            doStartCoreLoop(service, vpnInterface)
            return true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: $message", e)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            NotificationManager.cancelNotification()
            return false
        }
    }

    @Throws(Exception::class)
    private fun doStartCoreLoop(service: Service, vpnInterface: ParcelFileDescriptor?) {
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        mFilter.addAction(Intent.ACTION_SCREEN_ON)
        mFilter.addAction(Intent.ACTION_SCREEN_OFF)
        mFilter.addAction(Intent.ACTION_USER_PRESENT)
        ContextCompat.registerReceiver(service, mMsgReceive, mFilter, Utils.receiverFlags())

        currentVpnInterface = vpnInterface
        launchCore(service, vpnInterface)
        startNetworkMonitor(service)
        startTrafficMonitor()
        startAutoEngineMonitor(service)
        startZeroThroughputWatchdog(service)
    }

    @Throws(Exception::class)
    private fun launchCore(service: Service, vpnInterface: ParcelFileDescriptor?, isReload: Boolean = false) {
        val guid = MmkvManager.getSelectServer() ?: error("No server selected")
        val config = MmkvManager.decodeServerConfig(guid) ?: error("Failed to decode server config")

        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Starting core loop for ${config.remarks}")
        val result = CoreConfigManager.getV2rayConfig(service, guid)
        LogUtil.d(AppConfig.TAG, result.content)
        if (!result.status) {
            error(result.errorMessage.ifBlank { "Failed to get V2Ray config" })
        }

        currentConfig = config
        var tunFd = vpnInterface?.fd ?: 0
        val dialerMode = BrowserDialerMode.from(config.browserDialerMode)
        val dialerAddr = if (dialerMode != null) {
            "127.0.0.1:${Utils.findRandomFreePort()}"
        } else {
            ""
        }
        if (SettingsManager.isUsingHevTun()) {
            tunFd = 0
        }

        NotificationManager.showNotification(currentConfig)
        if (dialerAddr.isNotNullEmpty()) {
            CoreNativeManager.reconcileBrowserDialer(dialerAddr)
        }
        coreController.startLoop(result.content, tunFd)

        if (!isRunning()) {
            error("Core failed to start")
        }

        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }
        when (dialerMode) {
            BrowserDialerMode.OKHTTP -> {
                browserDialer = DialerNativeService()
                browserDialer!!.start(service, dialerAddr)
            }

            BrowserDialerMode.WEBVIEW -> {
                browserDialer = DialerWebviewService()
                browserDialer!!.start(service, dialerAddr)
            }

            else -> {}
        }

        // Persist at the source, independent of whether any UI/broadcast receiver
        // is alive to hear about it. See PREF_LAST_KNOWN_SERVICE_RUNNING.
        MmkvManager.encodeSettings(AppConfig.PREF_LAST_KNOWN_SERVICE_RUNNING, true)

        if (!isReload) {
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_SUCCESS, "")
        }
        NotificationManager.startSpeedNotification()
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")
    }

    /**
     * Stops the V2Ray core service.
     * Unregisters broadcast receivers, stops notifications, and shuts down plugins.
     * @return True if the core was stopped successfully, false otherwise.
     */
    fun stopCoreLoop(): Boolean {
        val service = getService() ?: return false

        stopTrafficMonitor()
        stopAutoEngineMonitor()
        stopZeroThroughputWatchdog()

        // Persist at the source, independent of whether any UI/broadcast receiver
        // is alive to hear about it. See PREF_LAST_KNOWN_SERVICE_RUNNING. Written
        // unconditionally here (before the async stopLoop below) since this is the
        // point at which stopping is committed to, e.g. from the notification's
        // Stop action while the app itself may be dead.
        MmkvManager.encodeSettings(AppConfig.PREF_LAST_KNOWN_SERVICE_RUNNING, false)

        networkMonitor?.unregister()
        networkMonitor = null
        currentVpnInterface = null

        if (isRunning()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    coreController.stopLoop()
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop V2Ray loop", e)
                }
            }
        }

        // Close existing browser dialer
        CoreNativeManager.reconcileBrowserDialer("")
        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }

        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STOP_SUCCESS, "")
        NotificationManager.cancelNotification()

        try {
            service.unregisterReceiver(mMsgReceive)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to unregister receiver", e)
        }

        return true
    }

    /**
     * Subscribes to upstream network changes for whichever run mode is active.
     * All three services share this manager, so the tunnel recovers from a handover in proxy only
     * and root mode as well, not just behind the VPN interface.
     */
    private fun startNetworkMonitor(service: Service) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (networkMonitor != null) return

        val connectivity = service.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkMonitor = NetworkMonitor(
            connectivity = connectivity,
            onUnderlyingNetworksChanged = { networks -> serviceControl?.get()?.setUnderlyingNetworks(networks) },
            onHandover = { reloadCore() },
        ).also { it.register() }
    }

    /**
     * Restarts the core in place after the upstream network changed: the service, the notification
     * and the VPN interface all stay up, so nothing of this is visible.
     *
     * The config is rebuilt on purpose, outbound server domains are resolved while building it and
     * an address resolved on a network that is gone can be unusable on the new one.
     *
     * @return True if the core is running again.
     */
    private fun reloadCore(): Boolean {
        if (isReloading) return false
        val service = getService() ?: return false
        if (!isRunning()) return false

        return try {
            val tunFd = currentVpnInterface

            isReloading = true
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload start...")

            coreController.stopLoop()
            launchCore(service, tunFd, isReload = true)

            LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload finished")
            true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to reload core: $message", e)
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, message)
            false
        } finally {
            isReloading = false
        }
    }

    /**
     * Queries and resets all outbound traffic counters in one core call.
     * Go side format: tag,direction,value;tag,direction,value;
     */
    fun queryAllOutboundTrafficStats(): List<com.v2ray.ang.dto.OutboundTrafficStat> {
        // The stats manager is gone once the core stops, querying it then reaches into freed state.
        if (!isRunning()) return emptyList()

        val payload = coreController.queryAllOutboundTrafficStats()

        val result = ArrayList<com.v2ray.ang.dto.OutboundTrafficStat>()

        payload.split(';').forEach { entry ->
            if (entry.isBlank()) return@forEach

            val parts = entry.split(',', limit = 3)
            if (parts.size != 3) return@forEach

            val value = parts[2].toLongOrNull() ?: return@forEach

            result.add(
                com.v2ray.ang.dto.OutboundTrafficStat(
                    tag = parts[0],
                    direction = parts[1],
                    value = value,
                )
            )
        }
        return result
    }

    /**
     * Returns the raw per-tag/direction byte counts accumulated by the traffic monitor since
     * the last call to this function, then clears the accumulator. Unlike
     * [queryAllOutboundTrafficStats], this does not touch the core's counters directly, so it's
     * safe for a second, independently-timed consumer (e.g. the speed notification) to call
     * without racing the 1s traffic monitor loop for the same bytes.
     */
    fun consumeAccumulatedTrafficStats(): List<com.v2ray.ang.dto.OutboundTrafficStat> {
        synchronized(accumulatedStatsLock) {
            val result = accumulatedStats.map { (key, value) ->
                com.v2ray.ang.dto.OutboundTrafficStat(tag = key.first, direction = key.second, value = value)
            }
            accumulatedStats.clear()
            return result
        }
    }

    /**
     * Real, measured throughput for the current session's proxy traffic since
     * the last call to this function (or since the session started, on the
     * first call) — the input [com.v2ray.ang.core.autoengine.AutoEngineSessionMonitor]
     * uses to detect quality degradation the same way a person would notice
     * it: not "did the ping succeed" but "is data actually moving."
     *
     * [elapsedMillis] is supplied by the caller (its own tick interval)
     * rather than tracked internally here, since the caller already knows
     * that interval precisely and this keeps this function a simple,
     * stateless conversion from bytes to a rate.
     *
     * @return null when not currently connected, or when [elapsedMillis] is
     *   non-positive (nothing meaningful to divide by).
     */
    fun sampleRecentThroughputKbps(elapsedMillis: Long): Pair<Double, Double>? {
        if (!isRunning() || elapsedMillis <= 0L) return null

        val stats = synchronized(autoEngineStatsLock) {
            val result = autoEngineAccumulatedStats.map { (key, value) ->
                com.v2ray.ang.dto.OutboundTrafficStat(tag = key.first, direction = key.second, value = value)
            }
            autoEngineAccumulatedStats.clear()
            result
        }

        // Same startsWith(TAG_PROXY) convention as the traffic monitor filter
        // above and NotificationManager — see the comment there for why an
        // exact match would silently read zero for every Auto/SMART session.
        val downBytes = stats
            .filter { it.tag.startsWith(AppConfig.TAG_PROXY) && it.direction == AppConfig.DOWNLINK }
            .sumOf { it.value }
        val upBytes = stats
            .filter { it.tag.startsWith(AppConfig.TAG_PROXY) && it.direction == AppConfig.UPLINK }
            .sumOf { it.value }

        val elapsedSeconds = elapsedMillis / 1000.0
        val downKbps = (downBytes * 8.0 / 1000.0) / elapsedSeconds
        val upKbps = (upBytes * 8.0 / 1000.0) / elapsedSeconds
        return downKbps to upKbps
    }

    /**
     * Same idea as [sampleRecentThroughputKbps] but drains
     * [watchdogAccumulatedStats] instead — its own independent accumulator,
     * so [startZeroThroughputWatchdog]'s ~15s polling never races
     * [AutoEngineSessionMonitor]'s 5-minute one for the same bytes (see the
     * comment on watchdogAccumulatedStats).
     */
    private fun sampleRecentWatchdogThroughputKbps(elapsedMillis: Long): Pair<Double, Double>? {
        if (!isRunning() || elapsedMillis <= 0L) return null

        val stats = synchronized(watchdogStatsLock) {
            val result = watchdogAccumulatedStats.map { (key, value) ->
                com.v2ray.ang.dto.OutboundTrafficStat(tag = key.first, direction = key.second, value = value)
            }
            watchdogAccumulatedStats.clear()
            result
        }

        val downBytes = stats
            .filter { it.tag.startsWith(AppConfig.TAG_PROXY) && it.direction == AppConfig.DOWNLINK }
            .sumOf { it.value }
        val upBytes = stats
            .filter { it.tag.startsWith(AppConfig.TAG_PROXY) && it.direction == AppConfig.UPLINK }
            .sumOf { it.value }

        val elapsedSeconds = elapsedMillis / 1000.0
        val downKbps = (downBytes * 8.0 / 1000.0) / elapsedSeconds
        val upKbps = (upBytes * 8.0 / 1000.0) / elapsedSeconds
        return downKbps to upKbps
    }

    /**
     * Measures the connection delay for the current V2Ray configuration.
     * Tests with primary URL first, then falls back to alternative URL if needed.
     * Also fetches remote IP information if the delay test was successful.
     */
    private fun measureV2rayDelay(requestId: String) {
        if (!isRunning()) {
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            val service = getService() ?: return@launch
            var time = -1L
            var errorStr = ""

            try {
                time = coreController.measureDelay(SettingsManager.getDelayTestUrl())
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                errorStr = e.message?.substringAfter("\":") ?: "empty message"
            }
            if (time == -1L) {
                try {
                    time = coreController.measureDelay(SettingsManager.getDelayTestUrl(true))
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                    errorStr = e.message?.substringAfter("\":") ?: "empty message"
                }
            }

            var result = if (time >= 0) {
                service.getString(R.string.connection_test_available, time)
            } else {
                service.getString(R.string.connection_test_error, errorStr)
            }

            // Build and publish one final response. The request token lets the
            // UI reject late results belonging to an older Connect Pill test.
            if (time >= 0) {
                SpeedtestManager.getRemoteIPInfo()?.let { ip ->
                    result = "$result\n$ip"
                }
            }

            val tokenizedResult = if (requestId.isBlank()) {
                result
            } else {
                "$requestId\u001F$result"
            }
            MessageHelper.sendMsg2UI(
                service,
                AppConfig.MSG_MEASURE_DELAY_SUCCESS,
                tokenizedResult
            )
        }
    }

    // ---------- Traffic Monitor ----------

    private fun startTrafficMonitor() {
        stopTrafficMonitor()
        // A fresh connection starts a new usage count. This only runs from doStartCoreLoop
        // (a genuine connect), never from a live reload, so an in-session server switch or
        // network handover does not reset the running total.
        totalDownloadBytes = 0L
        totalUploadBytes = 0L
        MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_DOWNLOAD_BYTES, 0L)
        MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_UPLOAD_BYTES, 0L)

        trafficMonitorJob = trafficScope.launch {
            while (isActive) {
                try {
                    if (!isRunning()) {
                        delay(500L)
                        continue
                    }

                    val stats = queryAllOutboundTrafficStats()
                    // startsWith, not ==: a SMART/Auto (POLICYGROUP) session's real
                    // traffic flows through per-member tags like "proxy-proxy-1-<remarks>",
                    // never the bare "proxy" tag — an exact match here silently reported
                    // zero download/upload for every Auto/SMART session. This mirrors the
                    // filter NotificationManager.updateSpeedNotificationOnce already uses
                    // for the same reason (and inherits the same known trade-off: a
                    // POLICYGROUP resolved for an unrelated routing rule, not the main
                    // proxy, would also match — an existing, accepted limitation of tag-
                    // prefix filtering elsewhere in this codebase, not a new one).
                    val proxyDown = stats
                        .filter { it.tag.startsWith(AppConfig.TAG_PROXY) && it.direction == AppConfig.DOWNLINK }
                        .sumOf { it.value }
                    val proxyUp = stats
                        .filter { it.tag.startsWith(AppConfig.TAG_PROXY) && it.direction == AppConfig.UPLINK }
                        .sumOf { it.value }

                    synchronized(accumulatedStatsLock) {
                        stats.forEach { stat ->
                            val key = stat.tag to stat.direction
                            accumulatedStats[key] = (accumulatedStats[key] ?: 0L) + stat.value
                        }
                    }
                    synchronized(autoEngineStatsLock) {
                        stats.forEach { stat ->
                            val key = stat.tag to stat.direction
                            autoEngineAccumulatedStats[key] = (autoEngineAccumulatedStats[key] ?: 0L) + stat.value
                        }
                    }
                    synchronized(watchdogStatsLock) {
                        stats.forEach { stat ->
                            val key = stat.tag to stat.direction
                            watchdogAccumulatedStats[key] = (watchdogAccumulatedStats[key] ?: 0L) + stat.value
                        }
                    }

                    // Same per-tick stats, no extra native call: whichever Auto/SMART
                    // member tag carried the most traffic THIS tick is treated as the
                    // one currently in use. Only overwritten on a tick with actual
                    // traffic, so a momentarily idle connection keeps showing the last
                    // known active member instead of flickering to "unknown".
                    val memberTagPrefix = "${AppConfig.TAG_PROXY}-${AppConfig.TAG_PROXY}-"
                    stats
                        .filter { it.tag.startsWith(memberTagPrefix) }
                        .groupBy { it.tag }
                        .mapValues { (_, v) -> v.sumOf { it.value } }
                        .maxByOrNull { it.value }
                        ?.takeIf { it.value > 0 }
                        ?.let { (tag, _) -> lastActiveGroupMemberTag = tag }

                    // Runs inside the (foreground) VPN service, independent of any Activity/UI,
                    // so this keeps accumulating even while the app is closed. Persisted on every
                    // tick so a reopened app can read the correct total immediately, without
                    // waiting for the next broadcast.
                    totalDownloadBytes += proxyDown
                    totalUploadBytes += proxyUp
                    MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_DOWNLOAD_BYTES, totalDownloadBytes)
                    MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_UPLOAD_BYTES, totalUploadBytes)

                    LogUtil.i(
                        AppConfig.TAG,
                        "TrafficMonitor: totalDown=$totalDownloadBytes totalUp=$totalUploadBytes (tickDown=$proxyDown tickUp=$proxyUp)"
                    )

                    val service = getService()
                    if (service != null) {
                        // Third field is free-text server remarks, URL-encoded since it
                        // could otherwise contain '|' and break MainRepository's split.
                        val activeMemberLabel = getActiveAutoMemberRemarks().orEmpty()
                        val encodedActiveMemberLabel = java.net.URLEncoder.encode(activeMemberLabel, "UTF-8")
                        MessageHelper.sendMsg2UI(
                            service,
                            AppConfig.MSG_SPEED_UPDATE,
                            "$totalDownloadBytes|$totalUploadBytes|$encodedActiveMemberLabel"
                        )
                    }
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Traffic monitor error", e)
                }
                delay(1000L)
            }
        }
    }

    private fun stopTrafficMonitor() {
        trafficMonitorJob?.cancel()
        trafficMonitorJob = null
        lastActiveGroupMemberTag = null
        synchronized(accumulatedStatsLock) { accumulatedStats.clear() }
        synchronized(autoEngineStatsLock) { autoEngineAccumulatedStats.clear() }
        synchronized(watchdogStatsLock) { watchdogAccumulatedStats.clear() }
        totalDownloadBytes = 0L
        totalUploadBytes = 0L
        MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_DOWNLOAD_BYTES, 0L)
        MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_UPLOAD_BYTES, 0L)
    }

    /**
     * Starts the periodic Auto Engine re-evaluation loop for this session, if
     * (and only if) the server we just connected to is an Auto-managed SMART
     * group: a POLICYGROUP profile whose membership was pinned by
     * [com.v2ray.ang.core.autoengine.AutoEngine] (i.e.
     * `policyGroupMemberGuids` is set). A manually-configured or
     * legacy full-scan SMART group has no marker to opt in with and is left
     * untouched, exactly as it behaves today. A plain (non-policy-group)
     * server naturally has no subscriptionId/memberGuids either and is
     * skipped the same way.
     *
     * See [AutoEngineSessionMonitor] for what the loop actually does; this
     * function is only responsible for deciding whether one should run at
     * all and wiring its `onReload` callback to this object's own
     * [reloadCore].
     */
    private fun startAutoEngineMonitor(service: Service) {
        stopAutoEngineMonitor()

        val config = currentConfig ?: return
        if (config.configType != EConfigType.POLICYGROUP) return

        val subscriptionId = config.policyGroupSubscriptionId?.takeIf { it.isNotBlank() } ?: return
        if (config.policyGroupMemberGuids.isNullOrBlank()) return

        autoEngineMonitorJob = AutoEngineSessionMonitor.launchIn(
            scope = autoEngineScope,
            context = service,
            subscriptionId = subscriptionId,
            resolveSubRemarks = { MmkvManager.decodeSubscription(subscriptionId)?.remarks.orEmpty() },
            sampleThroughputKbps = { elapsedMillis -> sampleRecentThroughputKbps(elapsedMillis) },
            onReload = { reloadCore() },
        )
    }

    private fun stopAutoEngineMonitor() {
        autoEngineMonitorJob?.cancel()
        autoEngineMonitorJob = null
    }

    /**
     * Generic safety net for ANY live Auto/SMART (POLICYGROUP) session,
     * regardless of whether AutoEngine (pref_auto_engine_enabled) is on.
     *
     * Why this exists in addition to [startAutoEngineMonitor]: that monitor
     * only runs when the group's membership was pinned by AutoEngine. The
     * far more common default configuration (pref_auto_engine_enabled is
     * OFF) uses the legacy full-subscription-scan SMART group, which has
     * *no* re-evaluation of any kind today — Xray's own Observatory is the
     * only thing deciding which member gets traffic, and per
     * CoreConfigManager.handlePolicyGroupResolvedOutbound's docs, every new
     * connection goes to `fallbackTag` until Observatory actively confirms
     * a different member healthy. If the network can't reach fallbackTag's
     * probe target at all (so Observatory itself is stuck timing out) that
     * never happens, and the session is silently dead in the water with a
     * "Connected" status and zero throughput — exactly the symptom reported
     * against a real device on a network where the previously-pinned
     * member/protocol is blocked.
     *
     * This watchdog is protocol- and mode-agnostic: it doesn't know or care
     * which server/protocol is pinned, it only asks "is any real traffic
     * moving through this Auto session." A sustained zero answer marks
     * whichever member [getActiveAutoMemberRemarks] last attributed traffic
     * to (or, before any traffic at all, effectively the fallback member,
     * since nothing else has been attributed yet) as a failure in its
     * [ServerHealthRecord] and reloads the core. The reload rebuilds the
     * group's config from scratch, and [CoreConfigManager]'s fallback pick
     * (now health-record-aware) skips a member with recent failures, so a
     * second consecutive dead pick would land on a *different* member
     * rather than looping back to the same one — the reload is not a no-op
     * even though nothing else about the group's member list changed.
     */
    private fun startZeroThroughputWatchdog(service: Service) {
        stopZeroThroughputWatchdog()

        val config = currentConfig ?: return
        if (config.configType != EConfigType.POLICYGROUP) return

        zeroThroughputWatchdogJob = autoEngineScope.launch {
            // Give the first connection (DNS/handshake/observatory warm-up)
            // real room before judging it — this is deliberately longer than
            // any single tick below.
            delay(ZERO_THROUGHPUT_GRACE_MILLIS)

            var lastTickTime = System.currentTimeMillis()
            var consecutiveZeroTicks = 0

            while (isActive) {
                delay(ZERO_THROUGHPUT_TICK_MILLIS)
                val now = System.currentTimeMillis()
                val elapsed = (now - lastTickTime).coerceAtLeast(1L)
                lastTickTime = now

                val (downKbps, upKbps) = sampleRecentWatchdogThroughputKbps(elapsed) ?: break // session ended

                if (downKbps < ZERO_THROUGHPUT_THRESHOLD_KBPS && upKbps < ZERO_THROUGHPUT_THRESHOLD_KBPS) {
                    consecutiveZeroTicks++
                } else {
                    consecutiveZeroTicks = 0
                }

                if (consecutiveZeroTicks < ZERO_THROUGHPUT_REQUIRED_TICKS) continue
                consecutiveZeroTicks = 0

                val remarks = getActiveAutoMemberRemarks()
                val guid = remarks?.let { SettingsManager.getServerGuidViaRemarks(it) }
                if (guid == null) {
                    LogUtil.w(
                        AppConfig.TAG,
                        "ZeroThroughputWatchdog: no traffic for " +
                            "${ZERO_THROUGHPUT_REQUIRED_TICKS * ZERO_THROUGHPUT_TICK_MILLIS / 1000}s but no member " +
                            "attributed yet (remarks='$remarks'), skipping this round"
                    )
                    continue
                }

                val existing = MmkvManager.decodeServerHealthRecord(guid) ?: ServerHealthRecord(guid = guid)
                val updated = HealthRecordUpdater.recordFailure(existing, now, timeout = true)
                MmkvManager.encodeServerHealthRecord(guid, updated)

                LogUtil.w(
                    AppConfig.TAG,
                    "ZeroThroughputWatchdog: member '$remarks' (guid=$guid) produced no traffic for " +
                        "${ZERO_THROUGHPUT_REQUIRED_TICKS * ZERO_THROUGHPUT_TICK_MILLIS / 1000}s, " +
                        "marked unhealthy and reloading core"
                )
                reloadCore()
            }
        }
    }

    private fun stopZeroThroughputWatchdog() {
        zeroThroughputWatchdogJob?.cancel()
        zeroThroughputWatchdogJob = null
    }

    /**
     * Gets the current service instance.
     * @return The current service instance, or null if not available.
     */
    private fun getService(): Service? {
        return serviceControl?.get()?.getService()
    }

    /**
     * Core callback handler implementation for handling V2Ray core events.
     * Handles startup, shutdown, socket protection, and status emission.
     */
    private class CoreCallback : CoreCallbackHandler {
        /**
         * Called when V2Ray core starts up.
         * @return 0 for success, any other value for failure.
         */
        override fun startup(): Long {
            return 0
        }

        /**
         * Called when V2Ray core shuts down.
         * @return 0 for success, any other value for failure.
         */
        override fun shutdown(): Long {
            val serviceControl = serviceControl?.get() ?: return -1
            return try {
                serviceControl.stopService()
                0
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop service", e)
                -1
            }
        }

        /**
         * Called when V2Ray core emits status information.
         * @param l Status code.
         * @param s Status message.
         * @return Always returns 0.
         */
        override fun onEmitStatus(l: Long, s: String?): Long {
            return 0
        }
    }

    /**
     * Process finder implementation for Xray core.
     * Uses ConnectivityManager to find the owning UID of a connection based on network parameters.
     */
    private class XrayProcessFinder(context: Context) : ProcessFinder {
        private val cm: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

        override fun findProcessByConnection(network: String, srcIP: String, srcPort: Long, destIP: String, destPort: Long): Long {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return -1L
            if (cm == null) return -1L
            val proto = when (network) {
                "tcp" -> OsConstants.IPPROTO_TCP
                "udp" -> OsConstants.IPPROTO_UDP
                else -> return -1L
            }

            if (destIP.isBlank() || destPort == 0L) {
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to :$destPort, (no dest)")
                return -1L
            }

            return try {
                val uid = cm.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(srcIP, srcPort.toInt()),
                    InetSocketAddress(destIP, destPort.toInt())
                ).toLong()
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid")

                uid
            } catch (_: Exception) {
                -1L
            }
        }
    }

    /**
     * Broadcast receiver for handling messages sent to the service.
     * Handles registration, service control, and screen events.
     */
    private class ReceiveMessageHandler : BroadcastReceiver() {
        /**
         * Handles received broadcast messages.
         * Processes service control messages and screen state changes.
         * @param ctx The context in which the receiver is running.
         * @param intent The intent being received.
         */
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val serviceControl = serviceControl?.get() ?: return
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_REGISTER_CLIENT -> {
                    if (isRunning()) {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, "")
                    } else {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_NOT_RUNNING, "")
                    }
                }

                AppConfig.MSG_UNREGISTER_CLIENT -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_START -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_STOP -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Stop service")
                    serviceControl.stopService()
                }

                AppConfig.MSG_STATE_RESTART -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Restart service")
                    serviceControl.stopService()
                    Thread.sleep(500L)
                    com.v2ray.ang.core.LauncherManager.startService(serviceControl.getService())
                }

                AppConfig.MSG_MEASURE_DELAY -> {
                    measureV2rayDelay(intent.getStringExtra("content").orEmpty())
                }
            }

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen off")
                    NotificationManager.stopSpeedNotification()
                }

                Intent.ACTION_SCREEN_ON -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen on")
                    NotificationManager.startSpeedNotification()
                }
            }
        }
    }
}