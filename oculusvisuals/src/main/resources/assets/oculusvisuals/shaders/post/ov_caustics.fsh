#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: каустика. На всём, что под водой (по карте воды), пляшет сетка светлых линий — солнце, собранное
// волнами; гаснет с глубиной и сдвигается вдоль солнца. Под водой с поверхности свисают покачивающиеся столбы света.
// P0 = сила, масштаб узора, скорость, столбы света; P1.rgb = цвет.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

#include <oculusvisuals:ov_world.glsl>

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
    vec2 DepthSize;
    vec2 WorldSize;
};

layout(std140) uniform OvFx {
    vec4 P0;
    vec4 P1;
    vec4 P2;
    vec4 P3;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

// ячеистый шум (Ворони): яркие тонкие линии на границах соседних ячеек
float cellEdges(vec2 p, float t) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    float d1 = 8.0;
    float d2 = 8.0;
    for (int y = -1; y <= 1; y++) {
        for (int x = -1; x <= 1; x++) {
            vec2 o = vec2(float(x), float(y));
            vec2 c = o + 0.5 + 0.4 * sin(t + 6.2831 * hash22(i + o));
            float d = length(c - f);
            if (d < d1) { d2 = d1; d1 = d; } else if (d < d2) { d2 = d; }
        }
    }
    return 1.0 - smoothstep(0.0, 0.12, d2 - d1);
}

// два узора расходятся; где оба светлые — свет собран сильнее
float caustic(vec2 p, float t) {
    float a = cellEdges(p + vec2(t * 0.11, t * 0.07), t * 0.9);
    float b = cellEdges(p * 1.37 + vec2(-t * 0.09, t * 0.13) + 5.3, t * 1.1);
    return pow(a * 0.6 + b * 0.6, 2.2);
}

void main() {
    worldSetup();
    vec3 scene = texture(InSampler, texCoord).rgb;
    float depth = depthAt(texCoord);
    float strength = P0.x;
    vec3 tint = P1.rgb;
    float t = W_time * P0.z;
    float day = mix(1.0, 0.25, W_night) * (1.0 - W_rain * 0.6);
    vec3 color = scene;

    if (!isSky(depth)) {
        vec3 p = toWorld(texCoord, depth);
        float surface = waterAt(p);
        bool under = surface > -9000.0 ? p.y < surface - 0.03 : W_underwater > 0.5;
        if (under && length(p) > 0.7) {
            float deep = surface > -9000.0 ? surface - p.y : 4.0;
            vec3 sun = normalize(W_sun.y > 0.05 ? W_sun : vec3(0.0, 1.0, 0.0));
            // узор падает вдоль солнца, поэтому на стенах он скользит
            vec2 at = (p + W_camera).xz - sun.xz / max(sun.y, 0.2) * deep;
            vec3 n = normalAt(texCoord, p, 1.0 / DepthSize);
            float up = 0.45 + 0.55 * max(n.y, 0.0);
            float c = caustic(at * P0.y, t);
            float fade = exp(-deep * 0.18) * smoothstep(0.0, 0.3, deep);
            float k = c * strength * fade * up * day;
            color += scene * tint * k * 2.2 + tint * k * 0.04;
        }
    }

    if (W_underwater > 0.5 && P0.w > 0.0) {
        vec3 dir = viewDir(texCoord);
        float x = atan(dir.x, dir.z) * 6.0;
        float shaft = pow(ovNoise2(vec2(x * 1.7 + sin(t * 0.3) * 0.8, t * 0.15)), 4.0)
                    + pow(ovNoise2(vec2(x * 3.1 - t * 0.2, 4.0)), 6.0) * 0.6;
        float upward = smoothstep(-0.4, 0.8, dir.y);
        float dist = isSky(depth) ? 24.0 : min(length(toWorld(texCoord, depth)), 24.0);
        color += tint * shaft * upward * (dist / 24.0) * P0.w * day * 0.5;
    }
    fragColor = vec4(color, 1.0);
}
