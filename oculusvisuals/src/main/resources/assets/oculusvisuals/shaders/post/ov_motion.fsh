#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: размытие движения накоплением. P0.x = доля прошлого кадра
uniform sampler2D InSampler;
uniform sampler2D PrevSampler;

layout(location = 0) in vec2 texCoord;

layout(std140) uniform OvFx {
    vec4 P0;
    vec4 P1;
    vec4 P2;
    vec4 P3;
};

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 cur = texture(InSampler, texCoord).rgb;
    vec3 prev = texture(PrevSampler, texCoord).rgb;
    fragColor = vec4(mix(cur, prev, clamp(P0.x, 0.0, 0.95)), 1.0);
}
