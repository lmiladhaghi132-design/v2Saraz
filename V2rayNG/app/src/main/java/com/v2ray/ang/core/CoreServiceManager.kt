package com.v2ray.ang.core

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.contracts.IDialerService
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.core.auto.AutoLiveFreeze
import com.v2ray.ang.core.auto.runtime.AutoApiConfig
import com.v2ray.ang.core.auto.runtime.AutoBuildInfo
import com.v2ray.ang.core.auto.runtime.AutoGroupManager
import com.v2ray.ang.core.auto.runtime.AutoRuntime
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BrowserDialerMode
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.jvm.Volatile
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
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

    /** True from stopCoreLoop() until the asynchronous core stop has completed. */
    @Volatile
    private var isStopping = false

    /** Set by stopCoreLoop() so an in-flight reload never restarts a core the user just stopped. */
    @Volatile
    private var stopRequested = false

    @Volatile
    private var wasOffline = false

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

    // Delay measurement coalescing: native measureDelay is a blocking call that can
    // take seconds on a slow tunnel. The UI retries with a fresh request id when an
    // attempt times out, so without coalescing several native calls pile up, compete
    // for the same tunnel, and every result arrives after its request was superseded
    // (the UI then drops it) — the ping looks broken while connected. Instead, one
    // measurement runs at a time and its result is delivered to every request id
    // that arrived while it was in flight.
    private val measureDelayLock = Any()
    private var measureDelayRunning = false
    private val measureDelayWaiters = LinkedHashSet<String>()

    /** Mirrors the screen state; the traffic monitor slows down while the screen is off. */
    @Volatile
    private var screenIsOn = true

    // Accumulates raw per-tag/direction byte counts between trafficMonitorJob ticks so that
    // NotificationManager can read them without issuing its own read-and-reset query against
    // the core (queryAllOutboundTrafficStats() resets the underlying counters on every call,
    // so a second independent poller would steal bytes from this one and vice versa).
    private val accumulatedStatsLock = Any()
    private val accumulatedStats = HashMap<Pair<String, String>, Long>()

    // Cumulative proxy bytes for the current VPN session (see PREF_TOTAL_DOWNLOAD_BYTES /
    // PREF_TOTAL_UPLOAD_BYTES). Lives in this service-process singleton, so it survives the
    // app UI closing; persisted every tick so it also survives the ViewModel being recreated.
    private var totalDownloadBytes = 0L
    private var totalUploadBytes = 0L

    /**
     * Checks if the V2Ray service is running.
     * @return True if the service is running, false otherwise.
     */
    fun isRunning() = coreController.isRunning

    enum class TrafficKind { PROXY, DIRECT, OTHER }

    // For custom (raw JSON) profiles the outbound tags are chosen by the config author, so they
    // can't be matched against "proxy"/"direct". They are classified once per start by protocol.
    // null = not a custom session (the standard tag rules apply).
    @Volatile private var customProxyTags: Set<String>? = null
    @Volatile private var customDirectTags: Set<String>? = null

    private fun classifyCustomOutbounds(content: String) {
        customProxyTags = null
        customDirectTags = null
        val outbounds = runCatching {
            JsonUtil.parseString(content)?.takeIf { it.isJsonObject }?.asJsonObject
                ?.get("outbounds")?.takeIf { it.isJsonArray }?.asJsonArray
        }.getOrNull() ?: return
        val proxy = HashSet<String>()
        val direct = HashSet<String>()
        for (elem in outbounds) {
            val ob = elem.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val tag = ob.get("tag")?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotEmpty() } ?: continue
            val protocol = ob.get("protocol")?.takeIf { it.isJsonPrimitive }?.asString?.lowercase()
            when (protocol) {
                null, "blackhole", "dns", "loopback" -> Unit
                AppConfig.PROTOCOL_FREEDOM -> direct.add(tag)
                else -> proxy.add(tag)
            }
        }
        customProxyTags = proxy
        customDirectTags = direct
    }

    /** Classifies an outbound tag from the stats query as proxy, direct or neither. */
    fun classifyTraffic(tag: String): TrafficKind {
        val proxy = customProxyTags
        val direct = customDirectTags
        if (proxy != null && direct != null) {
            return when (tag) {
                in proxy -> TrafficKind.PROXY
                in direct -> TrafficKind.DIRECT
                else -> TrafficKind.OTHER
            }
        }
        return when {
            tag == AppConfig.TAG_DIRECT -> TrafficKind.DIRECT
            tag.startsWith(AppConfig.TAG_PROXY) -> TrafficKind.PROXY
            else -> TrafficKind.OTHER
        }
    }

    /** True while the running config is the main group owned by the Auto system. */
    private val isAutoSession: Boolean
        get() = currentConfig?.let { AutoGroupManager.isAutoManaged(it) } == true

    /**
     * Gets the name of the currently running server.
     * @return The name of the running server.
     */
    fun getRunningServerName() = currentConfig?.remarks.orEmpty()

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     * Starts the V2Ray core service.
     */
    fun startCoreLoop(vpnInterface: ParcelFileDescriptor?): Boolean {
        if (isRunning()) {
            if (!isStopping) {
                // Duplicate start request (e.g. a stale UI asked to connect again while the core is
                // already up). This is not a failure: returning false made the service tear the
                // working connection down. Just re-announce the real state to the UI.
                LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core already running, ignoring duplicate start")
                getService()?.let { MessageHelper.sendMsg2UI(it, AppConfig.MSG_STATE_RUNNING, "") }
                return true
            }
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core still stopping")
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
        stopRequested = false
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        mFilter.addAction(Intent.ACTION_SCREEN_ON)
        mFilter.addAction(Intent.ACTION_SCREEN_OFF)
        mFilter.addAction(Intent.ACTION_USER_PRESENT)
        mFilter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        ContextCompat.registerReceiver(service, mMsgReceive, mFilter, Utils.receiverFlags())

        currentVpnInterface = vpnInterface
        launchCore(service, vpnInterface)
        startNetworkMonitor(service)
        startTrafficMonitor()
    }

    @Throws(Exception::class)
    private fun launchCore(service: Service, vpnInterface: ParcelFileDescriptor?, isReload: Boolean = false) {
        val guid = MmkvManager.getSelectServer() ?: error("No server selected")
        val config = MmkvManager.decodeServerConfig(guid) ?: error("Failed to decode server config")

        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Starting core loop for ${config.remarks}")
        val autoGroup = AutoGroupManager.isAutoManaged(config)
        if (autoGroup && !isReload) {
            // The live-member limit is fixed for the whole session: reloads (network handover) rebuild the
            // config and must not pick up a limit the user changed in Settings meanwhile.
            AutoGroupManager.sessionLiveLimit = AutoGroupManager.savedLiveLimit()
            // A limited session starts from a clean Auto session: a leftover one (e.g. the service was destroyed
            // without stopCoreLoop) would be treated as a "restart" and keep tracking a different member set.
            if (AutoGroupManager.sessionLiveLimit > 0) AutoRuntime.stop()
            // Order the members from quick reachability data (a wider sweep when a live limit is set) before building.
            runCatching { AutoGroupManager.prepareForConnect(guid) }
        }
        AutoBuildInfo.clear()
        // Reload inside a limited Auto session: rebuild exactly the members the running session tracks.
        // limit=0 (and every non-reload start) passes null, which runs the build untouched.
        val frozenLive = if (autoGroup && isReload && AutoGroupManager.sessionLiveLimit > 0) AutoRuntime.liveGuidsOf(guid) else null
        val result = AutoLiveFreeze.around(frozenLive) { CoreConfigManager.getV2rayConfig(service, guid) }
        val autoInfo = if (autoGroup) AutoBuildInfo.take() else null
        LogUtil.d(AppConfig.TAG, result.content)
        if (!result.status) {
            error(result.errorMessage.ifBlank { "Failed to get V2Ray config" })
        }

        currentConfig = config
        if (config.configType == EConfigType.CUSTOM) classifyCustomOutbounds(result.content)
        else { customProxyTags = null; customDirectTags = null }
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
        // Auto exposes RoutingService plus per-node loopback HTTP probe inbounds inside the
        // SAME running Core. If a randomly allocated local port collides or the generated live
        // config is rejected, retry with fresh ports a small number of times, then start the
        // plain config once. Never fall back to a temporary Core per probe.
        var content = result.content
        var started = false
        var liveInfo: AutoRuntime.LiveInfo? = null
        // Members still in the generated config. The core has no offline
        // validate API and one build-invalid outbound fails the whole start,
        // so Auto applies one general rule: whichever member the core itself
        // rejects (its error names the outbound tag) is dropped from the pool,
        // remembered in AutoGroupManager's core-rejected cache, pruned from
        // this config, and the start is retried. No per-problem rules, no
        // network traffic, stored configs untouched.
        val liveGuids = autoInfo?.liveGuids.orEmpty().toMutableList()
        var coreRejectedThisStart = 0

        // Returns true when [e] named a live member that has now been pruned,
        // so the caller should retry the start without it.
        fun pruneCoreRejected(e: Exception): Boolean {
            if (autoInfo == null) return false
            val badGuid = AutoGroupManager.rejectedGuidFromError(e.message, liveGuids) ?: return false
            val pruned = AutoApiConfig.pruneMember(content, AutoGroupManager.memberTag(badGuid)) ?: return false
            AutoGroupManager.markCoreRejected(badGuid, e.message)
            liveGuids.remove(badGuid)
            content = pruned
            coreRejectedThisStart++
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Auto dropped core-rejected member $badGuid, ${liveGuids.size} left")
            return true
        }

        while (!started) {
            if (autoInfo != null && liveGuids.isNotEmpty()) {
                var prunedInInject = false
                repeat(3) { attempt ->
                    if (started || prunedInInject) return@repeat
                    val apiPort = Utils.findRandomFreePort()
                    val sharedProbePort = Utils.findRandomFreePort()
                    val probePorts = liveGuids.associateWith { sharedProbePort }
                    val injected = AutoApiConfig.inject(content, apiPort, probePorts)
                    if (injected == null) {
                        LogUtil.w(AppConfig.TAG, "StartCore-Manager: Auto live-config injection failed on attempt ${attempt + 1}")
                        return@repeat
                    }
                    try {
                        // Deterministic default: until RoutingService overrides it (or if it never can),
                        // new connections go to the node in use, never `random` over the whole pool.
                        val pinMember = AutoRuntime.currentBestGuid()?.takeIf { it in liveGuids } ?: liveGuids.first()
                        val startContent = AutoApiConfig.pinBalancer(injected.content, autoInfo.balancerTag, AutoGroupManager.memberTag(pinMember))
                            ?: injected.content
                        coreController.startLoop(startContent, tunFd)
                        started = isRunning()
                        if (started) {
                            liveInfo = AutoRuntime.LiveInfo(apiPort, liveGuids.toList(), autoInfo.balancerTag, probePorts, injected.probeAuth)
                        }
                    } catch (e: Exception) {
                        LogUtil.w(AppConfig.TAG, "StartCore-Manager: Auto live-config start failed on attempt ${attempt + 1}: ${e.message}")
                        runCatching { if (isRunning()) coreController.stopLoop() }
                        if (pruneCoreRejected(e)) prunedInInject = true
                    }
                }
                if (prunedInInject) {
                    if (liveGuids.isEmpty()) error(service.getString(R.string.toast_auto_all_core_rejected))
                    continue
                }
            }

            if (!started) {
                var plainContent = content
                if (autoInfo != null && liveGuids.isNotEmpty()) {
                    // Without live control a `random` balancer would scatter new connections over
                    // every server (exit IP changes constantly). Pin it to the best-first member.
                    val pinMember = AutoRuntime.currentBestGuid()?.takeIf { it in liveGuids } ?: liveGuids.first()
                    AutoApiConfig.pinBalancer(plainContent, autoInfo.balancerTag, AutoGroupManager.memberTag(pinMember))
                        ?.let { plainContent = it }
                }
                try {
                    coreController.startLoop(plainContent, tunFd)
                } catch (e: Exception) {
                    runCatching { if (isRunning()) coreController.stopLoop() }
                    if (!pruneCoreRejected(e)) throw e
                    if (liveGuids.isEmpty()) error(service.getString(R.string.toast_auto_all_core_rejected))
                    continue
                }
                started = isRunning()
                if (started && autoInfo != null) {
                    // Safe degradation: Auto remains observational/passive until the next real Core
                    // restart produces a working RoutingService. No isolated health Core is created.
                    liveInfo = AutoRuntime.LiveInfo(0, liveGuids.toList(), autoInfo.balancerTag, emptyMap(), emptyMap())
                    LogUtil.w(AppConfig.TAG, "StartCore-Manager: Auto live control unavailable; started plain Core without probe endpoints")
                }
                if (!started && autoInfo == null) break
                if (!started) {
                    // Core reported no error but is not running; do not spin.
                    break
                }
            }
        }
        if (coreRejectedThisStart > 0) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Auto started after dropping $coreRejectedThisStart core-rejected member(s); total cached=${AutoGroupManager.coreRejectedCount()}")
        }

        if (!isRunning()) {
            error("Core failed to start")
        }
        if (autoGroup) {
            LogUtil.w(AppConfig.TAG, "Auto[${AutoRuntime.BUILD}]: core up reload=$isReload apiPort=${liveInfo?.apiPort} autoInfo=${autoInfo != null} members=${liveGuids.size}")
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
        if (autoGroup) {
            // ALWAYS tell the Auto runtime about every Core start of an Auto profile. If the
            // builder produced no Auto metadata (no usable member / generic path), the empty
            // LiveInfo makes the runtime drop its old session instead of talking to the API port
            // of a Core that no longer exists.
            AutoRuntime.onCoreStarted(
                service, guid,
                liveInfo ?: AutoRuntime.LiveInfo(
                    0, liveGuids.toList(), autoInfo?.balancerTag ?: AppConfig.TAG_BALANCER,
                    emptyMap(), emptyMap(),
                ),
            ) { label -> NotificationManager.updateAutoStatus(label) }
        } else {
            AutoRuntime.stop()
        }
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")
    }

    /**
     * Stops the V2Ray core service.
     * Unregisters broadcast receivers, stops notifications, and shuts down plugins.
     * @return True if the core was stopped successfully, false otherwise.
     */
    fun stopCoreLoop(): Boolean {
        val service = getService() ?: return false

        stopRequested = true
        stopTrafficMonitor()
        AutoRuntime.stop()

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
            isStopping = true
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    coreController.stopLoop()
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop V2Ray loop", e)
                } finally {
                    isStopping = false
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
            onHandover = {
                reloadCore()
                AutoRuntime.onNetworkChanged()
            },
            onNetworkAvailability = { available ->
                AutoRuntime.onNetworkOffline(!available)
                // Connectivity came back on a network we had none on: re-learn from scratch.
                if (available && wasOffline) AutoRuntime.onNetworkChanged()
                wasOffline = !available
            },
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

            AutoRuntime.onCoreStopping()
            coreController.stopLoop()
            if (stopRequested) {
                LogUtil.i(AppConfig.TAG, "StartCore-Manager: Stop requested during reload, not restarting core")
                return false
            }
            launchCore(service, tunFd, isReload = true)

            LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload finished")
            true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to reload core: $message", e)
            // The old core is already stopped here, so the session really is over. Shut the service
            // down cleanly (the UI gets STOP_SUCCESS) instead of leaving a VPN interface up with no
            // core behind it while the UI shows a start failure.
            if (!stopRequested) {
                runCatching { serviceControl?.get()?.stopService() }
            }
            false
        } finally {
            isReloading = false
        }
    }

    /** Restarts the core in place so a re-ordered Auto group takes effect (disruptive fallback). */
    fun reloadForAuto(): Boolean = reloadCore()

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
     * Measures the connection delay for the current V2Ray configuration.
     * Tests with primary URL first, then falls back to alternative URL if needed.
     * The ping result is published immediately after the delay measurement; remote IP
     * lookup is handled independently by the explicit Check-IP action.
     */
    private fun measureV2rayDelay(requestId: String) {
        // Coalesce overlapping requests (UI retries, verify + manual ping): only
        // one native measurement runs; latecomers share its result instead of
        // piling blocking calls onto the tunnel. See measureDelayWaiters.
        synchronized(measureDelayLock) {
            measureDelayWaiters.add(requestId)
            if (measureDelayRunning) return
            measureDelayRunning = true
        }

        CoroutineScope(Dispatchers.IO).launch {
          while (true) {
            val service = getService()
            var time = -1L
            var errorStr = if (service == null || !isRunning()) "core not ready" else ""

            if (errorStr.isEmpty()) try {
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

            val result = when {
                service == null -> ""
                time >= 0 -> service.getString(R.string.connection_test_available, time)
                else -> service.getString(R.string.connection_test_error, errorStr)
            }

            // Publish immediately to every coalesced waiter (each with its own
            // request id, so a UI retry that superseded the original attempt
            // still receives this result). Remote IP lookup must not block the
            // ping response; Check-IP performs that lookup independently.
            // A not-ready core also publishes a failure instead of returning
            // silently and leaving the UI to time out.
            val targets = synchronized(measureDelayLock) {
                val snapshot = measureDelayWaiters.toList()
                measureDelayWaiters.clear()
                snapshot
            }
            if (service != null) {
                for (targetId in targets) {
                    val tokenizedResult = if (targetId.isBlank()) result else "$targetId\u001F$result"
                    MessageHelper.sendMsg2UI(
                        service,
                        AppConfig.MSG_MEASURE_DELAY_SUCCESS,
                        tokenizedResult
                    )
                }
            } else {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: measure delay with no service, dropping ${targets.size} request(s)")
            }
            // Requests that arrived while publishing get a fresh measurement;
            // otherwise release the runner.
            val rerun = synchronized(measureDelayLock) {
                if (measureDelayWaiters.isEmpty()) {
                    measureDelayRunning = false
                    false
                } else true
            }
            if (!rerun) break
          }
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

        screenIsOn = runCatching {
            (getService()?.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive
        }.getOrNull() ?: true

        trafficMonitorJob = trafficScope.launch {
            var lastTickAt = SystemClock.elapsedRealtime()
            var lastLogAt = 0L
            while (isActive) {
                try {
                    if (!isRunning()) {
                        delay(500.milliseconds)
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
                        .filter { classifyTraffic(it.tag) == TrafficKind.PROXY && it.direction == AppConfig.DOWNLINK }
                        .sumOf { it.value }
                    val proxyUp = stats
                        .filter { classifyTraffic(it.tag) == TrafficKind.PROXY && it.direction == AppConfig.UPLINK }
                        .sumOf { it.value }

                    synchronized(accumulatedStatsLock) {
                        stats.forEach { stat ->
                            val key = stat.tag to stat.direction
                            accumulatedStats[key] = (accumulatedStats[key] ?: 0L) + stat.value
                        }
                    }
                    // Real elapsed time since the previous query: counters are read-and-reset, so
                    // the delta covers exactly this interval (1s with screen on, 5s with it off).
                    val tickNow = SystemClock.elapsedRealtime()
                    val tickMs = (tickNow - lastTickAt).coerceAtLeast(1L)
                    lastTickAt = tickNow
                    if (isAutoSession) AutoRuntime.onTraffic(stats, tickMs)

                    // Runs inside the (foreground) VPN service, independent of any Activity/UI,
                    // so this keeps accumulating even while the app is closed. Persisted on every
                    // tick so a reopened app can read the correct total immediately, without
                    // waiting for the next broadcast.
                    totalDownloadBytes += proxyDown
                    totalUploadBytes += proxyUp
                    MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_DOWNLOAD_BYTES, totalDownloadBytes)
                    MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_UPLOAD_BYTES, totalUploadBytes)

                    // Idle ticks are not worth a log line; log activity, plus a heartbeat every 30s.
                    if (proxyDown + proxyUp > 0L || tickNow - lastLogAt >= 30_000L) {
                        lastLogAt = tickNow
                        LogUtil.i(
                            AppConfig.TAG,
                            "TrafficMonitor: totalDown=$totalDownloadBytes totalUp=$totalUploadBytes (tickDown=$proxyDown tickUp=$proxyUp)"
                        )
                    }

                    // Nobody is looking at the speed readout while the screen is off.
                    val service = getService()
                    if (service != null && screenIsOn) {
                        MessageHelper.sendMsg2UI(
                            service,
                            AppConfig.MSG_SPEED_UPDATE,
                            "$totalDownloadBytes|$totalUploadBytes"
                        )
                    }
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Traffic monitor error", e)
                }
                delay(if (screenIsOn) 1.seconds else 5.seconds)
            }
        }
    }

    private fun stopTrafficMonitor() {
        trafficMonitorJob?.cancel()
        trafficMonitorJob = null
        synchronized(accumulatedStatsLock) { accumulatedStats.clear() }
        totalDownloadBytes = 0L
        totalUploadBytes = 0L
        MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_DOWNLOAD_BYTES, 0L)
        MmkvManager.encodeSettings(AppConfig.PREF_TOTAL_UPLOAD_BYTES, 0L)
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
            // stopLoop() during an in-place reload reports shutdown too; that must not stop the service.
            if (isReloading) return 0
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
                        AutoRuntime.republish()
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
                    LauncherManager.startService(serviceControl.getService())
                }

                AppConfig.MSG_MEASURE_DELAY -> {
                    measureV2rayDelay(intent.getStringExtra("content").orEmpty())
                }

                AppConfig.MSG_AUTO_MEMBERS_CHANGED -> {
                    intent.getStringExtra("content")?.takeIf { it.isNotBlank() }?.let(AutoRuntime::onGroupMembersChanged)
                }
            }

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen off")
                    screenIsOn = false
                    NotificationManager.stopSpeedNotification()
                    AutoRuntime.onScreen(false)
                }

                Intent.ACTION_SCREEN_ON -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen on")
                    screenIsOn = true
                    NotificationManager.startSpeedNotification()
                    AutoRuntime.onScreen(true)
                }

                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    val pm = ctx?.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    AutoRuntime.onPowerSave(pm?.isPowerSaveMode == true)
                }
            }
        }
    }
}