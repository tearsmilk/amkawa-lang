#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: раздельное гауссово размытие для свечения (направление — из JSON, радиус — P0.w)
uniform sampler2D InSampler;

layout(location = 0) in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

layout(std140) uniform BlurDir {
    vec2 Dir;
};

layout(std140) uniform OvFx {
    vec4 P0;
    vec4 P1;
    vec4 P2;
    vec4 P3;
};

layout(location = 0) out vec4 fragColor;

void main() {
    vec2 dstep = Dir / InSize * (1.0 + P0.w * 4.0);
    // 9 отсчётов через линейную фильтрацию (5 выборок)
    vec3 c = texture(InSampler, texCoord).rgb * 0.2270270270;
    c += texture(InSampler, texCoord + dstep * 1.3846153846).rgb * 0.3162162162;
    c += texture(InSampler, texCoord - dstep * 1.3846153846).rgb * 0.3162162162;
    c += texture(InSampler, texCoord + dstep * 3.2307692308).rgb * 0.0702702703;
    c += texture(InSampler, texCoord - dstep * 3.2307692308).rgb * 0.0702702703;
    fragColor = vec4(c, 1.0);
}
