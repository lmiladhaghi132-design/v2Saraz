package com.v2ray.ang.service

import android.content.Context
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.core.CoreNativeManager
import com.v2ray.ang.dto.RealPingEvent
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Upstream v2rayNG real-ping worker.
 * Each requested profile is measured through a generated Xray speed-test config.
 */
class RealPingWorkerService(
    private val context: Context,
    private val guids: List<String>,
    private val onlyTcp: Boolean = false,
    private val onEvent: (RealPingEvent) -> Unit = {}
) {
    private val job = SupervisorJob()
    private val concurrency = SettingsManager.getRealPingConcurrency()
    private val dispatcher = Executors
        .newFixedThreadPool(if (onlyTcp) concurrency * 2 else concurrency)
        .asCoroutineDispatcher()
    private val scope = CoroutineScope(job + dispatcher + CoroutineName("RealPingBatchWorker"))

    private val runningCount = AtomicInteger(0)
    private val totalCount = AtomicInteger(0)

    fun start() {
        val jobs = guids.map { guid ->
            totalCount.incrementAndGet()
            scope.launch {
                runningCount.incrementAndGet()
                try {
                    val result = if (onlyTcp) startTcping(guid) else startRealPing(guid)
                    if (scope.isActive) {
                        onEvent(RealPingEvent.Result(guid, result))
                    }
                } catch (_: Throwable) {
                    // Keep the batch alive when one profile cannot be measured.
                } finally {
                    val count = totalCount.decrementAndGet()
                    val left = runningCount.decrementAndGet()
                    if (scope.isActive) {
                        onEvent(RealPingEvent.Progress("$left / $count"))
                    }
                }
            }
        }

        scope.launch {
            try {
                joinAll(*jobs.toTypedArray())
                if (isActive) {
                    onEvent(RealPingEvent.Finish("0"))
                }
            } catch (_: CancellationException) {
                // A cancelled batch does not emit another finish event.
            } finally {
                close()
            }
        }
    }

    fun cancel() {
        job.cancel()
    }

    private fun close() {
        try {
            dispatcher.close()
        } catch (_: Throwable) {
            // Already closed.
        }
    }

    private fun startRealPing(guid: String): Long {
        val retFailure = -1L
        val config = MmkvManager.decodeServerConfig(guid) ?: return retFailure

        // Same fast reachability pre-check used upstream for ordinary profiles.
        // Complex profiles such as POLICYGROUP go directly through the generated
        // Xray speed-test configuration below.
        if (!config.configType.isComplexType()
            && config.configType != EConfigType.HYSTERIA2
            && config.configType != EConfigType.WIREGUARD
            && config.alpn?.startsWith("h3") != true
            && config.server.isNotNullEmpty()
            && config.serverPort?.toIntOrNull() != null
        ) {
            val url = config.server.orEmpty()
            val port = config.serverPort.orEmpty().toInt()
            val tcpTime = SpeedtestManager.socketConnectTime(url, port, 1000)
            if (tcpTime <= -1L) return retFailure
        }

        val configResult = CoreConfigManager.getV2rayConfig4Speedtest(context, guid)
        if (!configResult.status) return retFailure
        return CoreNativeManager.measureOutboundDelay(
            configResult.content,
            SettingsManager.getDelayTestUrl()
        )
    }

    private fun startTcping(guid: String): Long {
        val retFailure = -1L
        val config = MmkvManager.decodeServerConfig(guid) ?: return retFailure

        // TCPing is only a TCP socket reachability test; it does not build or
        // modify the real profile. For VLESS/VMess/Trojan, treat the TCPing-only
        // ALPN as h2 so a mixed value such as "h3,h2,http/1.1" is not rejected
        // merely because h3 is listed first. Real Delay keeps using the original
        // profile and therefore remains completely unchanged.
        val tcpTestAlpn = when (config.configType) {
            EConfigType.VLESS,
            EConfigType.VMESS,
            EConfigType.TROJAN -> "h2"
            else -> config.alpn.orEmpty()
        }

        if (!config.configType.isComplexType()
            && config.configType != EConfigType.HYSTERIA2
            && config.configType != EConfigType.WIREGUARD
            && !tcpTestAlpn.startsWith("h3", ignoreCase = true)
            && config.server.isNotNullEmpty()
            && config.serverPort?.toIntOrNull() != null
        ) {
            val url = config.server.orEmpty()
            val port = config.serverPort.orEmpty().toInt()
            return SpeedtestManager.socketConnectTime(url, port, 1000)
        }
        return retFailure
    }
}
