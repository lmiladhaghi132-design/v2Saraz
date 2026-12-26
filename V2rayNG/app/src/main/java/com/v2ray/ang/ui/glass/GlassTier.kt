package com.v2ray.ang.ui.glass

import android.os.Build

/** A: AGSL liquid glass (API 33+). B: blur (API 31-32). C: flat translucent (API 24-30). */
enum class GlassTier(val label: String) {
    A("A · AGSL"), B("B · Blur"), C("C · Flat");

    val supported: Boolean
        get() = when (this) {
            A -> Build.VERSION.SDK_INT >= GlassTokens.TIER_A_MIN_SDK
            B -> Build.VERSION.SDK_INT >= GlassTokens.TIER_B_MIN_SDK
            C -> true
        }
}

fun detectGlassTier(sdk: Int = Build.VERSION.SDK_INT): GlassTier = when {
    sdk >= GlassTokens.TIER_A_MIN_SDK -> GlassTier.A
    sdk >= GlassTokens.TIER_B_MIN_SDK -> GlassTier.B
    else -> GlassTier.C
}

/** Tier to render: "Reduce effects" wins, then [requested] (demo override) if supported, else detected. */
fun resolveGlassTier(requested: GlassTier? = null): GlassTier {
    if (GlassTokens.reduceEffects) return GlassTier.C
    return if (requested != null && requested.supported) requested else detectGlassTier()
}
