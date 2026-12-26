package com.v2ray.ang.ui.glass

/**
 * AGSL source for tier A (API 33+). All lengths arrive in px; the dp constants
 * below are multiplied by uDensity. Runs only inside the "glass layer", which is
 * the bar bounds grown by a margin; outside the bar it only emits the shadow.
 */
internal object LiquidGlassAgsl {
    const val SRC: String = """
uniform shader content;
uniform float2 uBarCenter;   // layer px
uniform float2 uBarHalf;     // half size, px
uniform float  uBarRadius;   // px
uniform float4 uLens;        // cx, cy, halfW, halfH (layer px)
uniform float  uLensRadius;  // px
uniform float  uLensAlpha;   // 0 = no lens
uniform float  uDensity;
uniform float  uIntensity;   // 0..1
uniform float  uDark;        // 0 light, 1 dark
uniform float3 uBg;          // theme page background: shows through wherever the backdrop is empty

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

// Analytic gradient of sdRoundBox (outward normal).
float2 sdGrad(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    float2 g = (q.x > 0.0 || q.y > 0.0)
        ? normalize(max(q, 0.0))
        : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    return g * s;
}

// 10-tap Vogel spiral blur + per-channel dispersion (R far, G mid, B near).
float3 glassSample(float2 p, float2 off, float k, float blurR) {
    float3 acc = float3(0.0);
    for (int i = 0; i < 10; i++) {
        float fi = float(i);
        float r = sqrt((fi + 0.5) / 10.0) * blurR;
        float a = fi * 2.39996323;
        float2 v = float2(cos(a), sin(a)) * r;
        // Premultiplied samples; anything transparent is composited over the page background,
        // so a missing backdrop can never turn the glass black in light mode.
        half4 sr = content.eval(p + off * (1.0 + k) + v);
        half4 sg = content.eval(p + off + v);
        half4 sb = content.eval(p + off * (1.0 - k) + v);
        acc.r += float(sr.r) + (1.0 - float(sr.a)) * uBg.r;
        acc.g += float(sg.g) + (1.0 - float(sg.a)) * uBg.g;
        acc.b += float(sb.b) + (1.0 - float(sb.a)) * uBg.b;
    }
    return acc / 10.0;
}

float3 finish(float3 c) {
    float l = dot(c, float3(0.2126, 0.7152, 0.0722));
    c = clamp(mix(float3(l), c, mix(1.22, 1.30, uDark)), 0.0, 1.0);
    float3 tintC = mix(float3(1.0), float3(0.055, 0.065, 0.095), uDark);
    return mix(c, tintC, mix(0.16, 0.42, uDark));
}

// Uniform thin line just inside the edge (no direction, no hotspot).
float insideLine(float depth, float widthPx) {
    return smoothstep(0.0, 1.0, depth) *
           (1.0 - smoothstep(widthPx - 0.5, widthPx + 0.5, depth));
}

half4 main(float2 fc) {
    float d = uDensity;
    float2 p = fc - uBarCenter;
    float sdf = sdRoundBox(p, uBarHalf, uBarRadius);
    float cover = clamp(0.5 - sdf, 0.0, 1.0);

    // Shadow: bar offset 14dp down, grown 3dp.
    float sdfS = sdRoundBox(p - float2(0.0, 14.0 * d), uBarHalf, uBarRadius) - 3.0 * d;
    float sh = 0.38 * (1.0 - smoothstep(-18.0 * d, 18.0 * d, sdfS));
    if (cover <= 0.0) return half4(0.0, 0.0, 0.0, half(sh));

    float depth = -sdf;
    float2 n = sdGrad(p, uBarHalf, uBarRadius);
    float rim = 1.0 - clamp(depth / (30.0 * d), 0.0, 1.0);
    float2 off = n * (36.0 * d) * rim * rim * uIntensity;
    float k = 0.18 * uIntensity;
    float blurR = 2.4 * d;

    float3 col = finish(glassSample(fc, off, k, blurR));
    float barEdge = 0.16 * mix(0.85, 1.15, uDark);
    col = mix(col, float3(1.0), insideLine(depth, 1.5 * d) * barEdge);

    if (uLensAlpha > 0.0) {
        float2 lp = fc - uLens.xy;
        float ls = sdRoundBox(lp, uLens.zw, uLensRadius);
        float lc = clamp(0.5 - ls, 0.0, 1.0) * uLensAlpha;
        if (lc > 0.0) {
            float ld = -ls;
            float2 ln = sdGrad(lp, uLens.zw, uLensRadius);
            float lrim = 1.0 - clamp(ld / (22.0 * d), 0.0, 1.0);
            float2 loff = ln * (30.0 * d) * lrim * lrim * uIntensity;
            float2 sp = uLens.xy + lp / 1.14;            // 1.14x magnification
            float3 lcol = finish(glassSample(sp, loff, k, blurR));
            lcol = mix(lcol, float3(1.0), 0.12);          // interior +12% white
            lcol = mix(lcol, float3(1.0), insideLine(ld, 1.5 * d) * 0.22);
            col = mix(col, lcol, lc);
        }
    }

    float a = cover + (1.0 - cover) * sh;                 // premultiplied
    return half4(half3(col * cover), half(a));
}
"""
}
