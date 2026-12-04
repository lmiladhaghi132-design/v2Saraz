package com.v2ray.ang.core.auto.runtime

import android.content.Context
import android.os.SystemClock
import com.v2ray.ang.core.auto.FailureKind
import com.v2ray.ang.core.auto.ProbeResult
import com.v2ray.ang.core.auto.ProbeMode
import com.v2ray.ang.handler.SettingsManager
import kotlinx.coroutines.withTimeoutOrNull
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import okhttp3.ConnectionPool
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Health check through the already-running Xray Core; never creates a temporary Core. */
class NodeProber(@Suppress("UNUSED_PARAMETER") private val context: Context, private val probeMode: ProbeMode = ProbeMode.LEGACY) {
    data class Endpoint(val port: Int, val auth: AutoApiConfig.ProbeAuth?)

    private val endpoints = ConcurrentHashMap<String, Endpoint>()
    /** One client per node: the proxy credentials are per node and must answer that node's 407 only. */
    private val clients = ConcurrentHashMap<String, OkHttpClient>()
    private val sampleLogged = AtomicInteger(0)

    fun setEndpoints(newEndpoints: Map<String, Int>, auth: Map<String, AutoApiConfig.ProbeAuth> = emptyMap()) {
        closeClients()
        endpoints.clear()
        for ((guid, port) in newEndpoints) endpoints[guid] = Endpoint(port, auth[guid])
    }

    fun invalidateConfigs() = closeClients()
    fun shutdown() {
        closeClients()
        endpoints.clear()
    }

    private fun closeClients() {
        clients.values.toList().forEach { client ->
            runCatching { client.connectionPool.evictAll() }
            runCatching { client.dispatcher.cancelAll() }
            runCatching { client.dispatcher.executorService.shutdownNow() }
        }
        clients.clear()
    }

    suspend fun probe(guid: String, timeoutMs: Long, generation: Long): ProbeResult {
        val started = SystemClock.elapsedRealtime()
        val endpoint = endpoints[guid]
            ?: return ProbeResult(guid, started, null, FailureKind.LOCAL_ERROR, generation)
        val deadline = timeoutMs.coerceAtLeast(200L)
        return try {
            withTimeoutOrNull(deadline) {
                execute(guid, endpoint, generation, started)
            } ?: ProbeResult(guid, SystemClock.elapsedRealtime(), null, FailureKind.TIMEOUT, generation)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            ProbeResult(guid, SystemClock.elapsedRealtime(), null, FailureKind.LOCAL_ERROR, generation)
        }
    }

    private suspend fun execute(
        guid: String,
        endpoint: Endpoint,
        generation: Long,
        started: Long,
    ): ProbeResult = suspendCancellableCoroutine { cont ->
        val rawUrl = SettingsManager.getDelayTestUrl().trim()
        val call = try {
            val requestBuilder = Request.Builder()
                .url(rawUrl)
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .get()
            clientFor(guid, endpoint).newCall(requestBuilder.build())
        } catch (_: Exception) {
            if (cont.isActive) cont.resume(ProbeResult(guid, SystemClock.elapsedRealtime(), null, FailureKind.LOCAL_ERROR, generation))
            return@suspendCancellableCoroutine
        }
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: IOException) {
                val at = SystemClock.elapsedRealtime()
                val kind = classifyFailure(e)
                if (sampleLogged.getAndIncrement() < 8) {
                    val elapsed = (at - started).coerceAtLeast(0L)
                    LogUtil.w(AppConfig.TAG, "Auto[${AutoRuntime.BUILD}]: probe sample mode=$probeMode FAIL $kind in ${elapsed}ms ${e.javaClass.simpleName}: ${e.message}")
                }
                if (cont.isActive) cont.resume(ProbeResult(guid, at, null, kind, generation))
            }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    val at = SystemClock.elapsedRealtime()
                    val elapsed = (at - started).coerceAtLeast(0L)
                    if (sampleLogged.getAndIncrement() < 8) {
                        LogUtil.w(AppConfig.TAG, "Auto[${AutoRuntime.BUILD}]: probe sample mode=$probeMode HTTP ${it.code} in ${elapsed}ms")
                    }
                    val result = if (it.code in 200..399) {
                        ProbeResult(guid, at, elapsed, null, generation)
                    } else {
                        ProbeResult(guid, at, null, FailureKind.LOCAL_ERROR, generation)
                    }
                    if (cont.isActive) cont.resume(result)
                }
            }
        })
    }

    private fun clientFor(guid: String, endpoint: Endpoint): OkHttpClient = clients.computeIfAbsent(guid) {
        val auth = endpoint.auth
        OkHttpClient.Builder()
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", endpoint.port)))
            // No idle connection is ever kept: a pooled tunnel stays bound to the outbound chosen
            // when it was opened, so reusing it would measure the wrong node and skip the handshake.
            .connectionPool(ConnectionPool(0, 1, TimeUnit.NANOSECONDS))
            // For https URLs OkHttp sends CONNECT WITHOUT request headers; credentials only go out
            // as an answer to the proxy's 407. A header on the request itself never reaches the
            // proxy, so the authenticator is what makes the per-node probe routing work at all.
            .proxyAuthenticator { _, response ->
                if (auth == null || response.request.header("Proxy-Authorization") != null) {
                    null
                } else {
                    response.request.newBuilder()
                        .header("Proxy-Authorization", Credentials.basic(auth.username, auth.password))
                        .build()
                }
            }
            .retryOnConnectionFailure(false)
            .connectTimeout(2_000L, TimeUnit.MILLISECONDS)
            .readTimeout(15_000L, TimeUnit.MILLISECONDS)
            .writeTimeout(15_000L, TimeUnit.MILLISECONDS)
            .callTimeout(20_000L, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun classifyFailure(e: IOException): FailureKind {
        val msg = e.message.orEmpty().lowercase()
        // The local probe listener rejected our credentials: a harness problem, never the node's fault.
        if (msg.contains("authenticate with proxy") || msg.contains("407")) return FailureKind.LOCAL_ERROR
        if (msg.contains("canceled") || msg.contains("cancelled") || msg.contains("closed") || msg.contains("shutdown")) return FailureKind.ABORTED
        if (msg.contains("127.0.0.1") && (msg.contains("refused") || msg.contains("failed to connect"))) return FailureKind.LOCAL_ERROR
        return when (e) {
            is SocketTimeoutException -> FailureKind.TIMEOUT
            is SSLException -> FailureKind.HANDSHAKE
            is ConnectException -> FailureKind.REFUSED
            is SocketException -> if (msg.contains("reset")) FailureKind.RESET else FailureKind.REFUSED
            else -> FailureKind.REFUSED
        }
    }
}
