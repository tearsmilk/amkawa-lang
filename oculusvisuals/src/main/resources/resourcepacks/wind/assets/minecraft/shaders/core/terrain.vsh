#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals «Ветер в траве»: ванильный terrain.vsh + смещение вершин травы и листвы (oculusvisuals:ov_wind.glsl).
// Строки OV_WIND_PACK_* мод заменяет настройками модуля при загрузке ресурсов.
#define OV_WIND_PACK_STRENGTH 1.0
#define OV_WIND_PACK_SPEED 1.0

#include <minecraft:fog.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <minecraft:terrainglobals.glsl>
#ifndef MULTIDRAW_TERRAIN
    #include <minecraft:chunksection.glsl>
#endif
#include <oculusvisuals:ov_wind.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) in ivec3 ChunkPosition;
layout(location = 5) in float ChunkVisibility;
#endif

#ifndef OIT_ALPHA_ONLY
uniform sampler2D Sampler2;
#endif

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;
layout(location = 4) out float chunkVisibility;

void main() {
    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;
#ifdef ALPHA_CUTOUT
    // только слой с вырезом (трава, листва); у прозрачного слоя порог выреза меньше — вода и стекло стоят
    if (ALPHA_CUTOUT > 0.3) {
        pos += ov_wind(Position + vec3(ChunkPosition), Color, OV_WIND_PACK_STRENGTH, OV_WIND_PACK_SPEED, GameTime * 1200.0);
    }
#endif
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);

    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
    #ifndef OIT_ALPHA_ONLY
    vertexColor = Color * sample_lightmap(Sampler2, UV2);
    #else
    vertexColor = Color;
    #endif
    texCoord0 = UV0;

    const float chunkFullyVisibleRange = 16.0;
    float dist = length(pos);
    chunkVisibility = mix(1.0, ChunkVisibility, clamp((dist - chunkFullyVisibleRange) / chunkFullyVisibleRange, 0.0, 1.0));
}
