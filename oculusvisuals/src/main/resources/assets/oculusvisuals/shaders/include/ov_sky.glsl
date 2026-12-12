#ifndef OV_SKY_GLSL
#define OV_SKY_GLSL

// OculusVisuals: входы фрагментных шейдеров неба и общий шум.

layout(location = 0) in vec3 skyRay;
layout(location = 1) in vec4 skyTint;
layout(location = 2) flat in float skyTime;
layout(location = 3) flat in vec4 skySun;
layout(location = 4) flat in vec3 skyFog;

layout(location = 0) out vec4 fragColor;

vec3 skyDir() {
    return normalize(skyRay);
}

// плоские узоры: проекция на вертикальную плоскость с постоянным азимутом — без шва по кругу
vec2 skyPlane() {
    vec3 d = skyDir();
    return vec2(dot(d.xz, vec2(0.94, 0.342)), d.y) * vec2(2.4, 2.0);
}

float skyHash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float skyHash3(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

float skyNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(skyHash(i), skyHash(i + vec2(1.0, 0.0)), u.x), mix(skyHash(i + vec2(0.0, 1.0)), skyHash(i + vec2(1.0, 1.0)), u.x), u.y);
}

float skyNoise3(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float a = mix(mix(skyHash3(i), skyHash3(i + vec3(1, 0, 0)), u.x), mix(skyHash3(i + vec3(0, 1, 0)), skyHash3(i + vec3(1, 1, 0)), u.x), u.y);
    float b = mix(mix(skyHash3(i + vec3(0, 0, 1)), skyHash3(i + vec3(1, 0, 1)), u.x), mix(skyHash3(i + vec3(0, 1, 1)), skyHash3(i + vec3(1, 1, 1)), u.x), u.y);
    return mix(a, b, u.z);
}

float skyFbm(vec2 p, int octaves) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 8; i++) {
        if (i >= octaves) break;
        v += a * skyNoise(p);
        p = mat2(1.6, 1.2, -1.2, 1.6) * p + 17.0;
        a *= 0.5;
    }
    return v;
}

float skyFbm3(vec3 p, int octaves) {
    float v = 0.0;
    float a = 0.5;
    for (int i = 0; i < 8; i++) {
        if (i >= octaves) break;
        v += a * skyNoise3(p);
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return v;
}

// звёзды: по ячейкам на сфере направлений, у каждой своя яркость и мерцание
float skyStars(vec3 d, float density) {
    vec3 c = d * density;
    vec3 i = floor(c);
    vec3 f = fract(c) - 0.5;
    float h = skyHash3(i);
    if (h < 0.93) return 0.0;
    vec3 o = vec3(skyHash3(i + 7.1), skyHash3(i + 3.3), skyHash3(i + 5.9)) - 0.5;
    float s = smoothstep(0.12, 0.0, length(f - o * 0.6));
    return s * (0.6 + 0.4 * sin(skyTime * (1.0 + h * 3.0) + h * 40.0)) * (h - 0.93) / 0.07;
}

// у горизонта небо сводится к цвету тумана: туман ландшафта тогда переходит в небо без шва
vec3 skyHorizon(vec3 col, vec3 d, float amount) {
    float h = 1.0 - smoothstep(0.0, 0.14, abs(d.y));
    if (d.y < 0.0) h = 1.0;
    return mix(col, skyFog, h * amount);
}

#endif
