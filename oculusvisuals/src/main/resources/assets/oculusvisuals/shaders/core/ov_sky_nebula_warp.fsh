#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: «Искажённая туманность» — шум, искривлённый самим собой (domain warping) дважды:
// струящиеся рукава газа, переливающиеся от пурпурного к бирюзовому.

#include <oculusvisuals:ov_sky.glsl>

void main() {
    vec3 d = skyDir();
    vec2 uv = skyPlane() * 1.4;
    float t = skyTime * 0.05;
    vec2 q = vec2(skyFbm(uv + vec2(0.0, t), 5), skyFbm(uv + vec2(5.2, 1.3) - t * 0.7, 5));
    vec2 r = vec2(skyFbm(uv + 3.0 * q + vec2(1.7, 9.2) + t * 0.4, 5), skyFbm(uv + 3.0 * q + vec2(8.3, 2.8) - t * 0.3, 5));
    float f = skyFbm(uv + 3.5 * r, 5);
    vec3 col = mix(vec3(0.08, 0.02, 0.15), vec3(0.75, 0.2, 0.6), clamp(f * f * 3.0, 0.0, 1.0));
    col = mix(col, vec3(0.1, 0.75, 0.8), clamp(length(q) * 0.7, 0.0, 1.0) * 0.6);
    col = mix(col, vec3(1.0, 0.9, 0.95), clamp(r.x * r.x * 1.5, 0.0, 1.0) * 0.5);
    col *= f * f * 1.8 + 0.15;
    col += vec3(skyStars(d, 160.0)) * 0.8;
    // ниже горизонта темнее
    col *= mix(1.0, 0.35, smoothstep(0.05, -0.4, d.y));
    col = skyHorizon(col, skyDir(), 0.35);
    fragColor = vec4(col * skyTint.rgb, 1.0);
}
