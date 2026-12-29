package milk.oculusvisuals.core.ui;

import milk.oculusvisuals.core.render.Gfx;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Векторные значки интерфейса. Каждый значок нарисован фигурами шейдера Gfx (отрезки со скруглёнными концами, дуги,
 * кольца, треугольники, прямоугольники) в своей сетке 16×16 с центром в (0, 0) и масштабируется под любой размер —
 * поэтому значки чёткие на любом масштабе GUI, в отличие от символов ♫ ⚙ ✦ пиксельного шрифта.
 * Толщина линии по умолчанию — 1,6 единицы сетки (как у тонких системных значков).
 */
public final class Icons {
    private Icons() {}

    public enum Icon {
        HOME, SPARKLES, PARTICLES, NOTE, GRID, LAYERS, MONITOR, GEAR, SEARCH, HEART, HEART_FILL,
        PLAY, PAUSE, NEXT, PREV, SHUFFLE, REPEAT, REPEAT_ONE, VOLUME, VOLUME_LOW, VOLUME_MUTE,
        PLUS, MINUS, MORE, CLOSE, SQUARE, USER, USERS, FOLDER, PENCIL, EYE, LINK,
        ARROW_RIGHT, ARROW_LEFT, CHEVRON_DOWN, CHEVRON_RIGHT, CHEVRON_LEFT, CHECK, RESET, SUN, DROP, TRASH, DOWNLOAD, KEY, RADIO,
        CLOUD, CROWN, CHART
    }

    /** Значок по центру (cx, cy) размером size (сторона сетки 16), толщина линии по умолчанию. */
    public static void draw(GuiGraphicsExtractor g, Icon icon, float cx, float cy, float size, int color) {
        draw(g, icon, cx, cy, size, 1.6f, color);
    }

    /** То же со своей толщиной линии (в единицах сетки 16). */
    public static void draw(GuiGraphicsExtractor g, Icon icon, float cx, float cy, float size, float stroke, int color) {
        if ((color >>> 24) == 0 || size <= 0) return;
        new Pen(g, cx, cy, size / 16f, stroke, color).icon(icon);
    }

    /** Карандаш в сетке 16×16: переводит координаты значка в координаты экрана. */
    private record Pen(GuiGraphicsExtractor g, float cx, float cy, float k, float stroke, int c) {
        float x(float v) { return cx + v * k; }
        float y(float v) { return cy + v * k; }

        void line(float x1, float y1, float x2, float y2) { Gfx.line(g, x(x1), y(y1), x(x2), y(y2), stroke * k, c); }

        void path(float... p) {
            float[] q = new float[p.length];
            for (int i = 0; i < p.length; i += 2) { q[i] = x(p[i]); q[i + 1] = y(p[i + 1]); }
            Gfx.polyline(g, stroke * k, c, q);
        }

        void ring(float x, float y, float r) { Gfx.ring(g, x(x), y(y), r * k + stroke * k / 2, stroke * k, c); }
        void disc(float x, float y, float r) { Gfx.circle(g, x(x), y(y), r * k, c); }
        void arc(float x, float y, float r, float start, float sweep) { Gfx.arc(g, x(x), y(y), r * k, stroke * k, start, sweep, c); }
        void box(float x, float y, float w, float h, float r) { Gfx.outline(g, x(x) - stroke * k / 2, y(y) - stroke * k / 2, (w + stroke) * k, (h + stroke) * k, (r + stroke / 2) * k, stroke * k, c); }
        void fill(float x, float y, float w, float h, float r) { Gfx.rect(g, x(x), y(y), w * k, h * k, r * k, c); }
        void tri(float ax, float ay, float bx, float by, float qx, float qy, float round) { Gfx.triangle(g, x(ax), y(ay), x(bx), y(by), x(qx), y(qy), round * k, c); }

        /** Наконечник стрелки в точке (x, y), смотрящий по направлению (dx, dy). */
        void head(float x, float y, float dx, float dy, float len) {
            float l = (float) Math.hypot(dx, dy);
            dx /= l; dy /= l;
            float bx = x - dx * len, by = y - dy * len, nx = -dy * len * 0.85f, ny = dx * len * 0.85f;
            path(bx + nx, by + ny, x, y, bx - nx, by - ny);
        }

        /** Стрелка на конце дуги (центр, радиус, угол в градусах), по часовой (cw) или против. */
        void arcHead(float x, float y, float r, float deg, boolean cw, float len) {
            double a = Math.toRadians(deg);
            float px = x + (float) Math.cos(a) * r, py = y + (float) Math.sin(a) * r;
            float tx = (float) -Math.sin(a), ty = (float) Math.cos(a);
            if (!cw) { tx = -tx; ty = -ty; }
            head(px, py, tx, ty, len);
        }

        /** Четырёхлучевая звезда-искра из четырёх треугольников. */
        void sparkle(float x, float y, float r) {
            float i = r * 0.26f;
            tri(x, y - r, x - i, y, x + i, y, 0.15f);
            tri(x, y + r, x - i, y, x + i, y, 0.15f);
            tri(x - r, y, x, y - i, x, y + i, 0.15f);
            tri(x + r, y, x, y - i, x, y + i, 0.15f);
        }

        void speaker() {
            fill(-7f, -2.6f, 3.4f, 5.2f, 1f);
            tri(-5.2f, 0f, -0.6f, -5.6f, -0.6f, 5.6f, 0.7f);
        }

        void icon(Icon icon) {
            switch (icon) {
                case HOME -> {
                    path(-7f, -0.6f, 0f, -6.8f, 7f, -0.6f);
                    path(-5f, -2.2f, -5f, 6.2f, 5f, 6.2f, 5f, -2.2f);
                    path(-1.6f, 6.2f, -1.6f, 2.2f, 1.6f, 2.2f, 1.6f, 6.2f);
                }
                case SPARKLES -> { sparkle(-1.5f, 1.5f, 6.2f); sparkle(5f, -4.6f, 2.8f); }
                case PARTICLES -> { disc(-4f, 3f, 2.2f); disc(3.2f, 4.6f, 1.4f); disc(3.8f, -2.8f, 2.6f); disc(-3.6f, -4.6f, 1.2f); sparkle(-0.2f, -0.6f, 2f); }
                case NOTE -> {
                    disc(-4.2f, 4.6f, 2.4f);
                    disc(3.8f, 3.2f, 2.4f);
                    line(-2f, 4.6f, -2f, -4.6f);
                    line(6f, 3.2f, 6f, -6f);
                    Gfx.line(g, x(-2f), y(-4.8f), x(6f), y(-6.2f), 2.4f * k, c);
                }
                case GRID -> {
                    box(-6.5f, -6.5f, 5f, 5f, 1.4f); box(1.5f, -6.5f, 5f, 5f, 1.4f);
                    box(-6.5f, 1.5f, 5f, 5f, 1.4f); box(1.5f, 1.5f, 5f, 5f, 1.4f);
                }
                case LAYERS -> {
                    path(0f, -7f, 7f, -3.4f, 0f, 0.2f, -7f, -3.4f, 0f, -7f);
                    path(-7f, 0.2f, 0f, 3.8f, 7f, 0.2f);
                    path(-7f, 3.6f, 0f, 7.2f, 7f, 3.6f);
                }
                case MONITOR -> {
                    box(-7f, -5.6f, 14f, 9.6f, 1.8f);
                    line(0f, 4f, 0f, 6.6f);
                    line(-3.4f, 6.8f, 3.4f, 6.8f);
                }
                case GEAR -> {
                    ring(0f, 0f, 4.4f);
                    ring(0f, 0f, 1.6f);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                        Gfx.line(g, x(cs * 5.6f), y(sn * 5.6f), x(cs * 6.9f), y(sn * 6.9f), 2.6f * k, c);
                    }
                }
                case SEARCH -> { ring(-1.4f, -1.4f, 4.6f); line(2.4f, 2.4f, 6.6f, 6.6f); }
                case HEART -> Gfx.heart(g, cx, cy + 0.2f * k, 15f * k, stroke * k, c);
                case HEART_FILL -> Gfx.heart(g, cx, cy + 0.2f * k, 15f * k, 0, c);
                case PLAY -> tri(-3.6f, -5.4f, 5.8f, 0f, -3.6f, 5.4f, 1.1f);
                case PAUSE -> { fill(-5.2f, -6.2f, 3.6f, 12.4f, 1.2f); fill(1.6f, -6.2f, 3.6f, 12.4f, 1.2f); }
                case NEXT -> { tri(-5.6f, -5f, 2.6f, 0f, -5.6f, 5f, 0.9f); fill(4f, -6f, 2.4f, 12f, 1.1f); }
                case PREV -> { tri(5.6f, -5f, -2.6f, 0f, 5.6f, 5f, 0.9f); fill(-6.4f, -6f, 2.4f, 12f, 1.1f); }
                case SHUFFLE -> {
                    path(-7f, -4.4f, -3.4f, -4.4f, 2.6f, 4.4f, 6.4f, 4.4f);
                    path(-7f, 4.4f, -3.4f, 4.4f, -1.2f, 1.2f);
                    path(1.2f, -1.2f, 2.6f, -4.4f, 6.4f, -4.4f);
                    head(6.8f, -4.4f, 1f, 0f, 2.6f);
                    head(6.8f, 4.4f, 1f, 0f, 2.6f);
                }
                case REPEAT, REPEAT_ONE -> {
                    arc(0f, 0f, 5.6f, 20f, 290f);
                    arcHead(0f, 0f, 5.6f, 310f, true, 2.6f);
                    if (icon == Icon.REPEAT_ONE) { line(0f, -2f, 0f, 2.6f); line(-1.3f, -0.9f, 0f, -2f); }
                }
                case VOLUME -> { speaker(); arc(0f, 0f, 3.4f, -45f, 90f); arc(0f, 0f, 6.4f, -48f, 96f); }
                case VOLUME_LOW -> { speaker(); arc(0f, 0f, 3.4f, -45f, 90f); }
                case VOLUME_MUTE -> { speaker(); line(2.6f, -2.4f, 7f, 2f); line(7f, -2.4f, 2.6f, 2f); }
                case PLUS -> { line(-6f, 0f, 6f, 0f); line(0f, -6f, 0f, 6f); }
                case MINUS -> line(-6f, 0f, 6f, 0f);
                case MORE -> { disc(-5f, 0f, 1.5f); disc(0f, 0f, 1.5f); disc(5f, 0f, 1.5f); }
                case CLOSE -> { line(-5f, -5f, 5f, 5f); line(5f, -5f, -5f, 5f); }
                case SQUARE -> box(-5.5f, -5.5f, 11f, 11f, 2.2f);
                case USER -> { ring(0f, -3.4f, 3f); arc(0f, 8.6f, 6.6f, 200f, 140f); }
                case USERS -> {
                    ring(-2.2f, -3f, 2.7f); arc(-2.2f, 8.4f, 5.8f, 202f, 136f);
                    arc(4.2f, -3.2f, 2.5f, -110f, 220f); arc(4.6f, 7.4f, 4.6f, 235f, 95f);
                }
                case FOLDER -> {
                    box(-7f, -3.4f, 14f, 9.6f, 1.6f);
                    path(-7f, -1.8f, -7f, -5.6f, -2.2f, -5.6f, -0.2f, -3.4f);
                }
                case PENCIL -> {
                    Gfx.capsule(g, x(-3.2f), y(3.2f), x(4.6f), y(-4.6f), 4.4f * k, stroke * k, c);
                    tri(-6.8f, 6.8f, -5.6f, 2.4f, -2.4f, 5.6f, 0.4f);
                }
                case EYE -> {
                    arc(0f, 5f, 8.6f, 215.5f, 109f);
                    arc(0f, -5f, 8.6f, 35.5f, 109f);
                    disc(0f, 0f, 2.4f);
                }
                case LINK -> {
                    Gfx.capsule(g, x(-4.8f), y(4.8f), x(-0.8f), y(0.8f), 5.2f * k, stroke * k, c);
                    Gfx.capsule(g, x(0.8f), y(-0.8f), x(4.8f), y(-4.8f), 5.2f * k, stroke * k, c);
                }
                case ARROW_RIGHT -> { line(-6f, 0f, 6f, 0f); head(6.2f, 0f, 1f, 0f, 4.4f); }
                case ARROW_LEFT -> { line(6f, 0f, -6f, 0f); head(-6.2f, 0f, -1f, 0f, 4.4f); }
                case CHEVRON_DOWN -> path(-5f, -2.4f, 0f, 2.6f, 5f, -2.4f);
                case CHEVRON_RIGHT -> path(-2.4f, -5f, 2.6f, 0f, -2.4f, 5f);
                case CHEVRON_LEFT -> path(2.4f, -5f, -2.6f, 0f, 2.4f, 5f);
                case CHECK -> path(-5.6f, 0.4f, -1.8f, 4.2f, 5.6f, -4f);
                case RESET -> { arc(0f, 0f, 5.6f, 230f, 290f); arcHead(0f, 0f, 5.6f, 230f, false, 2.6f); }
                case SUN -> {
                    ring(0f, 0f, 2.8f);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                        line(cs * 5.4f, sn * 5.4f, cs * 7f, sn * 7f);
                    }
                }
                case CLOUD -> {
                    // солнце выглядывает из-за облака справа сверху
                    ring(2.6f, -3f, 2.3f);
                    for (int i = 0; i < 4; i++) {
                        double a = Math.toRadians(-135 + i * 45);
                        float cs = (float) Math.cos(a), sn = (float) Math.sin(a);
                        line(2.6f + cs * 4.4f, -3f + sn * 4.4f, 2.6f + cs * 5.8f, -3f + sn * 5.8f);
                    }
                    disc(-3.2f, 2.2f, 3.2f);
                    disc(1f, 1.2f, 3.6f);
                    disc(4.2f, 3.6f, 2.2f);
                    fill(-6.4f, 2.6f, 12.8f, 3.2f, 1.6f);
                }
                case CROWN -> {
                    path(-6.6f, 4f, -6.6f, -3.4f, -3.2f, 0f, 0f, -5.8f, 3.2f, 0f, 6.6f, -3.4f, 6.6f, 4f, -6.6f, 4f);
                    line(-6.2f, 6.6f, 6.2f, 6.6f);
                    disc(-6.6f, -4.2f, 1.3f); disc(0f, -6.6f, 1.3f); disc(6.6f, -4.2f, 1.3f);
                }
                case CHART -> {
                    path(-7f, -6.6f, -7f, 6.6f, 7f, 6.6f);
                    path(-4.4f, 3f, -1.2f, -0.6f, 1.4f, 1.6f, 6.2f, -4.6f);
                    disc(6.2f, -4.6f, 1.3f);
                }
                case DROP -> { disc(0f, 2.2f, 4.8f); tri(0f, -7f, -4.3f, 0.6f, 4.3f, 0.6f, 0.4f); }
                case TRASH -> {
                    line(-6.4f, -4.4f, 6.4f, -4.4f);
                    path(-2.2f, -4.4f, -2.2f, -6.6f, 2.2f, -6.6f, 2.2f, -4.4f);
                    path(-4.8f, -4.4f, -4f, 6.6f, 4f, 6.6f, 4.8f, -4.4f);
                }
                case DOWNLOAD -> {
                    line(0f, -6.4f, 0f, 2.6f);
                    path(-3.6f, -1f, 0f, 2.6f, 3.6f, -1f);
                    path(-6.4f, 3f, -6.4f, 6.4f, 6.4f, 6.4f, 6.4f, 3f);
                }
                case KEY -> {
                    box(-7f, -4.4f, 14f, 8.8f, 2f);
                    disc(-3.6f, -1.2f, 0.9f); disc(0f, -1.2f, 0.9f); disc(3.6f, -1.2f, 0.9f);
                    line(-3f, 2f, 3f, 2f);
                }
                case RADIO -> {
                    // приёмник: корпус, динамик, шкала и антенна
                    box(-7f, -2.6f, 14f, 9.4f, 2f);
                    ring(-2.6f, 2.1f, 2.2f);
                    line(2.4f, 0.6f, 4.8f, 0.6f);
                    line(2.4f, 3.6f, 4.8f, 3.6f);
                    line(-4.4f, -2.8f, 4.6f, -7.2f);
                }
            }
        }
    }
}
