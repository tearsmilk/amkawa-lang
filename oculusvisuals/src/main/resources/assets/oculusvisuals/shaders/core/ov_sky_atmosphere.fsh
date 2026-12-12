#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: «Атмосфера» — однократное рассеяние в атмосфере планеты (Рэлей — голубое небо и красный закат,
// Ми — белый ореол у солнца) по настоящему направлению на солнце; ночью — звёзды; лёгкие облака-шум.

#include <oculusvisuals:ov_sky.glsl>

const float PLANET = 6360e3;
const float TOP = 6420e3;
const float HR = 8e3;      // высота однородной атмосферы для Рэлея
const float HM = 1.2e3;    // и для Ми
const vec3 BR = vec3(5.8e-6, 13.5e-6, 33.1e-6);
const vec3 BM = vec3(21e-6);
const float G = 0.76;
const int STEPS = 16;
const int LIGHT_STEPS = 4;

// расстояние до выхода из шара радиуса r (луч изнутри)
float exitSphere(vec3 o, vec3 d, float r) {
    float b = dot(o, d);
    float c = dot(o, o) - r * r;
    float h = b * b - c;
    return h < 0.0 ? -1.0 : -b + sqrt(h);
}

vec3 scatter(vec3 dir, vec3 sun) {
    vec3 origin = vec3(0.0, PLANET + 2.0, 0.0);
    float len = exitSphere(origin, dir, TOP);
    float seg = len / float(STEPS);
    float mu = dot(dir, sun);
    float phaseR = 3.0 / (16.0 * 3.14159) * (1.0 + mu * mu);
    float phaseM = 3.0 / (8.0 * 3.14159) * ((1.0 - G * G) * (1.0 + mu * mu)) / ((2.0 + G * G) * pow(1.0 + G * G - 2.0 * G * mu, 1.5));
    vec3 sumR = vec3(0.0);
    vec3 sumM = vec3(0.0);
    float odR = 0.0;
    float odM = 0.0;
    for (int i = 0; i < STEPS; i++) {
        vec3 p = origin + dir * (seg * (float(i) + 0.5));
        float h = length(p) - PLANET;
        float hr = exp(-h / HR) * seg;
        float hm = exp(-h / HM) * seg;
        odR += hr;
        odM += hm;
        // свет солнца до этой точки
        float lseg = exitSphere(p, sun, TOP) / float(LIGHT_STEPS);
        float lR = 0.0;
        float lM = 0.0;
        bool shadowed = false;
        for (int j = 0; j < LIGHT_STEPS; j++) {
            vec3 q = p + sun * (lseg * (float(j) + 0.5));
            float qh = length(q) - PLANET;
            if (qh < 0.0) { shadowed = true; break; }
            lR += exp(-qh / HR) * lseg;
            lM += exp(-qh / HM) * lseg;
        }
        if (shadowed) continue;
        vec3 att = exp(-(BR * (odR + lR) + BM * 1.1 * (odM + lM)));
        sumR += att * hr;
        sumM += att * hm;
    }
    return 20.0 * (sumR * BR * phaseR + sumM * BM * phaseM);
}

void main() {
    vec3 d = skyDir();
    vec3 sun = normalize(skySun.xyz);
    float night = skySun.w;
    vec3 dir = vec3(d.x, max(d.y, 0.0) + 0.002, d.z);
    vec3 col = scatter(normalize(dir), sun);
    // диск солнца
    col += vec3(1.0, 0.9, 0.75) * smoothstep(0.9995, 0.99975, dot(d, sun)) * 4.0 * (1.0 - night);
    // ночь: тёмно-синий фон и звёзды
    col = mix(col, vec3(0.006, 0.01, 0.025) + col * 0.15, night);
    col += vec3(skyStars(d, 180.0)) * night * smoothstep(-0.05, 0.15, d.y);
    // облака: вытянутый шум на куполе
    if (d.y > 0.0) {
        vec2 uv = d.xz / (d.y + 0.15) * 1.5 + vec2(skyTime * 0.01, 0.0);
        float c = smoothstep(0.55, 0.85, skyFbm(uv, 5)) * smoothstep(0.0, 0.25, d.y);
        vec3 cloud = mix(vec3(1.0), vec3(1.0, 0.7, 0.5), smoothstep(0.3, -0.05, sun.y)) * mix(1.0, 0.08, night);
        col = mix(col, cloud * (0.6 + 0.4 * max(sun.y, 0.0)), c * 0.65);
    }
    col = 1.0 - exp(-col * 1.4); // тонокоррекция
    // горизонт и всё ниже — в цвет тумана
    col = skyHorizon(col, d, 0.85);
    fragColor = vec4(col * skyTint.rgb, 1.0);
}
