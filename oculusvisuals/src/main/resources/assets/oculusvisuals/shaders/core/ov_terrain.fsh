#version 330
#extension GL_ARB_separate_shader_objects : require

// Ландшафт OculusVisuals: ванильный terrain.fsh + мокрый мир (потемнение, лужи с отражением неба,
// круги от капель) и снежный покров (верхние грани под открытым небом, кромка на боковых гранях, блеск).
// Нормаль грани берётся из производных позиции, «открытость небу» — из небесного света вершины.

#include <minecraft:fog.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:texture_sampling.glsl>
#include <minecraft:terrainglobals.glsl>
#ifndef MULTIDRAW_TERRAIN
    #include <minecraft:chunksection.glsl>
#endif
#include <oculusvisuals:ov_terrain_params.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
layout(location = 2) in vec4 vertexColor;
layout(location = 3) in vec2 texCoord0;
layout(location = 4) in float chunkVisibility;
layout(location = 5) in vec3 ovRelPos;
layout(location = 6) in vec3 ovWorldPos;
layout(location = 7) in vec4 ovLight;
layout(location = 8) in vec2 ovSkyBlock;

layout(location = 0) out vec4 fragColor;

float ov_hash(vec2 p) {
    p = fract(p * vec2(0.1031, 0.1030));
    p += dot(p, p.yx + 33.33);
    return fract((p.x + p.y) * p.x);
}

vec2 ov_hash2(vec2 p) {
    return vec2(ov_hash(p), ov_hash(p + 17.31));
}

float ov_noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = ov_hash(i);
    float b = ov_hash(i + vec2(1.0, 0.0));
    float c = ov_hash(i + vec2(0.0, 1.0));
    float d = ov_hash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float ov_fbm(vec2 p) {
    return (ov_noise(p) * 0.5 + ov_noise(p * 2.03 + 5.1) * 0.25 + ov_noise(p * 4.07 + 11.7) * 0.125) / 0.875;
}

float ov_luma(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

// Круги от капель: в каждой клетке сетки — своя капля со своим ритмом.
float ov_ripples(vec2 p, float time) {
    vec2 cell = floor(p);
    float rings = 0.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 c = cell + vec2(x, y);
            vec2 h = ov_hash2(c);
            float period = 0.9 + h.y * 0.8;
            float phase = fract(time / period + h.x);
            vec2 center = c + 0.2 + 0.6 * ov_hash2(c + 3.7);
            float d = length(p - center);
            float r = phase * 0.55;
            float ring = exp(-pow((d - r) * 22.0, 2.0)) * (1.0 - phase);
            rings += ring;
        }
    }
    return clamp(rings, 0.0, 1.0);
}

vec4 calculateFinalColor(vec4 color) {
    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
}

void main() {
    vec4 tex = UseRgss == 1 ? sampleRGSS(Sampler0, texCoord0, 1.0f / TextureSize) : sampleNearest(Sampler0, texCoord0, 1.0f / TextureSize);
    vec4 color = tex * vertexColor;

    // нормаль грани (к камере) — до discard, пока производные определены
    vec3 normal = normalize(cross(dFdx(ovRelPos), dFdy(ovRelPos)));
    if (dot(normal, ovRelPos) > 0.0) normal = -normal;

    color = mix(FogColor * vec4(1, 1, 1, color.a), color, chunkVisibility);
    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    #endif

    float open = smoothstep(0.80, 0.97, ovSkyBlock.x);
    float up = smoothstep(0.65, 0.92, normal.y);
    float time = OvWind.z;

    // ---------------------------------------------------------------- мокрый мир
    float wet = OvWet.x * open;
    if (wet > 0.001) {
        float darken = wet * (0.22 + 0.16 * up);
        vec3 c = color.rgb * (1.0 - darken);
        float l = ov_luma(c);
        c = mix(vec3(l), c, 1.0 + 0.3 * wet);
        vec3 view = normalize(-ovRelPos);
        float fresnel = 0.04 + 0.96 * pow(1.0 - clamp(dot(normal, view), 0.0, 1.0), 5.0);
        vec3 skyTint = FogColor.rgb * (0.55 + 0.45 * ovSkyBlock.x);
        // мокрый блеск на всём горизонтальном
        c = mix(c, skyTint, clamp(fresnel * 0.6 * wet * up * OvWet.z, 0.0, 1.0));
        #ifdef OV_SOLID
        float flatTop = smoothstep(0.96, 0.995, normal.y);
        if (flatTop > 0.0 && OvWet.y > 0.001) {
            float n = ov_fbm(ovWorldPos.xz * 0.21);
            // лужи — в «низинах» шума: при силе 1 заливают примерно пятую часть ровной земли
            float waterline = 0.75 - 0.11 * OvWet.y * wet;
            float puddle = smoothstep(waterline, waterline + 0.035, n) * flatTop * min(wet, 1.0);
            if (puddle > 0.001) {
                vec3 deep = color.rgb * 0.45;
                vec3 mirror = mix(deep, skyTint * 0.85, clamp(0.15 + fresnel * 0.85, 0.0, 1.0) * min(OvWet.z, 1.0));
                float ring = OvWet.w * OvRain.x * ov_ripples(ovWorldPos.xz * 1.6, time);
                mirror += (skyTint * 0.5 + vec3(0.04)) * ring * max(ovLight.rgb, vec3(0.25));
                c = mix(c, mirror, puddle);
            }
        }
        #endif
        color.rgb = c;
    }

    // ---------------------------------------------------------------- снежный покров
    float amount = OvSnow.x * open;
    if (amount > 0.001) {
        float n = ov_fbm(ovWorldPos.xz * 0.33);
        // на малом покрове снег лежит пятнами, на полном — сплошь
        float cover = smoothstep(0.35, 0.55, amount * 1.2 - n * 0.4 + 0.1);
        float topCover = up * cover;
        float side = 1.0 - smoothstep(0.15, 0.45, abs(normal.y));
        float edgeHeight = (0.05 + 0.18 * n) * OvSnow.y * amount;
        float edge = side * smoothstep(1.0 - edgeHeight - 0.02, 1.0 - edgeHeight, fract(ovWorldPos.y - 0.0005)) * cover;
        float s = clamp(max(topCover, edge), 0.0, 1.0);
        if (s > 0.001) {
            vec3 snow = OvSnowColor.rgb * (0.84 + 0.16 * ov_luma(tex.rgb)) * mix(0.82, 1.0, up);
            snow *= ovLight.rgb;
            // блёстки: редкие точки вспыхивают при движении взгляда
            vec2 g = floor(ovWorldPos.xz * 22.0);
            float glint = step(0.996, ov_hash(g + floor(time * 0.5 + ov_hash(g) * 7.0)));
            snow += vec3(glint * OvSnow.z * up * 0.6) * ovLight.rgb;
            color.rgb = mix(color.rgb, snow, s);
        }
    }

    fragColor = calculateFinalColor(color);
}
