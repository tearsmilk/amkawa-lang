#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: «Вихрь» — объёмный фрактал: точки вдоль луча свёрнуты в повторяющийся куб и прогнаны через
// отражение-инверсию p = |p| / |p|² − c; накопленное изменение длины даёт звёздные нити. Пространство медленно
// закручивается.

#include <oculusvisuals:ov_sky.glsl>

mat2 rot(float a) {
    float c = cos(a);
    float s = sin(a);
    return mat2(c, s, -s, c);
}

void main() {
    vec3 d = skyDir();
    float t = skyTime;
    d.xz *= rot(0.9);
    d.xy *= rot(0.9 + t * 0.02);
    vec3 from = vec3(0.3 + t * 0.002, 0.2 + t * 0.03, -1.8);
    from.xz *= rot(0.9);
    const float TILE = 0.85;
    float s = 0.1;
    float fade = 0.08;
    vec3 v = vec3(0.0);
    for (int r = 0; r < 10; r++) {
        vec3 p = from + s * d * 1.4;
        p = abs(vec3(TILE) - mod(p, vec3(TILE * 2.0)));
        p.xy *= rot(float(r) * 0.03 + t * 0.01);
        float prev = 0.0;
        float acc = 0.0;
        for (int i = 0; i < 12; i++) {
            p = abs(p) / max(dot(p, p), 1e-6) - 0.53;
            float l = length(p);
            acc += abs(l - prev);
            prev = l;
        }
        acc = acc * acc * acc * 0.6;
        v += vec3(s, s * s, s * s * s * 2.0) * acc * 0.0015 * fade;
        fade *= 0.93;
        s += 0.11;
    }
    v = mix(vec3(length(v)), v, 0.85) * 0.012;
    v = 1.0 - exp(-v);
    v = skyHorizon(v, skyDir(), 0.35);
    fragColor = vec4(v * skyTint.rgb, 1.0);
}
