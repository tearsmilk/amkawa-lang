#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: затенение окружающего света (SSAO). Вокруг точки берутся отсчёты в полусфере над её гранью;
// чем больше их оказалось внутри других блоков (по глубине), тем меньше рассеянного света сюда доходит.
// Результат — серое значение, его размывает и накладывает ov_ssao_apply.
// P0 = сила, радиус (блоки), число отсчётов, дальность (блоки).

uniform sampler2D DepthSampler;

#include <oculusvisuals:ov_world.glsl>

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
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
    fragColor = vec4(1.0);
    float depth = depthAt(texCoord);
    if (isSky(depth)) return;
    vec3 p = toWorld(texCoord, depth);
    float dist = length(p);
    float maxDist = P0.w;
    // ближе 0.7 блока — это рука, дальше дальности тень уже не видна
    if (!(dist >= 0.7 && dist <= maxDist)) return;
    vec3 n = blockNormal(texCoord, p, 1.0 / DepthSize);
    if (dot(n, n) < 0.5) return;

    // базис грани без разрывов (Фрисвад): при повороте базиса внутри грани появились бы линии
    float s = n.z >= 0.0 ? 1.0 : -1.0;
    float a = -1.0 / (s + n.z);
    float b = n.x * n.y * a;
    vec3 t1 = vec3(1.0 + s * n.x * n.x * a, s * b, -s * n.x);
    vec3 t2 = vec3(b, s + n.y * n.y * a, -n.y);

    float radius = P0.y;
    int samples = int(P0.z);
    float facing = dot(n, -p / dist);
    float spin = stepJitter(gl_FragCoord.xy) * 0.6;
    float hidden = 0.0;
    for (int i = 0; i < 32; i++) {
        if (i >= samples) break;
        float fi = float(i);
        // спираль по полусфере (золотой угол), отсчёты гуще у поверхности и ближе к точке
        float h = (fi + 0.5) / float(samples);
        float ang = fi * 2.39996 + spin;
        float r = sqrt(1.0 - h * h);
        vec3 dir = (t1 * cos(ang) + t2 * sin(ang)) * r + n * h;
        float reach = mix(0.2, 1.0, pow((fi + 1.0) / float(samples), 1.5));
        vec3 sp = p + n * 0.03 + dir * radius * reach;
        vec4 q = project(sp);
        if (q.w < 0.0 || !onScreen(q.xy)) continue;
        float d = depthAt(q.xy);
        if (isSky(d)) continue;
        vec3 hit = toWorld(q.xy, d);
        float behind = length(sp) - length(hit);
        float range = 1.0 - smoothstep(radius * 0.5, radius, length(p - hit));
        float above = smoothstep(0.015, 0.07, dot(hit - p, n));
        hidden += smoothstep(0.025, 0.08, behind) * range * above;
    }
    float ao = 1.0 - hidden / float(max(samples, 1)) * P0.x * smoothstep(0.025, 0.18, facing);
    ao = mix(ao, 1.0, smoothstep(maxDist * 0.5, maxDist, dist));
    fragColor = vec4(vec3(clamp(ao, 0.3, 1.0)), 1.0);
}
