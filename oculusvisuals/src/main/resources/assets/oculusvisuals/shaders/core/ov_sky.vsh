#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: шейдерное небо — один треугольник на весь экран; в вершинах луч взгляда в мире, время, оттенок
// направление на солнце (w — ночь 0..1) и цвет
// ванильного тумана (к нему сводится горизонт, чтобы дальний ландшафт не обрывался швом). Луч интерполируется линейно, во фрагменте нормализуется.

layout(location = 0) in vec2 Corner;
layout(location = 1) in vec4 RayTime;
layout(location = 2) in vec4 Tint;
layout(location = 3) in vec4 Sun;
layout(location = 4) in vec4 Fog;

layout(location = 0) out vec3 skyRay;
layout(location = 1) out vec4 skyTint;
layout(location = 2) flat out float skyTime;
layout(location = 3) flat out vec4 skySun;
layout(location = 4) flat out vec3 skyFog;

void main() {
    gl_Position = vec4(Corner, 0.0, 1.0);
    skyRay = RayTime.xyz;
    skyTint = Tint;
    skyTime = RayTime.w;
    skySun = Sun;
    skyFog = Fog.rgb;
}
