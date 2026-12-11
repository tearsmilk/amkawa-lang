// Обрезка по скруглённой панели с мягким затуханием краёв (общая для фигур и текста OculusVisuals).
// clip — прямоугольник в координатах GUI (x0, y0, x1, y1); style — радиус углов, затухание сверху и снизу (единицы GUI).
float ovClip(vec2 p, vec4 clip, vec4 style) {
    if (clip.z - clip.x > 1.0e5) return 1.0;
    vec2 c = (clip.xy + clip.zw) * 0.5;
    vec2 h = max((clip.zw - clip.xy) * 0.5, vec2(0.0));
    float r = min(style.x, min(h.x, h.y));
    vec2 q = abs(p - c) - h + r;
    float d = min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    float aa = max(fwidth(p.x), 1.0e-4);
    float k = clamp(0.5 - d / aa, 0.0, 1.0);
    // мягкое затухание к верхнему и нижнему краю: контент «растворяется», а не режется
    if (style.y > 0.0) k *= smoothstep(0.0, 1.0, clamp((p.y - clip.y) / style.y, 0.0, 1.0));
    if (style.z > 0.0) k *= smoothstep(0.0, 1.0, clamp((clip.w - p.y) / style.z, 0.0, 1.0));
    return k;
}
