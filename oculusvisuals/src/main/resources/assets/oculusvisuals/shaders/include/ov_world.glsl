#ifndef OV_WORLD_GLSL
#define OV_WORLD_GLSL

// OculusVisuals: общие данные мира для экранных эффектов (таблица world_params из WorldParams.java)
// и помощники, которые возвращают пиксель кадра обратно в мир. Позиции — относительно камеры, в блоках.
// Перед include должен быть объявлен sampler2D DepthSampler (глубина minecraft:main).

uniform sampler2D WorldSampler;

// одно число таблицы: четыре байта пикселя (a — старший, затем r, g, b)
float ovFloat(int i) {
    uvec4 b = uvec4(round(texelFetch(WorldSampler, ivec2(i % 64, i / 64), 0) * 255.0));
    return uintBitsToFloat((b.a << 24u) | (b.r << 16u) | (b.g << 8u) | b.b);
}

vec3 ovVec(int i) {
    return vec3(ovFloat(i), ovFloat(i + 1), ovFloat(i + 2));
}

mat4 ovMat(int base) {
    mat4 m;
    for (int c = 0; c < 4; c++) {
        m[c] = vec4(ovFloat(base + c * 4), ovFloat(base + c * 4 + 1), ovFloat(base + c * 4 + 2), ovFloat(base + c * 4 + 3));
    }
    return m;
}

mat4 W_inv;        // экран → мир
mat4 W_proj;       // мир → экран
bool W_zeroOne;    // глубина 0..1 (иначе −1..1)
float W_time;      // секунды
vec3 W_sun;
vec3 W_moon;
float W_night;
float W_rain;
float W_underwater;
vec3 W_camera;     // x и z по модулю 512
vec2 W_waterOrigin;
float W_skyLight;
vec3 W_fog;
float W_distance;
float W_dimension;
vec3 W_sky;
float W_waterLow;
float W_waterHigh;
bool W_fixedSky;

void worldSetup() {
    W_inv = ovMat(0);
    W_proj = ovMat(16);
    W_zeroOne = ovFloat(32) > 0.5;
    W_time = ovFloat(33);
    W_sun = ovVec(34);
    W_moon = ovVec(37);
    W_night = ovFloat(40);
    W_rain = ovFloat(41);
    W_underwater = ovFloat(42);
    W_camera = ovVec(43);
    W_waterOrigin = vec2(ovFloat(46), ovFloat(47));
    W_skyLight = ovFloat(48);
    W_fog = ovVec(49);
    W_distance = ovFloat(52);
    W_dimension = ovFloat(53);
    W_sky = ovVec(54);
    W_waterLow = ovFloat(57);
    W_waterHigh = ovFloat(58);
    W_fixedSky = ovFloat(59) > 0.5;
}

// в 26.x глубина обратная: небо — 0, ближнее — к 1
bool isSky(float d) {
    return d <= 0.0 || d >= 1.0;
}

float depthAt(vec2 uv) {
    ivec2 size = textureSize(DepthSampler, 0);
    return texelFetch(DepthSampler, clamp(ivec2(uv * vec2(size)), ivec2(0), size - 1), 0).r;
}

vec3 toWorld(vec2 uv, float d) {
    vec4 p = W_inv * vec4(uv * 2.0 - 1.0, W_zeroOne ? d : d * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

vec3 worldAt(vec2 uv) {
    return toWorld(uv, depthAt(uv));
}

vec3 viewDir(vec2 uv) {
    return normalize(toWorld(uv, 0.5));
}

// xy — экран 0..1, z — глубина; w < 0, если точка за камерой
vec4 project(vec3 p) {
    vec4 c = W_proj * vec4(p, 1.0);
    if (c.w <= 0.01) return vec4(-1.0);
    vec3 n = c.xyz / c.w;
    return vec4(n.xy * 0.5 + 0.5, W_zeroOne ? n.z : n.z * 0.5 + 0.5, 1.0);
}

bool onScreen(vec2 uv) {
    return all(greaterThanEqual(uv, vec2(0.0))) && all(lessThanEqual(uv, vec2(1.0)));
}

// смещение к соседней точке той же поверхности (или ноль, если там небо или далёкий другой предмет)
vec3 neighbour(vec2 uv, vec3 p, float limit2) {
    if (!onScreen(uv)) return vec3(0.0);
    float d = depthAt(uv);
    if (isSky(d)) return vec3(0.0);
    vec3 o = toWorld(uv, d) - p;
    return dot(o, o) <= limit2 ? o : vec3(0.0);
}

// касательная: из двух соседей берём ближнего, чтобы не перескочить через край блока
vec3 tangent(vec2 uv, vec3 p, vec2 du, float limit2) {
    vec3 a = neighbour(uv + du, p, limit2);
    vec3 b = -neighbour(uv - du, p, limit2);
    float la = dot(a, a);
    float lb = dot(b, b);
    if (lb == 0.0) return a;
    if (la == 0.0) return b;
    return la < lb ? a : b;
}

// нормаль из глубины; ноль, если поверхность не восстановить
vec3 normalAt(vec2 uv, vec3 p, vec2 px) {
    float span = max(0.18, length(p) * max(px.x, px.y) * 4.0);
    vec3 n = cross(tangent(uv, p, vec2(px.x, 0.0), span * span), tangent(uv, p, vec2(0.0, px.y), span * span));
    float l2 = dot(n, n);
    if (!(l2 > 1e-16)) return vec3(0.0);
    n *= inversesqrt(l2);
    return dot(n, p) > 0.0 ? -n : n;
}

// грани блоков почти всегда смотрят вдоль осей — прижимаем нормаль к оси, чтобы не было швов
vec3 blockNormal(vec2 uv, vec3 p, vec2 px) {
    vec3 n = normalAt(uv, p, px);
    vec3 a = abs(n);
    if (a.x >= 0.95) return vec3(sign(n.x), 0.0, 0.0);
    if (a.y >= 0.95) return vec3(0.0, sign(n.y), 0.0);
    if (a.z >= 0.95) return vec3(0.0, 0.0, sign(n.z));
    return n;
}

// ---------------------------------------------------------------------------------- вода

bool inGrid(ivec2 c) {
    return all(greaterThanEqual(c, ivec2(0))) && all(lessThan(c, ivec2(64)));
}

float waterColumn(ivec2 c) {
    return inGrid(c) ? ovFloat(64 + c.y * 64 + c.x) : -9999.0;
}

// поверхность воды над колонкой точки (относительно глаз) или меньше −9000
float waterAt(vec3 p) {
    return waterColumn(ivec2(floor(p.xz - W_waterOrigin)));
}

// отрезок луча внутри квадрата карты по одной оси
bool clipAxis(float origin, float ray, inout float t0, inout float t1) {
    if (abs(ray) < 1e-7) return origin >= 0.0 && origin < 64.0;
    vec2 t = (vec2(0.0, 64.0) - origin) / ray;
    t0 = max(t0, min(t.x, t.y));
    t1 = min(t1, max(t.x, t.y));
    return t0 < t1;
}

// Расстояние по лучу до поверхности воды: шаг по колонкам карты (DDA), в каждой — пересечение с её высотой.
float waterAlongRay(vec3 ray, float maxDistance) {
    if (W_waterHigh <= -9000.0 || ray.y >= -0.0001 || maxDistance < 0.15) return -1.0;
    float t0 = max(0.1, (W_waterHigh + 0.004) / ray.y);
    float t1 = min(maxDistance + 0.025, (W_waterLow - 0.004) / ray.y);
    if (t0 >= t1 || !clipAxis(-W_waterOrigin.x, ray.x, t0, t1) || !clipAxis(-W_waterOrigin.y, ray.z, t0, t1)) return -1.0;
    float start = min(t0 + 0.0001, t1);
    vec2 at = ray.xz * start - W_waterOrigin;
    ivec2 cell = ivec2(floor(at));
    ivec2 dir = ivec2(sign(ray.xz));
    vec2 delta = 1.0 / max(abs(ray.xz), vec2(1e-7));
    vec2 f = fract(at);
    vec2 next = start + mix(f, 1.0 - f, greaterThan(ray.xz, vec2(0.0))) * delta;
    if (dir.x == 0) next.x = 1e8;
    if (dir.y == 0) next.y = 1e8;
    float enter = t0;
    for (int i = 0; i < 128; i++) {
        if (!inGrid(cell)) break;
        float leave = min(min(next.x, next.y), t1);
        float surface = waterColumn(cell);
        if (surface > -9000.0) {
            float hit = surface / ray.y;
            if (hit >= enter && hit <= leave) return hit;
        }
        if (leave >= t1) break;
        if (next.x <= next.y) {
            enter = next.x;
            next.x += delta.x;
            cell.x += dir.x;
        } else {
            enter = next.y;
            next.y += delta.y;
            cell.y += dir.y;
        }
    }
    return -1.0;
}

// Расстояние до воды, видимой в пикселе (прозрачная вода может не писать глубину — за ней берег или дно).
float screenWater(vec3 p, float dist, bool sky) {
    if (W_underwater >= 0.5 || dist < 1e-5 || W_waterHigh <= -9000.0) return -1.0;
    float scene = sky ? 128.0 : min(dist, 128.0);
    if (scene < 0.7) return -1.0;
    if (!sky && dist <= 128.0) {
        float s = waterAt(p);
        if (s > -9000.0 && abs(s - p.y) < 0.12) return dist; // поверхность сама попала в глубину
    }
    return waterAlongRay(p / dist, scene);
}

// ---------------------------------------------------------------------------------- шум

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float hash12(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * 0.1031);
    q += dot(q, q.yzx + 33.33);
    return fract((q.x + q.y) * q.z);
}

float hash13(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

vec2 hash22(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    q += dot(q, q.yzx + 33.33);
    return fract((q.xx + q.yz) * q.zy);
}

float ovNoise2(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), u.x), mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), u.x), u.y);
}

float ovNoise3(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float a = mix(mix(hash13(i), hash13(i + vec3(1, 0, 0)), u.x), mix(hash13(i + vec3(0, 1, 0)), hash13(i + vec3(1, 1, 0)), u.x), u.y);
    float b = mix(mix(hash13(i + vec3(0, 0, 1)), hash13(i + vec3(1, 0, 1)), u.x), mix(hash13(i + vec3(0, 1, 1)), hash13(i + vec3(1, 1, 1)), u.x), u.y);
    return mix(a, b, u.z);
}

// дрожание шага от пикселя к пикселю (градиентный шум Хименеса): ступеньки марша сливаются, а не идут полосами
float stepJitter(vec2 frag) {
    return fract(52.9829189 * fract(dot(frag, vec2(0.06711056, 0.00583715))));
}

#endif
