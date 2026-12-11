#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: цветокоррекция. P0 = экспозиция, контраст, насыщенность, сила; P1 = температура, оттенок, виньетка, подъём теней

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
    vec3 src = texture(InSampler, texCoord).rgb;
    vec3 c = src * P0.x;
    // температура (тёплый / холодный) и оттенок (зелёный / пурпурный)
    c.r += P1.x * 0.08 + P1.y * 0.04;
    c.g -= P1.y * 0.06;
    c.b -= P1.x * 0.08 - P1.y * 0.04;
    c = (c - 0.5) * P0.y + 0.5;
    float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = clamp(mix(vec3(l), c, P0.z), 0.0, 1.0);
    c = clamp(c + P1.w * (1.0 - c) * (1.0 - c), 0.0, 1.0);
    // виньетка
    vec2 d = texCoord - 0.5;
    float v = smoothstep(0.85, 0.25, length(d) * 1.25);
    c *= mix(1.0, v, P1.z);
    fragColor = vec4(mix(src, c, P0.w), 1.0);
}
