#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: яркие части кадра для свечения. P0 = порог, мягкость, сила, радиус

uniform sampler2D InSampler;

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
    float l = max(c.r, max(c.g, c.b));
    float knee = max(P0.x * P0.y, 1e-4);
    float soft = clamp(l - P0.x + knee, 0.0, 2.0 * knee);
    soft = soft * soft / (4.0 * knee);
    float w = max(soft, l - P0.x) / max(l, 1e-4);
    fragColor = vec4(c * w, 1.0);
}
