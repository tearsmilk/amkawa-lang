#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <oculusvisuals:ov_clip.glsl>

// Текст из карты расстояний (SDF): в альфе атласа — расстояние до контура буквы, 0.5 — сам контур.
uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in vec2 vGui;
layout(location = 3) flat in vec4 vClip;
layout(location = 4) flat in vec4 vClipStyle;

layout(location = 0) out vec4 fragColor;

const float EDGE = 0.5;
const float BOLDEN = 0.035;   // чуть толще контура — мелкий текст не «рассыпается»

float sampleCoverage(vec2 uv, float width) {
    float d = texture(Sampler0, uv).a;
    return smoothstep(EDGE - BOLDEN - width, EDGE - BOLDEN + width, d);
}

void main() {
    float d = texture(Sampler0, texCoord0).a;
    float width = max(fwidth(d) * 0.5, 1.0e-4);
    vec2 dx = dFdx(texCoord0);
    vec2 dy = dFdy(texCoord0);
    // четыре замера внутри пикселя (повёрнутая сетка) — тонкие линии мелкого текста не мерцают
    float coverage = sampleCoverage(texCoord0 + dx * 0.125 + dy * 0.375, width)
                   + sampleCoverage(texCoord0 - dx * 0.375 + dy * 0.125, width)
                   + sampleCoverage(texCoord0 + dx * 0.375 - dy * 0.125, width)
                   + sampleCoverage(texCoord0 - dx * 0.125 - dy * 0.375, width);
    vec4 color = vertexColor * ColorModulator;
    float alpha = color.a * coverage * 0.25 * ovClip(vGui, vClip, vClipStyle);
    if (alpha <= 0.0) discard;
    fragColor = vec4(color.rgb, alpha);
}
