#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <oculusvisuals:ov_clip.glsl>

layout(location = 0) in vec4 vColor;
layout(location = 1) in vec2 vLocal;
layout(location = 2) in vec2 vGui;
layout(location = 3) flat in vec4 vRect;
layout(location = 4) flat in vec4 vRadius;
layout(location = 5) flat in vec4 vExtra;
layout(location = 6) flat in vec4 vClip;
layout(location = 7) flat in vec4 vClipStyle;

layout(location = 0) out vec4 fragColor;

const float PI2 = 6.28318530718;

float dot2(vec2 v) { return dot(v, v); }

// Знаковое расстояние до скруглённого прямоугольника (отрицательное внутри), свой радиус у каждого угла.
float roundedBox(vec2 p, vec2 halfSize, vec4 r) {
    float c = p.x > 0.0 ? (p.y > 0.0 ? r.z : r.y) : (p.y > 0.0 ? r.w : r.x);
    c = min(c, min(halfSize.x, halfSize.y));
    vec2 q = abs(p) - halfSize + c;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - c;
}

// Дуга окружности радиуса R и толщины th от угла a0 (по часовой, от оси x) длиной sweep, концы скруглены.
float arc(vec2 p, float R, float th, float a0, float sweep) {
    if (sweep >= PI2 - 1.0e-3) return abs(length(p) - R) - th * 0.5;
    float a = atan(p.y, p.x);
    float t = mod(a - a0, PI2);
    if (t <= sweep) return abs(length(p) - R) - th * 0.5;
    vec2 e0 = R * vec2(cos(a0), sin(a0));
    vec2 e1 = R * vec2(cos(a0 + sweep), sin(a0 + sweep));
    return sqrt(min(dot2(p - e0), dot2(p - e1))) - th * 0.5;
}

// Треугольник по трём точкам (формула расстояния до ломаной со знаком).
float triangle(vec2 p, vec2 p0, vec2 p1, vec2 p2) {
    vec2 e0 = p1 - p0, e1 = p2 - p1, e2 = p0 - p2;
    vec2 v0 = p - p0, v1 = p - p1, v2 = p - p2;
    vec2 pq0 = v0 - e0 * clamp(dot(v0, e0) / dot(e0, e0), 0.0, 1.0);
    vec2 pq1 = v1 - e1 * clamp(dot(v1, e1) / dot(e1, e1), 0.0, 1.0);
    vec2 pq2 = v2 - e2 * clamp(dot(v2, e2) / dot(e2, e2), 0.0, 1.0);
    float s = sign(e0.x * e2.y - e0.y * e2.x);
    vec2 d = min(min(vec2(dot(pq0, pq0), s * (v0.x * e0.y - v0.y * e0.x)),
                     vec2(dot(pq1, pq1), s * (v1.x * e1.y - v1.y * e1.x))),
                     vec2(dot(pq2, pq2), s * (v2.x * e2.y - v2.y * e2.x)));
    return -sqrt(d.x) * sign(d.y);
}

// Отрезок толщины th со скруглёнными концами.
float segment(vec2 p, vec2 a, vec2 b, float th) {
    vec2 pa = p - a, ba = b - a;
    float h = clamp(dot(pa, ba) / max(dot(ba, ba), 1.0e-6), 0.0, 1.0);
    return length(pa - ba * h) - th * 0.5;
}

// Сердце в единичном масштабе: острие внизу в (0, 0), доли сверху (y вверх).
float heart(vec2 p) {
    p.x = abs(p.x);
    if (p.y + p.x > 1.0) return sqrt(dot2(p - vec2(0.25, 0.75))) - 0.35355339;
    return sqrt(min(dot2(p - vec2(0.0, 1.0)), dot2(p - 0.5 * max(p.x + p.y, 0.0)))) * sign(p.x - p.y);
}

void main() {
    int mode = int(vExtra.x + 0.5);
    float d;
    if (mode == 1) d = arc(vLocal, vRadius.x, vRadius.y, vRadius.z, vRadius.w);
    else if (mode == 2) d = triangle(vLocal, vRadius.xy, vRadius.zw, vExtra.yz) - vExtra.w;
    else if (mode == 3) d = segment(vLocal, vRadius.xy, vRadius.zw, vExtra.y);
    else if (mode == 4) {
        float s = vRadius.x;
        d = heart(vec2(vLocal.x, -vLocal.y) / s + vec2(0.0, 0.5518)) * s;
    }
    else d = roundedBox(vLocal, vRect.xy, vRadius);
    float border = vRect.z;
    float soft = vRect.w;
    if (border > 0.0) d = abs(d + border * 0.5) - border * 0.5;

    // ширина одного пикселя экрана в единицах фигуры — край всегда сглажен ровно на пиксель, на любом масштабе
    float aa = max(length(vec2(dFdx(vLocal.x), dFdy(vLocal.y))) * 0.70710678, 1.0e-4);
    float coverage = soft > 0.0 ? 1.0 - smoothstep(-soft, soft, d) : clamp(0.5 - d / aa, 0.0, 1.0);
    coverage *= ovClip(vGui, vClip, vClipStyle);

    vec4 color = vColor * ColorModulator;
    float alpha = color.a * coverage;
    if (alpha <= 0.0) discard;
    fragColor = vec4(color.rgb, alpha);
}
