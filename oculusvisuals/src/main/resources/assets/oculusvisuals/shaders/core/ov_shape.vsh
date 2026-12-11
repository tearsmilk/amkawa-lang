#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Фигуры OculusVisuals: каждая — один четырёхугольник, параметры фигуры лежат в вершинах.
in vec3 Position;
in vec4 Color;
in vec2 UV0;        // точка относительно центра фигуры (единицы фигуры)
in vec4 OvRect;     // x, y — половина размера; z — толщина обводки (0 — заливка); w — мягкость края / тени
in vec4 OvRadius;   // параметры формы: радиусы углов прямоугольника / дуга / точки треугольника и отрезка
in vec4 OvExtra;    // x — вид фигуры (0 прямоугольник, 1 дуга, 2 треугольник, 3 отрезок, 4 сердце), yzw — доп. параметры
in vec4 OvClip;     // обрезка: прямоугольник в координатах GUI
in vec4 OvClipStyle;// обрезка: радиус углов, затухание сверху, затухание снизу

out vec4 vColor;
out vec2 vLocal;
out vec2 vGui;
flat out vec4 vRect;
flat out vec4 vRadius;
flat out vec4 vExtra;
flat out vec4 vClip;
flat out vec4 vClipStyle;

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
