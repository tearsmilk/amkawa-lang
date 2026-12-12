#version 330
#extension GL_ARB_separate_shader_objects : require

// OculusVisuals: стеклянный пар. Капли — эллипсы на экране (их проецирует GlassVaporModule), вместе они дают одно
// поле, как метаболлы; где поле сильное, картинка за ним преломляется, как сквозь стекло: смещение по градиенту
// поля, расщепление цветов, оттенок капли, светлый ободок и блик.
// Таблица Drops: строка на каплю — центр (u, v), расстояние, проявление, две полуоси (u, v), —, фаза, дрожь, блеск, цвет rgb.
// P0 = преломление, ободок, сила оттенка, рябь; P1 = прятать за стенами, расщепление цвета, время, дальность;
// P2 = A и B глубины (глубина = A + B / расстояние), число капель.

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D DropsSampler;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
    vec2 DepthSize;
    vec2 DropsSize;
};

layout(std140) uniform OvFx {
    vec4 P0;
    vec4 P1;
    vec4 P2;
    vec4 P3;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265;
const float LEVEL = 0.5; // уровень поля, где проходит край капли

float drop(int x, int y) {
    uvec4 b = uvec4(round(texelFetch(DropsSampler, ivec2(x, y), 0) * 255.0));
    return uintBitsToFloat((b.a << 24u) | (b.r << 16u) | (b.g << 8u) | b.b);
}

float hash13(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

// плавный шум −1..1 для ряби по стеклу
float ripple(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float a = mix(mix(hash13(i), hash13(i + vec3(1, 0, 0)), u.x), mix(hash13(i + vec3(0, 1, 0)), hash13(i + vec3(1, 1, 0)), u.x), u.y);
    float b = mix(mix(hash13(i + vec3(0, 0, 1)), hash13(i + vec3(1, 0, 1)), u.x), mix(hash13(i + vec3(0, 1, 1)), hash13(i + vec3(1, 1, 1)), u.x), u.y);
    return mix(a, b, u.z) * 2.0 - 1.0;
}

void main() {
    vec2 uv = texCoord;
    vec3 base = texture(InSampler, uv).rgb;
    fragColor = vec4(base, 1.0);
    int count = min(int(P2.z + 0.5), 96);
    if (count <= 0) return;
    float aspect = OutSize.x / max(OutSize.y, 1.0);
    float time = P1.z;

    // расстояние до мира в пикселе: глубина = A + B / расстояние (как бы игра её ни хранила)
    float sceneDepth = texture(DepthSampler, uv).r;
    float den = sceneDepth - P2.x;
    float sceneDist = abs(den) > 1e-9 ? P2.y / den : 1e9;
    bool hasScene = sceneDist > 0.0 && sceneDist < P1.w;

    float field = 0.0;
    vec2 grad = vec2(0.0);
    vec3 tintSum = vec3(0.0);
    float shineSum = 0.0;
    for (int i = 0; i < 96; i++) {
        if (i >= count) break;
        float env = drop(3, i);
        if (env <= 0.001) continue;
        vec2 c = vec2(drop(0, i), drop(1, i));
        vec2 e1 = vec2(drop(4, i), drop(5, i));
        vec2 e2 = vec2(drop(6, i), drop(7, i));
        // быстрый отсев по прямоугольнику
        vec2 ext = (abs(e1) + abs(e2)) * 1.35 + 0.004;
        if (any(greaterThan(abs(uv - c), ext))) continue;

        // точка в осях эллипса: решаем [E1 E2]·q = (uv − c)
        vec2 d = vec2((uv.x - c.x) * aspect, uv.y - c.y);
        vec2 a1 = vec2(e1.x * aspect, e1.y);
        vec2 a2 = vec2(e2.x * aspect, e2.y);
        float det = a1.x * a2.y - a1.y * a2.x;
        if (abs(det) < 1e-8) continue;
        vec2 q = vec2(a2.y * d.x - a2.x * d.y, -a1.y * d.x + a1.x * d.y) / det;

        // край капли дрожит: две гармоники по углу
        float phase = drop(9, i);
        float wob = drop(10, i);
        if (wob > 0.0) {
            float ang = atan(q.y, q.x);
            q /= 1.0 + wob * (0.6 * sin(ang * 3.0 + time * 2.1 + phase) + 0.4 * sin(ang * 5.0 - time * 1.6 + phase * 1.7));
        }
        float f = 1.0 - dot(q, q);
        if (f <= 0.0) continue;

        // капля за стеной прячется за ней
        float gate = 1.0;
        if (P1.x > 0.5 && hasScene) {
            gate = 1.0 - smoothstep(0.1, 0.9, drop(2, i) - sceneDist);
            if (gate <= 0.0) continue;
        }
        float k = env * gate;
        float w = f * f * k;
        field += w;
        // градиент поля в экранных координатах (через обратную матрицу осей)
        vec2 g = vec2(a2.y * q.x - a1.y * q.y, -a2.x * q.x + a1.x * q.y) / det;
        grad += -4.0 * f * k * g;
        tintSum += vec3(drop(12, i), drop(13, i), drop(14, i)) * w;
        shineSum += drop(11, i) * w;
    }
    if (field <= LEVEL * 0.35) return;

    float mask = smoothstep(LEVEL * 0.82, LEVEL * 1.18, field);
    float lens = sin(clamp((field - LEVEL * 0.82) / (LEVEL * 1.9), 0.0, 1.0) * PI);
    float gl = length(grad);
    vec2 gdir = gl > 1e-6 ? grad / gl : vec2(0.0, 1.0);
    vec2 off = -gdir * lens * P0.x;
    off += vec2(ripple(vec3(uv * 22.0, time * 0.35))) * P0.w * mask;
    off.x /= aspect;

    vec3 refr;
    float chroma = P1.y;
    if (chroma > 0.001) {
        refr.r = texture(InSampler, clamp(uv + off * (1.0 + chroma), 0.0, 1.0)).r;
        refr.g = texture(InSampler, clamp(uv + off, 0.0, 1.0)).g;
        refr.b = texture(InSampler, clamp(uv + off * (1.0 - chroma), 0.0, 1.0)).b;
    } else {
        refr = texture(InSampler, clamp(uv + off, 0.0, 1.0)).rgb;
    }
    float l = dot(refr, vec3(0.299, 0.587, 0.114));
    vec3 lit = mix(refr, vec3(1.0), clamp(l, 0.0, 1.0) * 0.35 * mask);
    vec3 tint = clamp(tintSum / max(field, 1e-4), 0.0, 1.0);
    vec3 col = mix(lit, lit * (tint * 0.85 + 0.35) + tint * 0.1, P0.z * mask);
    float rim = smoothstep(LEVEL * 0.82, LEVEL * 1.05, field) * (1.0 - smoothstep(LEVEL * 1.05, LEVEL * 1.85, field));
    col += (0.3 + tint * 0.7) * rim * P0.y;
    float shine = clamp(shineSum / max(field, 1e-4), 0.0, 1.0);
    float spec = pow(max(dot(-gdir, normalize(vec2(-0.42, 0.86))), 0.0), 7.0);
    col += vec3(spec * (0.18 + 0.55 * shine) * lens * P0.y);
    fragColor = vec4(mix(base, min(col, vec3(1.0)), mask), 1.0);
}
