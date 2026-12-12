#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: динамический свет. Каждый пиксель возвращается в мир по глубине, нормаль — по соседям, и каждый
// источник (факел в руке, лава, горящий моб, светящийся предмет на земле) добавляет свет по расстоянию и углу.
// Марш к источнику по глубине не даёт свету проходить сквозь стены; блик на гладких местах (ровный цвет вокруг)
// и лёгкое свечение воздуха вокруг источника дают объём.
// Таблица Lights: по 8 чисел на источник — позиция относительно камеры, радиус, цвет rgb, сила.
// P0 = яркость, блики, шаги тени (0 — без теней), свечение воздуха; P1.x = число источников, P1.y = дальность.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D LightsSampler;

#include <oculusvisuals:ov_world.glsl>

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
    vec2 DepthSize;
    vec2 WorldSize;
    vec2 LightsSize;
};

layout(std140) uniform OvFx {
    vec4 P0;
    vec4 P1;
    vec4 P2;
    vec4 P3;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

float lightF(int i) {
    uvec4 b = uvec4(round(texelFetch(LightsSampler, ivec2(i % 64, i / 64), 0) * 255.0));
    return uintBitsToFloat((b.a << 24u) | (b.r << 16u) | (b.g << 8u) | b.b);
}

// сколько света доходит от источника до точки: шаги по отрезку, проекция в кадр, сравнение с глубиной
float shadow(vec3 from, vec3 light, int steps, float jitter) {
    float lit = 1.0;
    for (int s = 0; s < 16; s++) {
        if (s >= steps) break;
        // последний кусок пути — блок самого источника, он стеной не считается
        float t = (float(s) + jitter) / float(steps) * 0.88;
        vec3 at = mix(from, light, t);
        vec4 q = project(at);
        if (q.w < 0.0) break;
        if (!onScreen(q.xy)) continue;
        float d = depthAt(q.xy);
        if (isSky(d)) continue;
        float behind = length(at) - length(toWorld(q.xy, d));
        // что-то перед шагом, но не настолько ближе, чтобы это был просто предмет на переднем плане
        lit *= 1.0 - 0.85 * smoothstep(0.08, 0.25, behind) * (1.0 - smoothstep(1.2, 1.8, behind));
    }
    return lit;
}

void main() {
    worldSetup();
    vec3 scene = texture(InSampler, texCoord).rgb;
    fragColor = vec4(scene, 1.0);
    int count = int(P1.x);
    if (count <= 0) return;
    float intensity = P0.x;
    float gloss = P0.y;
    int steps = int(P0.z);
    float airGlow = P0.w;
    float maxDist = P1.y;

    float depth = depthAt(texCoord);
    bool sky = isSky(depth);
    vec3 p = sky ? viewDir(texCoord) * 256.0 : toWorld(texCoord, depth);
    float dist = length(p);
    if (!(dist > 1e-4)) return;
    vec3 toEye = -p / dist;
    // рука (ближе 0.5 блока) не освещается: у неё своя глубина, вклеенная поверх
    bool surface = !sky && dist > 0.5;

    vec3 n = vec3(0.0, 1.0, 0.0);
    float smoothness = 0.0;
    if (surface) {
        vec2 px = 1.0 / DepthSize;
        n = normalAt(texCoord, p, px);
        vec4 nb = vec4(luma(texture(InSampler, texCoord + vec2(px.x, 0.0) * 1.5).rgb),
                       luma(texture(InSampler, texCoord - vec2(px.x, 0.0) * 1.5).rgb),
                       luma(texture(InSampler, texCoord + vec2(0.0, px.y) * 1.5).rgb),
                       luma(texture(InSampler, texCoord - vec2(0.0, px.y) * 1.5).rgb));
        float mean = (dot(nb, vec4(1.0)) + luma(scene)) / 5.0;
        vec4 dv = nb - mean;
        smoothness = 1.0 - smoothstep(0.0, 0.004, dot(dv, dv) * 0.25);
    }

    vec3 diffuse = vec3(0.0);
    vec3 specular = vec3(0.0);
    vec3 air = vec3(0.0);
    float jitter = stepJitter(gl_FragCoord.xy);
    vec3 at = p + n * 0.04;
    for (int i = 0; i < 48; i++) {
        if (i >= count) break;
        int base = i * 8;
        vec3 lp = vec3(lightF(base), lightF(base + 1), lightF(base + 2));
        float radius = lightF(base + 3);
        vec3 color = vec3(lightF(base + 4), lightF(base + 5), lightF(base + 6));
        float strength = lightF(base + 7);

        // свечение воздуха: насколько близко луч взгляда проходит мимо источника до поверхности
        if (airGlow > 0.0) {
            float along = clamp(dot(lp, -toEye), 0.0, dist);
            float miss = length(lp + toEye * along);
            float size = radius * 0.18;
            air += color * strength * exp(-miss * miss / (size * size)) * 0.22;
        }
        if (!surface || dot(n, n) < 0.5) continue;

        vec3 tl = lp - at;
        float d = length(tl);
        if (d < 1e-4 || d >= radius) continue;
        vec3 l = tl / d;
        float x = d / radius;
        float falloff = pow(clamp(1.0 - x * x, 0.0, 1.0), 2.0) / (1.0 + d * 0.35);
        float facing = clamp((dot(n, l) + 0.15) / 1.15, 0.0, 1.0);
        if (falloff * facing <= 0.002) continue;
        float lit = steps > 0 ? shadow(at, lp, steps, jitter) : 1.0;
        if (lit <= 0.01) continue;
        diffuse += color * strength * falloff * facing * lit;

        // блик (Блинн — Фонг): острый на гладком, широкий и мягкий на шершавом
        vec3 h = l + toEye;
        h *= inversesqrt(max(dot(h, h), 1e-8));
        float shine = mix(14.0, 140.0, smoothness);
        float fresnel = 0.06 + 0.94 * pow(1.0 - clamp(dot(n, toEye), 0.0, 1.0), 5.0);
        float spec = pow(max(dot(n, h), 0.0), shine) * (shine + 8.0) / 25.0;
        specular += color * strength * falloff * lit * spec * fresnel * (0.25 + 0.75 * smoothness);
    }

    // каким был бы цвет поверхности при белом свете — чтобы и в темноте она брала цвет источника
    float lum = luma(scene);
    vec3 albedo = min(scene * inversesqrt(max(lum, 0.02)) * 0.6, vec3(1.0));
    float fade = surface ? 1.0 - smoothstep(maxDist * 0.66, maxDist, dist) : 0.0;
    vec3 color = scene + (diffuse * albedo * intensity + specular * gloss * intensity) * fade + air * airGlow * intensity;
    fragColor = vec4(color, 1.0);
}
