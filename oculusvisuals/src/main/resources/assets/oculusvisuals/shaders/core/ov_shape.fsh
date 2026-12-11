#version 330

#moj_import <minecraft:dynamictransforms.glsl>

in vec4 vColor;
in vec2 vLocal;
flat in vec4 vRect;
flat in vec4 vRadius;

out vec4 fragColor;

// Знаковое расстояние до скруглённого прямоугольника (отрицательное внутри), свой радиус у каждого угла.
float roundedBox(vec2 p, vec2 halfSize, vec4 r) {
    float c = p.x > 0.0 ? (p.y > 0.0 ? r.z : r.y) : (p.y > 0.0 ? r.w : r.x);
    c = min(c, min(halfSize.x, halfSize.y));
    vec2 q = abs(p) - halfSize + c;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - c;
}

void main() {
    float d = roundedBox(vLocal, vRect.xy, vRadius);
    float border = vRect.z;
    float soft = vRect.w;
    if (border > 0.0) d = abs(d + border * 0.5) - border * 0.5;

    // ширина одного пикселя экрана в единицах фигуры — край всегда сглажен ровно на пиксель, на любом масштабе
    float aa = max(length(vec2(dFdx(vLocal.x), dFdy(vLocal.y))) * 0.70710678, 1.0e-4);
    float coverage = soft > 0.0 ? 1.0 - smoothstep(-soft, soft, d) : clamp(0.5 - d / aa, 0.0, 1.0);

    vec4 color = vColor * ColorModulator;
    float alpha = color.a * coverage;
    if (alpha <= 0.0) discard;
    fragColor = vec4(color.rgb, alpha);
}
