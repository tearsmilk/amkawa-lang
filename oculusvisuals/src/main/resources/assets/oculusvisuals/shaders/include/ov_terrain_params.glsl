#ifndef OV_TERRAIN_PARAMS_GLSL
#define OV_TERRAIN_PARAMS_GLSL

// Параметры ландшафта от модулей OculusVisuals (core/fx/TerrainFx), обновляются каждый кадр.
layout(std140) uniform OvTerrain {
    vec4 OvWind;      // x — сила ветра, y — скорость, z — время в секундах
    vec4 OvSnow;      // x — покров 0..1, y — снег на кромках боковых граней, z — блеск
    vec4 OvSnowColor; // rgb — цвет снега
    vec4 OvWet;       // x — мокрость 0..1, y — лужи, z — отражения, w — круги от капель
    vec4 OvRain;      // x — сила дождя сейчас
};

#endif
