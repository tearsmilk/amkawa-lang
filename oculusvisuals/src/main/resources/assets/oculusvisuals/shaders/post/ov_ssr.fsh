#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: экранные отражения (SSR). Вода находится по карте воды (прозрачная вода может не писать глубину),
// её нормаль качают волны; гладкие поверхности (ровный по цвету участок) и мокрая земля в дождь отражают слабее.
// Луч отражения идёт по миру шагами растущей длины, каждый шаг проецируется в кадр и сравнивается с глубиной;
// после пересечения — несколько шагов деления пополам. Не нашли — отражается небо (цвета неба и тумана).
// P0 = вода, гладкие поверхности, волны, мокрая земля; P1 = дальность (блоки), шаги.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;

#include <oculusvisuals:ov_world.glsl>

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
    vec2 DepthSize;
    vec2 WorldSize;
};

layout(std140) uniform OvFx {
    vec4 P0;
    vec4 P1;
    vec4 P2;
    vec4 P3;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec3 skyIn(vec3 dir) {
    float up = clamp(dir.y, 0.0, 1.0);
    return mix(W_fog, W_sky, smoothstep(0.0, 0.4, up)) * mix(1.0, 0.25, W_night);
}

// у краёв кадра отражение растворяется: за краем данных нет
float edgeFade(vec2 uv) {
    vec2 e = min(uv, 1.0 - uv);
    return smoothstep(0.0, 0.08, min(e.x, e.y));
}

// xy — точка кадра, z — уверенность 0..1 (0 — не нашли)
vec3 trace(vec3 origin, vec3 dir, float maxDist, int steps) {
    float stepLen = 0.22;
    float travelled = 0.0;
    vec3 front = origin;
    float frontDist = 0.0;
    bool hasFront = false;
    for (int i = 0; i < 48; i++) {
        if (i >= steps) break;
        travelled += stepLen;
        if (travelled > maxDist) break;
        vec3 at = origin + dir * travelled;
        vec4 q = project(at);
        if (q.w < 0.0 || !onScreen(q.xy)) break;
        float d = depthAt(q.xy);
        if (isSky(d)) {
            hasFront = false;
        } else {
            float surface = length(toWorld(q.xy, d));
            float behind = length(at) - surface;
            if (behind <= 0.0) {
                front = at;
                frontDist = surface;
                hasFront = true;
            } else if (hasFront && behind <= stepLen + 0.2 && abs(frontDist - surface) <= stepLen + 0.3) {
                // пересекли поверхность спереди — уточняем делением пополам (силуэт мог прыгнуть на другую глубину)
                vec3 a = front;
                vec3 b = at;
                for (int k = 0; k < 5; k++) {
                    vec3 m = (a + b) * 0.5;
                    vec4 mq = project(m);
                    if (mq.w < 0.0 || !onScreen(mq.xy)) return vec3(0.0);
                    float md = depthAt(mq.xy);
                    if (isSky(md)) return vec3(0.0);
                    if (length(m) > length(toWorld(mq.xy, md))) b = m; else a = m;
                }
                vec4 hq = project(b);
                if (hq.w < 0.0 || !onScreen(hq.xy)) return vec3(0.0);
                float hd = depthAt(hq.xy);
                if (isSky(hd)) return vec3(0.0);
                float gap = length(b) - length(toWorld(hq.xy, hd));
                return vec3(hq.xy, edgeFade(hq.xy) * (1.0 - smoothstep(0.06, 0.25, gap)));
            } else {
                hasFront = false;
            }
        }
        stepLen *= 1.18;
    }
    return vec3(0.0);
}

// наклон поверхности воды: три бегущие волны разной длины, по мировым координатам (не плывут за камерой)
vec2 waveSlope(vec2 pos) {
    const float k = 6.2831853 / 512.0;
    const vec2 a = vec2(27.0, 13.0) * k;
    const vec2 b = vec2(-18.0, 39.0) * k;
    const vec2 c = vec2(69.0, -37.0) * k;
    float t = W_time * (6.2831853 / 60.0);
    return a * (0.025 * cos(dot(a, pos) - t * 7.0))
         + b * (0.018 * cos(dot(b, pos) + t * 11.0))
         + c * (0.006 * cos(dot(c, pos) - t * 17.0));
}

vec3 water(vec3 scene, vec3 surface, vec3 view) {
    vec3 n = vec3(0.0, 1.0, 0.0);
    float waves = P0.z * (1.0 + W_rain);
    if (waves > 0.0) {
        vec2 s = waveSlope(mod((surface + W_camera).xz, 512.0)) * waves;
        n = normalize(vec3(-s.x, 1.0, -s.y));
    }
    vec3 dir = reflect(view, n);
    dir = normalize(vec3(dir.x, max(dir.y, 0.025), dir.z));
    vec3 refl = skyIn(dir);
    vec3 hit = trace(surface + vec3(0.0, 0.075, 0.0), dir, P1.x, int(P1.y));
    // в воде отражается только то, что выше неё
    if (hit.z > 0.0 && worldAt(hit.xy).y > surface.y + 0.08) refl = mix(refl, textureLod(InSampler, hit.xy, 0.0).rgb, hit.z);
    float cosv = clamp(dot(n, -view), 0.0, 1.0);
    float fresnel = 0.02 + 0.98 * pow(1.0 - cosv, 5.0);
    float w = mix(0.2, 0.85, fresnel) * smoothstep(0.0002, 0.012, -view.y);
    return mix(scene, refl, clamp(w * P0.x, 0.0, 0.75));
}

vec3 ground(vec3 scene, vec3 p, vec3 view) {
    if (P0.y <= 0.0 && W_rain * P0.w <= 0.0) return scene;
    vec2 px = 1.0 / DepthSize;
    vec3 n = blockNormal(texCoord, p, px);
    if (dot(n, n) < 0.5) return scene;
    // гладкость — насколько ровный цвет вокруг: стекло, лёд, кварц, металл ровные, земля и листва — нет
    float l = luma(scene);
    float variance = abs(luma(texture(InSampler, texCoord + vec2(px.x * 1.5, 0.0)).rgb) - l)
                   + abs(luma(texture(InSampler, texCoord - vec2(px.x * 1.5, 0.0)).rgb) - l)
                   + abs(luma(texture(InSampler, texCoord + vec2(0.0, px.y * 1.5)).rgb) - l);
    float smoothness = 1.0 - smoothstep(0.0, 0.06, variance);
    float wet = W_rain * P0.w * W_skyLight * smoothstep(0.6, 0.95, n.y);
    float cosv = clamp(dot(n, -view), 0.0, 1.0);
    float amount = (smoothness * P0.y * 0.24 + wet * 0.4) * smoothstep(0.08, 0.28, cosv);
    if (amount <= 0.01) return scene;
    vec3 dir = reflect(view, n);
    vec3 refl = skyIn(dir);
    vec3 hit = trace(p + n * 0.075, dir, P1.x, int(P1.y));
    if (hit.z > 0.0) refl = mix(refl, textureLod(InSampler, hit.xy, 0.0).rgb, hit.z);
    float fresnel = 0.02 + 0.98 * pow(1.0 - cosv, 5.0);
    return scene + refl * (1.0 - scene) * clamp(fresnel * amount, 0.0, 0.4);
}

void main() {
    worldSetup();
    vec3 scene = texture(InSampler, texCoord).rgb;
    fragColor = vec4(scene, 1.0);
    if (W_underwater > 0.5) return;
    float depth = depthAt(texCoord);
    bool sky = isSky(depth);
    vec3 p = toWorld(texCoord, sky ? 0.5 : depth);
    float dist = length(p);
    vec3 view = p / dist;
    float w = P0.x > 0.0 ? screenWater(p, dist, sky) : -1.0;
    if (w > 0.0) {
        fragColor = vec4(water(scene, view * w, view), 1.0);
    } else if (!sky && dist >= 0.7 && dist <= 128.0) {
        fragColor = vec4(ground(scene, p, view), 1.0);
    }
}
