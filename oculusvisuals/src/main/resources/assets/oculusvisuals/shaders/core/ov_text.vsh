#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 3) in vec4 OvClip;      // обрезка по скруглённой панели (см. ov_clip.glsl)
layout(location = 4) in vec4 OvClipStyle;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out vec2 vGui;
layout(location = 3) flat out vec4 vClip;
layout(location = 4) flat out vec4 vClipStyle;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    texCoord0 = UV0;
    vertexColor = Color;
    vGui = Position.xy;
    vClip = OvClip;
    vClipStyle = OvClipStyle;
}
