package com.v2ray.ang.ui.main

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.CoreProxyOnlyService
import com.v2ray.ang.service.CoreRootService
import com.v2ray.ang.service.CoreVpnService
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.atomic.AtomicBoolean

private const val DELAY_RESULT_SEPARATOR = '\u001F'

private fun decodeDelayResult(raw: String): Pair<Long, String> {
    val separatorIndex = raw.indexOf(DELAY_RESULT_SEPARATOR)
    if (separatorIndex <= 0) return 0L to raw
    val requestId = raw.substring(0, separatorIndex).toLongOrNull() ?: return 0L to raw
    return requestId to raw.substring(separatorIndex + 1)
}

class MainRepository(
    private val app: AngApplication
) : MainDataSource {

    private val closed = AtomicBoolean(false)

    private val _mainServiceEvent = MutableSharedFlow<MainServiceEvent>(
        replay = 0,
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    override val mainServiceEvent: SharedFlow<MainServiceEvent> = _mainServiceEvent.asSharedFlow()

    private val serviceReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val safeIntent = intent ?: return
            val event = when (safeIntent.getIntExtra("key", 0)) {
                AppConfig.MSG_STATE_RUNNING -> MainServiceEvent.StateRunning
                AppConfig.MSG_STATE_NOT_RUNNING -> MainServiceEvent.StateNotRunning
                AppConfig.MSG_STATE_START_SUCCESS -> MainServiceEvent.StateStartSuccess
                AppConfig.MSG_STATE_START_FAILURE -> MainServiceEvent.StateStartFailure(
                    safeIntent.getStringExtra("content").orEmpty()
                )

                AppConfig.MSG_STATE_STOP_SUCCESS -> MainServiceEvent.StateStopSuccess
                AppConfig.MSG_MEASURE_DELAY_SUCCESS -> {
                    val (requestId, content) = decodeDelayResult(
                        safeIntent.getStringExtra("content").orEmpty()
                    )
                    MainServiceEvent.MeasureDelaySuccess(requestId, content)
                }

                AppConfig.MSG_MEASURE_CONFIG_SUCCESS -> MainServiceEvent.MeasureConfigSuccess(
                    safeIntent.getStringExtra("content").orEmpty()
                )
                AppConfig.MSG_MEASURE_CONFIG_NOTIFY -> MainServiceEvent.MeasureConfigNotify(
                    safeIntent.getStringExtra("content").orEmpty()
                )

                AppConfig.MSG_MEASURE_CONFIG_FINISH -> MainServiceEvent.MeasureConfigFinish(
                    safeIntent.getStringExtra("content")
                )

                AppConfig.MSG_SPEED_UPDATE -> {
                    val content = safeIntent.getStringExtra("content").orEmpty()
                    val parts = content.split("|")
                    MainServiceEvent.UsageUpdate(
                        totalDownloadBytes = parts.getOrNull(0)?.toLongOrNull() ?: 0L,
                        totalUploadBytes = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                    )
                }

                AppConfig.MSG_AUTO_STATUS_UPDATE -> {
                    val json = safeIntent.getStringExtra("content").orEmpty()
                    MainServiceEvent.AutoStatusUpdate(
                        if (json.isBlank()) null
                        else com.v2ray.ang.util.JsonUtil.fromJsonSafe(json, com.v2ray.ang.core.auto.runtime.AutoStatusUi::class.java)
                    )
                }

                else -> null
            }
            event?.let { _mainServiceEvent.tryEmit(it) }
        }
    }

    init {
        ContextCompat.registerReceiver(
            app,
            serviceReceiver,
            IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY),
            Utils.receiverFlags()
        )
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching {
            MessageHelper.sendMsg2Service(app, AppConfig.MSG_UNREGISTER_CLIENT, "")
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to unregister service client", it)
        }
        runCatching {
            app.unregisterReceiver(serviceReceiver)
        }.onFailure {
            LogUtil.e(AppConfig.TAG, "Failed to unregister main service receiver", it)
        }
    }

    override fun getSelectedSubscriptionId(): String =
        MmkvManager.decodeSettingsString(AppConfig.CACHE_SUBSCRIPTION_ID, "").orEmpty()

    override fun setSelectedSubscriptionId(id: String) {
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, id)
    }

    override fun getLastKnownServiceRunning(): Boolean {
        val persisted = MmkvManager.decodeSettingsBool(AppConfig.PREF_LAST_KNOWN_SERVICE_RUNNING, false)
        if (!persisted) return false

        // The persisted flag is written by the daemon process when the core actually starts
        // or stops (see CoreServiceManager), but it can go stale if that process is killed
        // without going through stopCoreLoop() - e.g. a phone restart or an app update/
        // reinstall. In that case nothing ever flips it back to false, so on the next launch
        // the UI would otherwise trust a "connected" flag for a service that no longer
        // exists. Cross-check against the actual OS-level service state (this only inspects
        // service metadata, it does not touch the native core, so it's safe to call from the
        // UI process) and self-heal the persisted flag if it disagrees.
        val actuallyRunning = isServiceProcessAlive()
        if (!actuallyRunning) {
            LogUtil.i(
                AppConfig.TAG,
                "MainRepository: persisted service state was running but process is not alive, correcting"
            )
            setLastKnownServiceRunning(false)
        }
        return actuallyRunning
    }

    override fun setLastKnownServiceRunning(running: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_LAST_KNOWN_SERVICE_RUNNING, running)
    }

    /**
     * Checks whether one of the core services is actually alive right now, using
     * ActivityManager's running-services metadata rather than trusting persisted UI state or
     * waiting on a broadcast round-trip (which never arrives if the daemon process is dead).
     */
    private fun isServiceProcessAlive(): Boolean {
        return try {
            val am = app.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val coreServiceClassNames = setOf(
                CoreVpnService::class.java.name,
                CoreProxyOnlyService::class.java.name,
                CoreRootService::class.java.name
            )
            @Suppress("DEPRECATION")
            am.getRunningServices(Int.MAX_VALUE).any { it.service.className in coreServiceClassNames }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "MainRepository: Failed to query running services", e)
            false
        }
    }

    override fun getPersistedTrafficTotals(): Pair<Long, Long> =
        MmkvManager.decodeSettingsLong(AppConfig.PREF_TOTAL_DOWNLOAD_BYTES, 0L) to
                MmkvManager.decodeSettingsLong(AppConfig.PREF_TOTAL_UPLOAD_BYTES, 0L)

    override fun getSelectServer(): String? = MmkvManager.getSelectServer()

    override fun setSelectServer(guid: String) = MmkvManager.setSelectServer(guid)

    override fun getConfirmRemove(): Boolean =
        MmkvManager.decodeSettingsBool(AppConfig.PREF_CONFIRM_REMOVE, false)

    override fun getDoubleColumnDisplay(): Boolean =
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DOUBLE_COLUMN_DISPLAY, false)

    override fun isGroupAllDisplayEnabled(): Boolean =
        MmkvManager.decodeSettingsBool(AppConfig.PREF_GROUP_ALL_DISPLAY)

    override fun getString(resId: Int): String = app.getString(resId)

    override fun getString(resId: Int, vararg formatArgs: Any): String = app.getString(resId, *formatArgs)

    override fun getStringArray(resId: Int): Array<String> = app.resources.getStringArray(resId)

    override fun getSubscriptions(): List<SubscriptionCache> {
        val result = mutableListOf<SubscriptionCache>()
        if (isGroupAllDisplayEnabled()) {
            result += SubscriptionCache(
                guid = "",
                subscription = SubscriptionItem().apply {
                    remarks = app.getString(R.string.filter_config_all)
                }
            )
        }
        result += MmkvManager.decodeSubscriptions()
        // The Default group (manually imported / created configs) is not a subscription
        // row in storage; surface it as a group card whenever it holds servers, so those
        // configs are visible in the Happ-style list instead of only under "All".
        if (result.none { it.guid == AppConfig.DEFAULT_SUBSCRIPTION_ID } &&
            MmkvManager.decodeServerList(AppConfig.DEFAULT_SUBSCRIPTION_ID).isNotEmpty()
        ) {
            result += SubscriptionCache(
                guid = AppConfig.DEFAULT_SUBSCRIPTION_ID,
                subscription = SubscriptionItem().apply { remarks = "Default" }
            )
        }
        return result
    }

    override fun getSubscriptionItem(id: String): SubscriptionItem? =
        MmkvManager.decodeSubscription(id)

    override fun getServerGuidList(groupId: String): List<String> =
        if (groupId.isEmpty()) {
            MmkvManager.decodeAllServerList()
        } else {
            MmkvManager.decodeServerList(groupId)
        }

    override fun decodeServerConfig(guid: String): ProfileItem? =
        MmkvManager.decodeServerConfig(guid)

    override fun decodeAffiliationInfo(guid: String): ServerAffiliationInfo? =
        MmkvManager.decodeServerAffiliationInfo(guid)

    override fun encodeServerList(guids: List<String>, groupId: String) =
        MmkvManager.encodeServerList(ArrayList(guids), groupId)

    override fun removeServer(guid: String) = MmkvManager.removeServer(guid)

    override fun removeAllServer(): Int = MmkvManager.removeAllServer()

    override fun removeInvalidServerByGuid(guid: String): Int =
        MmkvManager.removeInvalidServer(guid)

    override fun removeInvalidServersInGroup(groupId: String): Int =
        if (groupId.isEmpty()) {
            MmkvManager.removeInvalidServer("")
        } else {
            getServerGuidList(groupId).sumOf(::removeInvalidServerByGuid)
        }

    override fun getPinnedGuids(): Set<String> =
        MmkvManager.decodePinnedServerGuids()

    override fun setPinnedGuids(guids: Set<String>) {
        MmkvManager.encodePinnedServerGuids(guids)
    }

    override fun clearAllTestDelayResults(guids: List<String>) =
        MmkvManager.clearAllTestDelayResults(guids)

    override fun sortByTestResultsForSub(subId: String) {
        AngConfigManager.sortByTestResultsForSub(subId)
    }

    override fun getSubsList(): List<String> = MmkvManager.decodeSubsList()

    override fun setSubsList(ids: List<String>) = MmkvManager.encodeSubsList(ids.toMutableList())

    override suspend fun importBatchConfig(
        server: String?,
        subscriptionId: String,
        updateUI: Boolean
    ): Pair<Int, Int> = AngConfigManager.importBatchConfig(server, subscriptionId, updateUI)

    override fun updateConfigViaSubAll(): SubscriptionUpdateResult =
        AngConfigManager.updateConfigViaSubAll()

    override fun updateConfigViaSub(subscriptionCache: SubscriptionCache): SubscriptionUpdateResult =
        AngConfigManager.updateConfigViaSub(subscriptionCache)

    override fun shareNonCustomConfigsToClipboard(guids: List<String>): Int =
        AngConfigManager.shareNonCustomConfigsToClipboard(app, guids)

    override fun share2QRCode(guid: String): android.graphics.Bitmap? =
        AngConfigManager.share2QRCode(guid)

    override fun share2Clipboard(guid: String): Boolean =
        AngConfigManager.share2Clipboard(app, guid) == 0

    override fun sendMsg2Service(msgId: Int, content: String) =
        MessageHelper.sendMsg2Service(app, msgId, content)

    override fun requestServiceState() {
        MessageHelper.sendMsg2Service(app, AppConfig.MSG_REGISTER_CLIENT, "")
    }

    override fun sendMsg2TestService(msg: TestServiceMessage) =
        MessageHelper.sendMsg2TestService(app, msg)

    override fun cancelAllPing() {
        sendMsg2TestService(
            TestServiceMessage(key = AppConfig.MSG_MEASURE_CONFIG_CANCEL)
        )
    }

    override fun testCurrentServerRealPing(requestId: Long) {
        sendMsg2Service(AppConfig.MSG_MEASURE_DELAY, requestId.toString())
    }

    override fun syncSubscriptions() {
        SubscriptionUpdater.sync(app)
    }

    override fun initAssets() {
        SettingsManager.initAssets(app, app.assets)
    }
}