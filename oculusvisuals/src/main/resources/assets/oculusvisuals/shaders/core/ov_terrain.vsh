#version 330
#extension GL_ARB_separate_shader_objects : require

// Ландшафт OculusVisuals: ванильный terrain.vsh + ветер и данные для снега / луж во фрагментном шейдере.

#include <minecraft:fog.glsl>
#include <minecraft:globals.glsl>
#include <minecraft:projection.glsl>
#include <minecraft:sample_lightmap.glsl>
#include <minecraft:terrainglobals.glsl>
#ifndef MULTIDRAW_TERRAIN
    #include <minecraft:chunksection.glsl>
#endif
#include <oculusvisuals:ov_terrain_params.glsl>
#include <oculusvisuals:ov_wind.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;
#ifdef MULTIDRAW_TERRAIN
layout(location = 4) in ivec3 ChunkPosition;
layout(location = 5) in float ChunkVisibility;
#endif

uniform sampler2D Sampler2;

layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;
layout(location = 4) out float chunkVisibility;
layout(location = 5) out vec3 ovRelPos;
layout(location = 6) out vec3 ovWorldPos;
layout(location = 7) out vec4 ovLight;
layout(location = 8) out vec2 ovSkyBlock;

void main() {
    vec3 pos = Position + (ChunkPosition - CameraBlockPos) + CameraOffset;
    // мировые координаты по модулю 4096 блоков: шум не теряет точность вдали от нуля
    vec3 world = vec3(ChunkPosition & ivec3(4095)) + Position;
#ifndef OV_SOLID
    pos += ov_wind(Position + vec3(ChunkPosition), Color, OvWind.x, OvWind.y, OvWind.z);
#endif
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);

    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
    ovLight = sample_lightmap(Sampler2, UV2);
    vertexColor = Color * ovLight;
    texCoord0 = UV0;
    ovRelPos = pos;
    ovWorldPos = world;
    ovSkyBlock = vec2(UV2.y, UV2.x) / 240.0;

    const float chunkFullyVisibleRange = 16.0;
    float dist = length(pos);
    chunkVisibility = mix(1.0, ChunkVisibility, clamp((dist - chunkFullyVisibleRange) / chunkFullyVisibleRange, 0.0, 1.0));
}
