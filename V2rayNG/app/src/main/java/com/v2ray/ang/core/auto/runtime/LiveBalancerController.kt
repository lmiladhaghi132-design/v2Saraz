package com.v2ray.ang.core.auto.runtime

import com.v2ray.ang.AppConfig
import com.v2ray.ang.util.LogUtil
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** Blocking RoutingService client used only from the Auto runtime IO dispatcher. */
class LiveBalancerController(private val port: Int, private val balancerTag: String) {
    private companion object {
        const val SERVICE = "xray.app.router.command.RoutingService"
        val client: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .protocols(listOf(Protocol.H2_PRIOR_KNOWLEDGE))
                .proxy(Proxy.NO_PROXY)
                .retryOnConnectionFailure(false)
                .connectTimeout(800, TimeUnit.MILLISECONDS)
                .readTimeout(1500, TimeUnit.MILLISECONDS)
                .writeTimeout(1500, TimeUnit.MILLISECONDS)
                .callTimeout(2500, TimeUnit.MILLISECONDS)
                .build()
        }
    }

    private class Reply(val ok: Boolean, val messages: List<ByteArray>)

    /** Points the balancer at [targetTag]. Existing connections are not migrated. */
    fun overrideTarget(targetTag: String): Boolean =
        call("OverrideBalancerTarget", GrpcCodec.overrideRequest(balancerTag, targetTag)).ok

    /** Returns the exact RoutingService override target, or null when unavailable/not set. */
    fun currentOverrideTarget(): String? {
        val r = call("GetBalancerInfo", GrpcCodec.balancerInfoRequest(balancerTag))
        if (!r.ok) return null
        return r.messages.asSequence().mapNotNull(GrpcCodec::balancerOverrideTarget).firstOrNull()
    }

    /** API health check followed by one deterministic override + exact read-back. */
    fun selfTest(initialTag: String): Boolean {
        if (!overrideTarget(initialTag)) return false
        return currentOverrideTarget() == initialTag
    }

    private fun call(method: String, message: ByteArray): Reply {
        val body = GrpcCodec.frame(message).toRequestBody("application/grpc".toMediaType())
        val request = Request.Builder()
            .url("http://127.0.0.1:$port/$SERVICE/$method")
            .header("te", "trailers")
            .header("grpc-accept-encoding", "identity")
            .post(body)
            .build()
        return try {
            client.newCall(request).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                val status = runCatching { resp.trailers()["grpc-status"] }.getOrNull() ?: resp.header("grpc-status")
                Reply(resp.isSuccessful && (status == null || status == "0"), GrpcCodec.unframe(bytes))
            }
        } catch (e: Exception) {
            LogUtil.w(AppConfig.TAG, "AutoApi: $method failed: ${e.javaClass.simpleName}: ${e.message}")
            Reply(false, emptyList())
        }
    }
}
