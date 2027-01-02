#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: кадр + свечение. P0.z = сила, P1.rgb = оттенок свечения
uniform sampler2D InSampler;
uniform sampler2D BloomSampler;

layout(location = 0) in vec2 texCoord;

layout(std140) uniform OvFx {
    vec4 P0;
    vec4 P1;
    vec4 P2;
    vec4 P3;
};

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 c = texture(InSampler, texCoord).rgb;
    vec3 b = texture(BloomSampler, texCoord).rgb * P1.rgb;
    vec3 outc = c + b * P0.z;
    // мягкое сжатие пересветов, чтобы свечение не выжигало белым
    outc = outc / (1.0 + max(outc - 1.0, 0.0));
    fragColor = vec4(outc, 1.0);
}
