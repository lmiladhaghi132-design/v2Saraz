package com.v2ray.ang.core.auto.runtime

import android.content.Context
import android.os.SystemClock
import com.v2ray.ang.core.auto.FailureKind
import com.v2ray.ang.core.auto.ProbeResult
import com.v2ray.ang.handler.SettingsManager
import kotlinx.coroutines.withTimeoutOrNull
import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.EventListener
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
class NodeProber(
    @Suppress("UNUSED_PARAMETER") private val context: Context,
    /** WARM: keep one idle connection per node and reuse it (see [warmProbe]); false = every probe is a fresh cold chain. */
    private val warmMode: Boolean = false,
) {
    data class Endpoint(val port: Int, val auth: AutoApiConfig.ProbeAuth?)

    private val endpoints = ConcurrentHashMap<String, Endpoint>()
    /** One client per node: the proxy credentials are per node and must answer that node's 407 only. */
    private val clients = ConcurrentHashMap<String, OkHttpClient>()
    private val sampleLogged = AtomicInteger(0)

    /** Per node, WARM mode only: when to force a cold probe. */
    private class ProbeState {
        var count = 0
        var lastOkAt = 0L
        var lastFailed = false
    }
    private val states = ConcurrentHashMap<String, ProbeState>()

    /** Set by the client's EventListener when the call had to open a NEW socket (i.e. it did not reuse a pooled connection). */
    private class ConnTag { @Volatile var newConnection = false }
    private val modeName get() = if (warmMode) "WARM" else "LEGACY"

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
        states.clear()
    }

    suspend fun probe(guid: String, timeoutMs: Long, generation: Long): ProbeResult {
        val started = SystemClock.elapsedRealtime()
        val endpoint = endpoints[guid]
            ?: return ProbeResult(guid, started, null, FailureKind.LOCAL_ERROR, generation)
        val deadline = timeoutMs.coerceAtLeast(200L)
        val result = try {
            withTimeoutOrNull(deadline) {
                if (warmMode) warmProbe(guid, endpoint, generation, started)
                else execute(guid, endpoint, generation, started, warm = false)
            } ?: ProbeResult(guid, SystemClock.elapsedRealtime(), null, FailureKind.TIMEOUT, generation)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            ProbeResult(guid, SystemClock.elapsedRealtime(), null, FailureKind.LOCAL_ERROR, generation)
        }
        if (warmMode) states[guid]?.let { st ->
            if (result.ok) { st.lastOkAt = result.atMs; st.lastFailed = false } else st.lastFailed = true
        }
        return result
    }

    /**
     * COLD = first probe of the node, idle connection older than [IDLE_COLD_MS], every [COLD_EVERY]th probe, or the previous probe
     * failed: idle connections are evicted first, so the full chain is measured. Otherwise WARM = reuse the open connection.
     * A warm probe that dies with a stale-connection error is retried once as cold inside this call before a failure is reported.
     */
    private suspend fun warmProbe(guid: String, endpoint: Endpoint, generation: Long, started: Long): ProbeResult {
        val st = states.getOrPut(guid) { ProbeState() }
        val pool = clientFor(guid, endpoint).connectionPool
        val n = st.count++
        val cold = n % COLD_EVERY == 0 || st.lastFailed || started - st.lastOkAt > IDLE_COLD_MS
        if (cold) pool.evictAll()
        val first = execute(guid, endpoint, generation, started, warm = !cold)
        if (cold || first.ok || !isStaleConnectionFailure(first.failure)) return first
        pool.evictAll()
        return execute(guid, endpoint, generation, SystemClock.elapsedRealtime(), warm = false)
    }

    private fun isStaleConnectionFailure(kind: FailureKind?): Boolean =
        kind == FailureKind.RESET || kind == FailureKind.REFUSED || kind == FailureKind.ABORTED

    private suspend fun execute(
        guid: String,
        endpoint: Endpoint,
        generation: Long,
        started: Long,
        warm: Boolean,
    ): ProbeResult = suspendCancellableCoroutine { cont ->
        val rawUrl = SettingsManager.getDelayTestUrl().trim()
        val connTag = ConnTag()
        val call = try {
            val requestBuilder = Request.Builder()
                .url(rawUrl)
                .tag(ConnTag::class.java, connTag)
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
                    LogUtil.w(AppConfig.TAG, "Auto[${AutoRuntime.BUILD}]: probe sample FAIL mode=$modeName kind=${if (warm) "warm" else "cold"} reused=${!connTag.newConnection} $kind ${e.javaClass.simpleName}: ${e.message}")
                }
                if (cont.isActive) cont.resume(ProbeResult(guid, at, null, kind, generation))
            }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                response.use {
                    val at = SystemClock.elapsedRealtime()
                    val elapsed = (at - started).coerceAtLeast(0L)
                    // A "warm" probe that had to open a socket anyway measured a cold chain: label it as such.
                    val isWarm = warm && !connTag.newConnection
                    if (sampleLogged.getAndIncrement() < 8) {
                        LogUtil.w(AppConfig.TAG, "Auto[${AutoRuntime.BUILD}]: probe sample HTTP ${it.code} in ${elapsed}ms mode=$modeName kind=${if (isWarm) "warm" else "cold"} reused=${!connTag.newConnection}")
                    }
                    val result = if (it.code in 200..399) {
                        ProbeResult(guid, at, elapsed, null, generation, coldMs = if (warmMode && !isWarm) elapsed else null, warm = isWarm)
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
            // LEGACY: no idle connection is ever kept, every probe is a full cold chain.
            // WARM: one idle connection per node (the client is per node and its credentials pin the probe to that node's outbound,
            // so the tunnel being reused is the same node's); warmProbe() evicts it whenever a cold measurement is due.
            .connectionPool(if (warmMode) ConnectionPool(1, 60, TimeUnit.SECONDS) else ConnectionPool(0, 1, TimeUnit.NANOSECONDS))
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
            .eventListener(object : EventListener() {
                override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
                    call.request().tag(ConnTag::class.java)?.newConnection = true
                }
            })
            .connectTimeout(2_000L, TimeUnit.MILLISECONDS)
            .readTimeout(15_000L, TimeUnit.MILLISECONDS)
            .writeTimeout(15_000L, TimeUnit.MILLISECONDS)
            .callTimeout(20_000L, TimeUnit.MILLISECONDS)
            .build()
    }

    private companion object {
        const val COLD_EVERY = 10
        const val IDLE_COLD_MS = 55_000L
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
