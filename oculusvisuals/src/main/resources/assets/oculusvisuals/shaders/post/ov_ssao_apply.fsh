#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: размытие SSAO по одной поверхности (соседи с другой глубиной не смешиваются) и наложение на кадр.
// Яркий свет (факел, солнце на грани) затеняется слабее тусклого рассеянного. P0 — как в ov_ssao, P1.rgb — цвет тени.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D AoSampler;

#include <oculusvisuals:ov_world.glsl>

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
    vec2 DepthSize;
    vec2 WorldSize;
    vec2 AoSize;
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
    if (isSky(depth)) return;
    vec3 p = toWorld(texCoord, depth);
    float dist = length(p);
    if (!(dist >= 0.7 && dist <= P0.w)) return;
    vec2 px = 1.0 / DepthSize;
    vec3 n = blockNormal(texCoord, p, px);
    if (dot(n, n) < 0.5) return;
    float sum = 0.0;
    float total = 0.0;
    float limit = clamp(dist * 0.004, 0.045, 0.17);
    float spread = max(0.27, dist * 0.025);
    for (int y = -2; y <= 2; y++) {
        for (int x = -2; x <= 2; x++) {
            vec2 uv = texCoord + vec2(float(x), float(y)) * px;
            if (!onScreen(uv)) continue;
            float d = depthAt(uv);
            if (isSky(d)) continue;
            vec3 o = toWorld(uv, d) - p;
            if (length(o) > spread) continue;
            float gap = abs(dot(n, o));
            if (!(gap < limit)) continue;
            float w = (1.0 - smoothstep(0.0, limit, gap)) * exp(-float(x * x + y * y) * 0.15);
            sum += textureLod(AoSampler, uv, 0.0).r * w;
            total += w;
        }
    }
    float ao = total > 1e-4 ? sum / total : 1.0;
    ao = mix(ao, 1.0, smoothstep(0.6, 1.0, luma(scene)) * 0.5);
    // цвет тени (P1.rgb): чёрный — обычное затемнение, цветной — тень уходит в этот оттенок
    vec3 shade = mix(P1.rgb, vec3(1.0), ao);
    fragColor = vec4(scene * shade, 1.0);
}
