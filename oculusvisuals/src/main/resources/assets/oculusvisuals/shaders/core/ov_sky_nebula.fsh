#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: «Туманность» — объёмный шум на сфере направлений в два цвета, тёмные прожилки пыли и звёзды.

#include <oculusvisuals:ov_sky.glsl>

void main() {
    vec3 d = skyDir();
    float t = skyTime * 0.02;
    vec3 p = d * 2.2 + vec3(t, t * 0.6, -t * 0.4);
    float gas = skyFbm3(p, 6);
    float dust = skyFbm3(p * 2.5 + 4.0, 4);
    float band = exp(-pow(dot(d, normalize(vec3(0.3, 0.8, 0.5))) * 2.2, 2.0)); // главная полоса
    float n = smoothstep(0.35, 0.85, gas) * (0.35 + 0.65 * band);
    vec3 a = vec3(0.55, 0.15, 0.75);
    vec3 b = vec3(0.1, 0.55, 0.9);
    vec3 col = mix(a, b, smoothstep(0.3, 0.7, skyFbm3(p * 0.7 + 9.0, 3))) * n * 1.4;
    col *= 1.0 - smoothstep(0.45, 0.75, dust) * 0.7;
    col += vec3(1.0, 0.85, 1.0) * pow(n, 4.0) * 0.8; // яркие сгустки
    col += vec3(skyStars(d, 140.0)) * (1.0 - n * 0.6);
    col += vec3(skyStars(d * 1.7 + 3.0, 260.0)) * 0.5;
    col = vec3(0.004, 0.003, 0.012) + col;
    col = skyHorizon(col, skyDir(), 0.35);
    fragColor = vec4(col * skyTint.rgb, 1.0);
}
