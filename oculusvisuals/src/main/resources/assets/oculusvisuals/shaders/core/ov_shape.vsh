#version 330

#moj_import <minecraft:dynamictransforms.glsl>
#moj_import <minecraft:projection.glsl>

// Фигуры OculusVisuals: каждая — один четырёхугольник, параметры фигуры лежат в вершинах.
in vec3 Position;
in vec4 Color;
in vec2 UV0;        // точка относительно центра фигуры (единицы фигуры)
in vec4 OvRect;     // x, y — половина размера; z — толщина обводки (0 — заливка); w — мягкость края / тени
in vec4 OvRadius;   // радиусы углов: левый верхний, правый верхний, правый нижний, левый нижний

out vec4 vColor;
out vec2 vLocal;
flat out vec4 vRect;
flat out vec4 vRadius;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vColor = Color;
    vLocal = UV0;
    vRect = OvRect;
    vRadius = OvRadius;
}
