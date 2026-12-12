#ifndef OV_WIND_GLSL
#define OV_WIND_GLSL

// Ветер в траве и листве (OculusVisuals). Качаются только вершины, подкрашенные цветом биома в зелёный,
// жёлтый или оранжевый (трава, листва, лианы — в том числе перекрашенные «Сезонами»); красный редстоун и
// неподкрашенные блоки стоят. По миру бегут широкие волны порывов, поверх — мелкая дрожь листьев.
vec3 ov_wind(vec3 worldPos, vec4 tint, float strength, float speed, float time) {
    if (strength <= 0.0) return vec3(0.0);
    float top = max(tint.r, max(tint.g, tint.b));
    float sway = smoothstep(0.03, 0.10, max(tint.r, tint.g) - tint.b) * step(0.3 * top, tint.g);
    if (sway <= 0.0) return vec3(0.0);

    float t = time * speed;
    vec2 dir = normalize(vec2(1.0, 0.38));
    float along = dot(worldPos.xz, dir);
    float wave = 0.5 + 0.5 * sin(along * 0.085 - t * 1.35);
    float gust = wave * wave * wave * (0.62 + 0.38 * sin(along * 0.022 - t * 0.29));
    float flutter = sin(t * 2.5 + worldPos.x * 0.87 + worldPos.z * 0.69 + worldPos.y * 0.51) * 0.6
                  + sin(t * 4.2 + worldPos.z * 1.31 - worldPos.x * 0.41) * 0.3;
    vec3 push = vec3(dir.x, 0.0, dir.y) * (0.014 + gust * 0.085 + flutter * 0.017 * (0.4 + gust));
    push.y = flutter * 0.006 - gust * 0.01;
    return push * sway * strength;
}

#endif
