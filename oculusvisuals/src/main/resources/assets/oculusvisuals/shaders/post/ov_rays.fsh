#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: объёмный свет (лучи). От каждого пикселя к солнцу (ночью — к луне) на экране идёт марш и
// собирает открытое небо по пути: лучи пробиваются сквозь листву, из-за холмов и в устья пещер. Тёплые на закате,
// бледные под луной; в лучах плавает пыль.
// P0 = сила, длина, пыль, доля своего цвета; P1 = свой цвет (rgb), шаги.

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

void main() {
    worldSetup();
    vec3 scene = texture(InSampler, texCoord).rgb;
    fragColor = vec4(scene, 1.0);
    float depth = depthAt(texCoord);
    // в аду и энде нет солнца; неподвижное шейдерное небо — не источник лучей
    if (W_dimension > 0.5 || (W_fixedSky && isSky(depth))) return;
    bool moon = W_sun.y < 0.0;
    vec3 light = normalize(moon ? W_moon : W_sun);
    float above = smoothstep(-0.05, 0.08, light.y);
    vec4 lp = project(light * 1000.0);
    if (above <= 0.0 || lp.w < 0.0) return;

    vec3 dir = viewDir(texCoord);
    vec2 toLight = lp.xy - texCoord;
    // лучи видны, только если смотреть куда-то в сторону светила
    float edge = smoothstep(1.6, 0.4, length(toLight * vec2(OutSize.x / OutSize.y, 1.0)));
    if (edge <= 0.0) return;
    int steps = int(P1.w);
    vec2 stepUv = toLight * P0.y / float(steps);
    vec2 uv = texCoord + stepUv * stepJitter(gl_FragCoord.xy);
    float weight = 1.0;
    float open = 0.0;
    for (int i = 0; i < 64; i++) {
        if (i >= steps) break;
        if (onScreen(uv) && isSky(depthAt(uv))) open += weight;
        weight *= 0.965;
        uv += stepUv;
    }
    open /= float(steps) * 0.55;

    vec3 at = isSky(depth) ? dir * 32.0 : toWorld(texCoord, depth);
    float dust = 1.0 + (ovNoise3((W_camera + at * 0.5) * 0.7 + W_time * 0.2) - 0.5) * P0.z;
    vec3 color = moon ? vec3(0.5, 0.6, 0.9) * 0.45
                      : mix(vec3(1.0, 0.55, 0.25), vec3(1.0, 0.92, 0.78), smoothstep(0.0, 0.5, light.y));
    color = mix(color, P1.rgb, P0.w);
    float facing = max(dot(dir, light), 0.0);
    float strength = P0.x * above * edge * (0.35 + 0.65 * pow(facing, 3.0)) * (1.0 - W_rain * 0.8);
    if (W_underwater > 0.5) strength *= 1.6;
    fragColor = vec4(scene + color * open * dust * strength * 0.5, 1.0);
}
