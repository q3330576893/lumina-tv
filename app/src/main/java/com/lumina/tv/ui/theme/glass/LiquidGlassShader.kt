package com.lumina.tv.ui.theme.glass

internal const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 center;
uniform float2 size;
uniform float cornerRadius;
uniform float refractStrength;
uniform float3 tintColor;
uniform float tintAlpha;

half4 main(float2 coord) {
    float2 delta = coord - center;
    float radius = max(1.0, cornerRadius);
    float2 q = abs(delta) - (size * 0.5 - radius);
    float minEdge = -(length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - radius);
    float edgeZone = 1.0 - smoothstep(0.0, radius * 2.0, minEdge);
    float2 normal = normalize(delta + float2(0.0001));
    float2 offset = normal * edgeZone * clamp(refractStrength, 0.0, 12.0);
    half4 r = content.eval(clamp(coord + offset * 1.02, float2(0.5), size - 0.5));
    half4 g = content.eval(clamp(coord + offset, float2(0.5), size - 0.5));
    half4 b = content.eval(clamp(coord + offset * 0.98, float2(0.5), size - 0.5));
    half4 refracted = half4(r.r, g.g, b.b, g.a);
    // Ordered smoothstep edges avoid undefined results on different GPU drivers.
    float highlight = (1.0 - smoothstep(radius * 0.9, radius * 1.4, minEdge))
                    * smoothstep(0.0, radius * 0.4, minEdge);
    refracted.rgb += half(highlight * 0.35) * refracted.a;
    float innerShadow = (1.0 - smoothstep(radius * 0.8, radius * 2.5, minEdge)) * 0.12;
    refracted.rgb *= half(1.0 - innerShadow);
    refracted.rgb = mix(refracted.rgb, half3(tintColor) * refracted.a, half(tintAlpha));
    return clamp(refracted, 0.0, 1.0);
}
"""
