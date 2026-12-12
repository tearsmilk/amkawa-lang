#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: «Плазма» — шум, вложенный в шум, и синусоидальные переливы оттенка; яркое ядро на горизонте.

#include <oculusvisuals:ov_sky.glsl>

void main() {
    vec2 uv = skyPlane();
    float t = skyTime * 0.1;
    vec2 p = uv * 3.0 + vec2(cos(t), sin(t)) * 0.5;
    float n = skyFbm(p + skyFbm(p + t, 6), 6);
    vec3 tint = skyTint.rgb;
    vec3 col = mix(tint * 0.5, tint, n) + 0.3 * tint * sin(n * 10.0 + t);
    col *= smoothstep(0.0, 1.0, n);
    // переливы: сдвиг оттенка по кругу
    col *= 0.75 + 0.25 * vec3(sin(n * 6.0 + t), sin(n * 6.0 + t + 2.1), sin(n * 6.0 + t + 4.2));
    col += tint * 0.05 / (0.01 + length(uv) * 0.5);
    col = skyHorizon(col, skyDir(), 0.35);
    fragColor = vec4(max(col, vec3(0.0)), 1.0);
}
