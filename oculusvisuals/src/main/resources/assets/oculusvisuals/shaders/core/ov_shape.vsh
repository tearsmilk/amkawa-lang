#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

// Фигуры OculusVisuals: каждая — один четырёхугольник, параметры фигуры лежат в вершинах.
layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;        // точка относительно центра фигуры (единицы фигуры)
layout(location = 3) in vec4 OvRect;     // x, y — половина размера; z — толщина обводки (0 — заливка); w — мягкость края / тени
layout(location = 4) in vec4 OvRadius;   // параметры формы: радиусы углов прямоугольника / дуга / точки треугольника и отрезка
layout(location = 5) in vec4 OvExtra;    // x — вид фигуры (0 прямоугольник, 1 дуга, 2 треугольник, 3 отрезок, 4 сердце), yzw — доп. параметры
layout(location = 6) in vec4 OvClip;     // обрезка: прямоугольник в координатах GUI
layout(location = 7) in vec4 OvClipStyle;// обрезка: радиус углов, затухание сверху, затухание снизу

layout(location = 0) out vec4 vColor;
layout(location = 1) out vec2 vLocal;
layout(location = 2) out vec2 vGui;
layout(location = 3) flat out vec4 vRect;
layout(location = 4) flat out vec4 vRadius;
layout(location = 5) flat out vec4 vExtra;
layout(location = 6) flat out vec4 vClip;
layout(location = 7) flat out vec4 vClipStyle;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vColor = Color;
    vLocal = UV0;
    vGui = Position.xy;
    vRect = OvRect;
    vRadius = OvRadius;
    vExtra = OvExtra;
    vClip = OvClip;
    vClipStyle = OvClipStyle;
}
