package milk.oculusvisuals.menu;

import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.ui.Icons;
import milk.oculusvisuals.core.ui.Icons.Icon;
import milk.oculusvisuals.core.ui.Spring;
import milk.oculusvisuals.core.ui.TextEdit;
import milk.oculusvisuals.core.util.Anim;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import milk.oculusvisuals.core.util.Keys;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/**
 * Контролы меню в стиле Liquid Glass: стеклянные кнопки с подсветкой кромки и лёгким «вдавливанием» при нажатии,
 * переключатели и слайдеры на пружинах, сегментированный выбор, выпадающий список (popover), поле ввода с курсором,
 * полоса прокрутки, которую можно тянуть. Все размеры — в дизайнерских единицах меню, клики — через Hit меню.
 */
final class Widgets {
    private final OculusMenuScreen screen;
    private final Map<Object, Spring> springs = new HashMap<>();
    private final Map<Object, float[]> fieldShift = new HashMap<>();

    Widgets(OculusMenuScreen screen) { this.screen = screen; }

    // ================================================================================================ состояние
    /** Пружина по ключу (настройка, модуль или строковый id); создаётся при первом обращении. */
    Spring spring(Object key, float initial, int kind) {
        return springs.computeIfAbsent(key, k -> switch (kind) {
            case 1 -> Spring.bouncy(initial);
            case 2 -> Spring.soft(initial);
            default -> Spring.snappy(initial);
        });
    }

    /** Наведение 0..1 с мягкой пружиной. */
    float hover(Object id, float x, float y, float w, float h) {
        Spring s = spring(new Key("h", id), 0f, 0);
        s.to(screen.hover(x, y, w, h) ? 1f : 0f);
        return Anim.clamp01(s.get());
    }

    /** Нажатие 0..1: кнопка мыши зажата, нажатие началось на элементе и курсор всё ещё на нём. */
    float press(Object id, float x, float y, float w, float h) {
        Spring s = spring(new Key("p", id), 0f, 0);
        s.to(screen.pressedIn(x, y, w, h) && screen.hover(x, y, w, h) ? 1f : 0f);
        return Anim.clamp01(s.get());
    }

    private record Key(String kind, Object id) {}

    /** Уменьшить всё, что рисуется до pop, вокруг центра элемента — эффект нажатия. */
    void pushPress(GuiGraphicsExtractor g, float x, float y, float w, float h, float p) {
        float s = 1f - 0.05f * p, cx = x + w / 2, cy = y + h / 2;
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(s, s);
        g.pose().translate(-cx, -cy);
    }

    void pop(GuiGraphicsExtractor g) { g.pose().popMatrix(); }

    // ================================================================================================ стекло
    /**
     * Стеклянная подложка кнопки: заливка с вертикальным градиентом, блик по верхней половине, светлая кромка,
     * которая разгорается при наведении и нажатии, и тень, которая «прижимается» при нажатии.
     */
    void glass(GuiGraphicsExtractor g, Theme t, float x, float y, float w, float h, float r, float hv, float pr, float active) {
        if (t.glass()) {
            Gfx.shadow(g, x, y + 2 - pr, w, h, r, 7 - 3 * pr, ColorUtil.withAlpha(0xFF000000, Math.round(46 + 30 * active - 20 * pr)));
            int top = Math.round(20 + 16 * hv + 26 * active + 8 * pr), bottom = Math.round(9 + 10 * hv + 16 * active + 14 * pr);
            Gfx.gradient(g, x, y, w, h, r, ColorUtil.withAlpha(0xFFFFFFFF, top), ColorUtil.withAlpha(0xFFFFFFFF, top),
                    ColorUtil.withAlpha(0xFFFFFFFF, bottom), ColorUtil.withAlpha(0xFFFFFFFF, bottom));
            // блик: светлая полоса сверху, гаснущая к середине
            Gfx.shape(g, x + 1, y + 1, w - 2, h * 0.5f, r - 1, r - 1, 2, 2,
                    ColorUtil.withAlpha(0xFFFFFFFF, Math.round(26 + 18 * hv)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(18 + 14 * hv)), 0, 0, 0, 0);
            if (pr > 0.01f) Gfx.rect(g, x, y, w, h, r, ColorUtil.withAlpha(0xFF000000, Math.round(34 * pr)));
            Gfx.outline(g, x, y, w, h, r, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(34 + 46 * hv + 40 * active + 50 * pr)));
        } else {
            int fill = ColorUtil.lerp(ColorUtil.lerp(t.panel, t.panelAlt, hv), ColorUtil.withAlpha(t.accent, 0x50), active * 0.6f);
            if (pr > 0.01f) fill = ColorUtil.darker(fill, 1f - 0.12f * pr);
            Gfx.rect(g, x, y, w, h, r, fill);
            Gfx.outline(g, x, y, w, h, r, 1f, ColorUtil.lerp(t.border, ColorUtil.withAlpha(t.accent, 0xA0), Math.max(hv * 0.4f, active)));
        }
    }

    /** Основная (залитая акцентом) кнопка с глянцем сверху. */
    void primary(GuiGraphicsExtractor g, Theme t, float x, float y, float w, float h, float r, float hv, float pr) {
        int base = ColorUtil.lerp(t.accent, ColorUtil.brighter(t.accent, 0.12f), hv);
        if (pr > 0.01f) base = ColorUtil.darker(base, 1f - 0.12f * pr);
        Gfx.shadow(g, x, y + 2 - pr, w, h, r, 8 - 3 * pr, ColorUtil.withAlpha(t.glass() ? 0xFF000000 : t.accent, Math.round(70 - 30 * pr)));
        Gfx.gradient(g, x, y, w, h, r, ColorUtil.lerp(base, 0xFFFFFFFF, 0.14f), ColorUtil.lerp(base, 0xFFFFFFFF, 0.08f), base, base);
        Gfx.shape(g, x + 1, y + 1, w - 2, h * 0.48f, r - 1, r - 1, 2, 2, 0x40FFFFFF, 0x30FFFFFF, 0, 0, 0, 0);
        Gfx.outline(g, x, y, w, h, r, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(60 + 60 * hv)));
    }

    enum Kind { GLASS, PRIMARY, DANGER }

    /** Ширина кнопки с подписью и (необязательным) значком. */
    float buttonWidth(String label, Icon icon) {
        return Render2D.widthF(label) * screen.SMALL + (icon != null ? 22 : 0) + 26;
    }

    /** Кнопка с подписью и значком слева. */
    void button(GuiGraphicsExtractor g, Theme t, Object id, String label, Icon icon, float x, float y, float w, float h, Kind kind, Runnable action) {
        float hv = hover(id, x, y, w, h), pr = press(id, x, y, w, h);
        pushPress(g, x, y, w, h, pr);
        int fg;
        if (kind == Kind.PRIMARY) { primary(g, t, x, y, w, h, h / 2f, hv, pr); fg = t.onAccent(); }
        else if (kind == Kind.DANGER && hv > 0.01f) {
            glass(g, t, x, y, w, h, h / 2f, 0, pr, 0);
            Gfx.rect(g, x, y, w, h, h / 2f, ColorUtil.withAlpha(t.danger, Math.round(200 * hv)));
            fg = ColorUtil.lerp(t.text, 0xFFFFFFFF, hv);
        } else { glass(g, t, x, y, w, h, h / 2f, hv, pr, 0); fg = kind == Kind.DANGER ? ColorUtil.lerp(t.text, t.danger, 0.35f) : t.text; }
        float tw = Render2D.widthF(label) * screen.SMALL, cw = tw + (icon != null ? 18 : 0), sx = x + (w - cw) / 2;
        if (icon != null) { Icons.draw(g, icon, sx + 6, y + h / 2f, 13, fg); sx += 18; }
        Render2D.textCrisp(g, label, sx, y + h / 2f - 4.5f * screen.SMALL, screen.SMALL, fg, false);
        pop(g);
        screen.hits.add(new OculusMenuScreen.Hit(Math.round(x), Math.round(y), Math.round(w), Math.round(h), b -> action.run(), null, null, null));
    }

    /**
     * Круглая / таблеточная кнопка-значок. solid — подложка видна всегда (иначе только при наведении);
     * active — включённое состояние (подсвеченный значок и точка под ним).
     */
    void iconButton(GuiGraphicsExtractor g, Theme t, Object id, Icon icon, float x, float y, float w, float h, boolean solid, boolean active, Runnable action) {
        float hv = hover(id, x, y, w, h), pr = press(id, x, y, w, h);
        float act = Anim.clamp01(spring(new Key("a", id), active ? 1 : 0, 0).to(active ? 1 : 0).get());
        pushPress(g, x, y, w, h, pr);
        if (solid || hv > 0.01f || pr > 0.01f) {
            float vis = solid ? 1f : Math.max(hv, pr);
            Gfx.pushAlpha(vis);
            glass(g, t, x, y, w, h, Math.min(w, h) / 2f, hv, pr, 0);
            Gfx.popAlpha();
        }
        int base = ColorUtil.withAlpha(t.text, 215);
        int col = ColorUtil.lerp(ColorUtil.lerp(base, 0xFFFFFFFF, hv), t.glass() ? 0xFFFFFFFF : t.accent, act);
        Icons.draw(g, icon, x + w / 2f, y + h / 2f - act * 1.5f, Math.min(w, h) * 0.56f, col);
        if (act > 0.01f) Gfx.circle(g, x + w / 2f, y + h - 3.2f, 1.6f, ColorUtil.withAlpha(col, Math.round(255 * act)));
        pop(g);
        screen.hits.add(new OculusMenuScreen.Hit(Math.round(x), Math.round(y), Math.round(w), Math.round(h), b -> action.run(), null, null, null));
    }

    // ================================================================================================ переключатель
    /**
     * Переключатель iOS: ручка едет на пружине (с лёгким перелётом), вытягивается в движении и при нажатии,
     * дорожка перетекает в акцент. key — объект настройки/модуля, hit — прямоугольник клика (для эффекта нажатия).
     */
    void toggle(GuiGraphicsExtractor g, Theme t, Object key, float x, float y, float w, float h, boolean on, float hx, float hy, float hw, float hh) {
        Spring s = spring(new Key("sw", key), on ? 1 : 0, 1).to(on ? 1 : 0);
        float p = s.get(), pc = Anim.clamp01(p);
        float pr = press(new Key("swp", key), hx, hy, hw, hh), hv = hover(new Key("swh", key), hx, hy, hw, hh);
        int track = t.glass() ? ColorUtil.lerp(ColorUtil.withAlpha(0xFFFFFFFF, Math.round(0x22 + 0x12 * hv)), ColorUtil.withAlpha(t.accent, 0xC8), pc)
                : ColorUtil.lerp(ColorUtil.withAlpha(t.textMuted, 70), t.accent, pc);
        float r = h / 2f;
        Gfx.rect(g, x, y, w, h, r, track);
        // внутренняя тень сверху — дорожка «утоплена»
        Gfx.shape(g, x, y, w, h * 0.55f, r, r, 2, 2, 0x22000000, 0x22000000, 0, 0, 0, 0);
        Gfx.outline(g, x, y, w, h, r, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(28 + 40 * pc + 30 * hv)));
        float kr = r - 3, stretch = Math.min(kr * 0.8f, Math.abs(s.velocity()) * 1.4f) + kr * 0.5f * pr;
        float travel = w - 6 - kr * 2;
        float kx = x + 3 + travel * p, kw = kr * 2 + stretch;
        // при вытягивании ручка растёт в сторону движения: у правого края — влево
        float left = kx - stretch * pc, ky = y + 3;
        int knob = t.glass() || t.onAccent() == 0xFFFFFFFF ? 0xFFFFFFFF : ColorUtil.lerp(0xFFFFFFFF, 0xFF1C1C1E, pc);
        knob(g, left, ky, kw, kr * 2, knob);
    }

    /** Стеклянная ручка: тень, градиент, блик сверху, тонкая кромка. */
    void knob(GuiGraphicsExtractor g, float x, float y, float w, float h, int color) {
        float r = h / 2f;
        Gfx.shadow(g, x, y + 1.5f, w, h, r, 4, 0x55000000);
        Gfx.gradient(g, x, y, w, h, r, color, color, ColorUtil.lerp(color, 0xFFCFCFD6, 0.55f), ColorUtil.lerp(color, 0xFFDADAE0, 0.4f));
        Gfx.shape(g, x + w * 0.18f, y + 1.2f, w * 0.64f, h * 0.42f, r * 0.6f, r * 0.6f, r * 0.6f, r * 0.6f,
                0x90FFFFFF, 0x90FFFFFF, 0x10FFFFFF, 0x10FFFFFF, 0, 0);
        Gfx.outline(g, x, y, w, h, r, 0.8f, 0x30000000);
    }

    // ================================================================================================ слайдер
    /**
     * Слайдер: дорожка с градиентной заливкой до ручки, засечки шагов (если их немного), стеклянная ручка, которая
     * растёт при наведении, и пузырь со значением над ручкой, пока её тянут. Положение заливки догоняет значение
     * на пружине. Клики и перетаскивание добавляет вызывающий (тот же прямоугольник hx..hh).
     */
    void slider(GuiGraphicsExtractor g, Theme t, Object key, float x, float y, float w, float frac, int steps, String bubble,
                float hx, float hy, float hw, float hh) {
        slider(g, t, key, x, y, w, frac, steps, bubble, hx, hy, hw, hh, 6, 18);
    }

    /** То же с размерами: track — толщина дорожки, knobSize — высота ручки (для компактных строк). */
    void slider(GuiGraphicsExtractor g, Theme t, Object key, float x, float y, float w, float frac, int steps, String bubble,
                float hx, float hy, float hw, float hh, float track, float knobSize) {
        float f = Anim.clamp01(spring(new Key("sl", key), frac, 0).to(frac).get());
        boolean drag = screen.pressedIn(hx, hy, hw, hh);
        float hv = Math.max(hover(new Key("slh", key), hx, hy, hw, hh), drag ? 1 : 0);
        float dr = Anim.clamp01(spring(new Key("sld", key), 0, 1).to(drag ? 1 : 0).get());
        float th = track + hv * track / 6f, ty = y - th / 2;
        int back = t.glass() ? ColorUtil.withAlpha(0xFFFFFFFF, 34) : ColorUtil.withAlpha(t.textMuted, 60);
        Gfx.rect(g, x, ty, w, th, th / 2, back);
        Gfx.shape(g, x, ty, w, th * 0.5f, th / 2, th / 2, 0, 0, 0x26000000, 0x26000000, 0, 0, 0, 0);
        float fw = Math.max(th, w * f);
        int a = t.accent, b = ColorUtil.lerp(t.accent, 0xFFFFFFFF, t.glass() ? 0 : 0.25f);
        Gfx.gradient(g, x, ty, fw, th, th / 2, ColorUtil.withAlpha(a, t.glass() ? 0x90 : 0xC0), b, b, ColorUtil.withAlpha(a, t.glass() ? 0x90 : 0xC0));
        if (steps > 1 && steps <= 20) {
            for (int i = 1; i < steps; i++) {
                float sx = x + w * i / steps;
                Gfx.circle(g, sx, y, 1.1f, ColorUtil.withAlpha(sx < x + fw ? 0xFF000000 : 0xFFFFFFFF, sx < x + fw ? 60 : 70));
            }
        }
        float kh = knobSize + 2 * hv, kw = kh + knobSize * 0.45f * dr, kx = x + w * f - kw / 2;
        knob(g, kx, y - kh / 2, kw, kh, 0xFFFFFFFF);
        if (bubble != null && dr > 0.02f) {
            float bw = Render2D.widthF(bubble) * screen.SMALL + 16, bh = 20, bx = x + w * f - bw / 2, by = y - kh / 2 - 8 - bh + (1 - dr) * 6;
            Gfx.pushAlpha(dr);
            Gfx.shadow(g, bx, by + 2, bw, bh, bh / 2, 6, 0x50000000);
            Gfx.rect(g, bx, by, bw, bh, bh / 2, 0xF0F4F4F7);
            Gfx.triangle(g, bx + bw / 2 - 4, by + bh - 0.5f, bx + bw / 2 + 4, by + bh - 0.5f, bx + bw / 2, by + bh + 4, 0.5f, 0xF0F4F4F7);
            Render2D.textCrisp(g, bubble, bx + 8, by + bh / 2 - 4.5f * screen.SMALL, screen.SMALL, 0xFF141418, false);
            Gfx.popAlpha();
        }
    }

    // ================================================================================================ сегменты
    /** Сегментированный выбор: стеклянная таблетка, выбранный сегмент подсвечен «бегунком», который едет на пружине. */
    void segmented(GuiGraphicsExtractor g, Theme t, Object key, float x, float y, float w, float h, List<String> options, int sel, IntConsumer pick) {
        int n = options.size();
        if (n == 0) return;
        float r = h / 2f, sw = (w - 4) / n;
        Gfx.rect(g, x, y, w, h, r, t.glass() ? 0x1AFFFFFF : t.panel);
        Gfx.shape(g, x, y, w, h * 0.5f, r, r, 2, 2, 0x1A000000, 0x1A000000, 0, 0, 0, 0);
        Gfx.outline(g, x, y, w, h, r, 1f, t.glass() ? 0x26FFFFFF : t.border);
        float pos = spring(new Key("seg", key), Math.max(0, sel), 1).to(Math.max(0, sel)).get();
        float tx = x + 2 + sw * pos;
        if (sel >= 0) {
            if (t.glass()) glass(g, t, tx, y + 2, sw, h - 4, r - 2, 0.4f, 0, 1f);
            else { Gfx.rect(g, tx, y + 2, sw, h - 4, r - 2, t.accent); }
        }
        for (int i = 0; i < n; i++) {
            float sx = x + 2 + sw * i;
            float hv = hover(new Key("segh" + i, key), sx, y, sw, h);
            float near = Anim.clamp01(1 - Math.abs(pos - i));
            int base = ColorUtil.lerp(t.textMuted, t.text, hv);
            int col = ColorUtil.lerp(base, t.glass() ? 0xFFFFFFFF : t.onAccent(), near);
            String o = Render2D.trim(options.get(i), (int) ((sw - 10) / screen.SMALL));
            Render2D.textCrisp(g, o, sx + sw / 2 - Render2D.widthF(o) * screen.SMALL / 2, y + h / 2 - 4.5f * screen.SMALL, screen.SMALL, col, false);
            final int k = i;
            screen.hits.add(new OculusMenuScreen.Hit(Math.round(sx), Math.round(y), Math.round(sw), Math.round(h), b -> pick.accept(k), null, null, null));
        }
    }

    /** Поместится ли сегментированный выбор: не больше 4 вариантов и каждый влезает в свою долю ширины. */
    boolean segmentsFit(List<String> options, float w) {
        if (options.size() < 2 || options.size() > 4) return false;
        float sw = (w - 4) / options.size();
        for (String o : options) if (Render2D.widthF(o) * screen.SMALL > sw - 14) return false;
        return true;
    }

    // ================================================================================================ выпадающий список
    private Object popKey;
    private List<String> popOptions;
    private String popCurrent;
    private Consumer<String> popPick;
    private float popX, popY, popW, popAnchorY, popAnchorH;
    private final Spring popAppear = Spring.bouncy(0);
    private final Anim popScroll = new Anim(0f, 18f);
    private boolean popOpen;

    boolean popoverOpen() { return popOpen; }

    void closePopover() { popOpen = false; popAppear.to(0); }

    /** Кнопка выпадающего списка: значение + шеврон, который переворачивается, пока список открыт. */
    void dropdown(GuiGraphicsExtractor g, Theme t, Object key, float x, float y, float w, float h, String value, List<String> options, Consumer<String> pick) {
        boolean open = popOpen && key.equals(popKey);
        float hv = hover(new Key("dd", key), x, y, w, h), pr = press(new Key("dd", key), x, y, w, h);
        pushPress(g, x, y, w, h, pr);
        glass(g, t, x, y, w, h, Math.min(12, h / 2f), hv, pr, open ? 0.6f : 0);
        String shown = Render2D.trim(value, (int) ((w - 40) / screen.SMALL));
        Render2D.textCrisp(g, shown, x + 12, y + h / 2 - 4.5f * screen.SMALL, screen.SMALL, t.text, false);
        float rot = spring(new Key("ddr", key), 0, 1).to(open ? 1 : 0).get();
        float cx = x + w - 16, cy = y + h / 2;
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().rotate((float) Math.PI * rot);
        Icons.draw(g, Icon.CHEVRON_DOWN, 0, 0, 11, 1.9f, ColorUtil.lerp(t.textMuted, t.text, Math.max(hv, rot)));
        g.pose().popMatrix();
        pop(g);
        screen.hits.add(new OculusMenuScreen.Hit(Math.round(x), Math.round(y), Math.round(w), Math.round(h), b -> {
            if (open) { closePopover(); return; }
            popKey = key; popOptions = options; popCurrent = value; popPick = pick;
            popX = x; popW = Math.max(w, 160); popAnchorY = y; popAnchorH = h;
            int idx = Math.max(0, options.indexOf(value));
            float listH = Math.min(options.size(), MAX_ROWS) * ROW_H;
            popScroll.snap(Math.max(0, Math.min(idx * ROW_H - listH / 2 + ROW_H / 2, options.size() * ROW_H - listH)));
            popOpen = true;
            popAppear.snap(0);
            popAppear.to(1);
        }, null, null, null));
    }

    private static final float ROW_H = 28;
    private static final int MAX_ROWS = 8;

    /** Рисуется последним в кадре — поверх всего, его клики имеют приоритет; клик мимо закрывает. */
    void drawPopover(GuiGraphicsExtractor g, Theme t) {
        float a = popAppear.get();
        if (!popOpen && a < 0.01f) return;
        float ac = Anim.clamp01(a);
        int n = popOptions.size();
        float listH = Math.min(n, MAX_ROWS) * ROW_H, h = listH + 10, w = popW;
        float x = Math.min(popX, OculusMenuScreen.DESIGN_W - 12 - w);
        boolean up = popAnchorY + popAnchorH + 6 + h > OculusMenuScreen.DESIGN_H - 10;
        float y = up ? popAnchorY - 6 - h : popAnchorY + popAnchorH + 6;
        popY = y;
        if (popOpen) {
            screen.hits.add(new OculusMenuScreen.Hit(-2000, -2000, 6000, 6000, b -> closePopover(), null, d -> {}, null));
            screen.hits.add(new OculusMenuScreen.Hit(Math.round(x), Math.round(y), Math.round(w), Math.round(h), b -> {}, null,
                    d -> popScroll.to(Math.max(0, Math.min(n * ROW_H - listH, popScroll.target() - d.floatValue() * ROW_H))), null));
        }
        // появление: пружинный масштаб от края, к которому привязан список
        float s = 0.9f + 0.1f * a, ox = x + w / 2, oy = up ? y + h : y;
        g.pose().pushMatrix();
        g.pose().translate(ox, oy);
        g.pose().scale(s, s);
        g.pose().translate(-ox, -oy);
        Gfx.pushAlpha(ac);
        Gfx.shadow(g, x, y + 6, w, h, 14, 18, 0x80000000);
        Gfx.gradient(g, x, y, w, h, 14, t.glass() ? 0xF2303036 : t.panelAlt | 0xFF000000, t.glass() ? 0xF22A2A30 : t.panelAlt | 0xFF000000,
                t.glass() ? 0xF21E1E23 : t.panel | 0xFF000000, t.glass() ? 0xF2222227 : t.panel | 0xFF000000);
        Gfx.shape(g, x + 1, y + 1, w - 2, 26, 13, 13, 2, 2, 0x18FFFFFF, 0x18FFFFFF, 0, 0, 0, 0);
        Gfx.outline(g, x, y, w, h, 14, 1f, t.glass() ? 0x40FFFFFF : t.border);
        float sc = popScroll.get();
        Gfx.pushClip(g, x, y + 5, w, listH, 10, n > MAX_ROWS ? 10 : 0, n > MAX_ROWS ? 10 : 0);
        for (int i = 0; i < n; i++) {
            float iy = y + 5 + i * ROW_H - sc;
            if (iy + ROW_H < y || iy > y + h) continue;
            String o = popOptions.get(i);
            boolean cur = o.equals(popCurrent);
            boolean inside = screen.mouseY >= y + 5 && screen.mouseY < y + 5 + listH;
            float hv = inside ? hover(new Key("pop" + i, popKey), x + 5, iy, w - 10, ROW_H) : 0;
            if (hv > 0.01f || cur) Gfx.rect(g, x + 5, iy + 1, w - 10, ROW_H - 2, 9,
                    ColorUtil.withAlpha(t.glass() ? 0xFFFFFFFF : t.accent, Math.round(cur ? 26 + 14 * hv : 30 * hv)));
            int col = cur ? t.text : ColorUtil.lerp(t.textMuted, t.text, Math.max(hv, 0.5f));
            Render2D.textCrisp(g, Render2D.trim(o, (int) ((w - 50) / screen.SMALL)), x + 16, iy + ROW_H / 2 - 4.5f * screen.SMALL, screen.SMALL, col, false);
            if (cur) Icons.draw(g, Icon.CHECK, x + w - 22, iy + ROW_H / 2, 12, 2f, t.glass() ? 0xFFFFFFFF : t.accent);
            if (popOpen && inside && iy + ROW_H > y + 5 && iy < y + 5 + listH) {
                final String opt = o;
                screen.hits.add(new OculusMenuScreen.Hit(Math.round(x + 5), Math.round(iy), Math.round(w - 10), Math.round(ROW_H), b -> {
                    popPick.accept(opt);
                    popCurrent = opt;
                    closePopover();
                }, null, null, null));
            }
        }
        Gfx.popClip();
        Gfx.popAlpha();
        g.pose().popMatrix();
    }

    // ================================================================================================ прокрутка
    /** Полоса прокрутки: тонкая таблетка, на наведении шире; тянется мышью (set получает новую прокрутку). */
    void scrollbar(GuiGraphicsExtractor g, Theme t, Object key, float x, float top, float h, float scroll, float max, DoubleConsumer set) {
        if (max <= 0) return;
        float view = h / (h + max), bh = Math.max(28, h * view), by = top + (h - bh) * (scroll / max);
        boolean drag = screen.pressedIn(x - 6, top, 14, h);
        float hv = Math.max(hover(new Key("sb", key), x - 6, top, 14, h), drag ? 1 : 0);
        float w = 3 + 2.5f * hv, cx = x + 1.5f;
        if (hv > 0.01f) Gfx.rect(g, cx - w / 2, top, w, h, w / 2, ColorUtil.withAlpha(t.text, Math.round(14 * hv)));
        Gfx.rect(g, cx - w / 2, by, w, bh, w / 2, ColorUtil.withAlpha(t.text, Math.round(90 + 80 * hv)));
        float grab = bh;
        screen.hits.add(new OculusMenuScreen.Hit(Math.round(x - 6), Math.round(top), 14, Math.round(h), null,
                p -> set.accept(Math.max(0, Math.min(max, (p[1] - top - grab / 2) / Math.max(1, h - grab) * max))), null, null));
    }

    // ================================================================================================ поле ввода
    /**
     * Стеклянное поле ввода: значок слева, текст с горизонтальной прокруткой (курсор всегда виден), плавно мигающий
     * курсор, свечение кромки в фокусе и кнопка очистки. Клик ставит курсор в место клика.
     */
    void field(GuiGraphicsExtractor g, Theme t, TextEdit e, boolean focused, float x, float y, float w, float h, String placeholder, Icon icon,
               Runnable focus, Runnable cleared) {
        float hv = hover(new Key("f", e), x, y, w, h);
        float fo = Anim.clamp01(spring(new Key("ff", e), 0, 0).to(focused ? 1 : 0).get());
        float r = h / 2f;
        if (fo > 0.01f) Gfx.shadow(g, x, y, w, h, r, 8, ColorUtil.withAlpha(t.glass() ? 0xFFFFFFFF : t.accent, Math.round(26 * fo)));
        Gfx.rect(g, x, y, w, h, r, t.glass() ? ColorUtil.withAlpha(0xFFFFFFFF, Math.round(16 + 6 * hv + 12 * fo)) : ColorUtil.lerp(t.panel, t.panelAlt, hv));
        Gfx.shape(g, x, y, w, h * 0.5f, r, r, 2, 2, 0x1C000000, 0x1C000000, 0, 0, 0, 0);
        Gfx.outline(g, x, y, w, h, r, 1f, t.glass() ? ColorUtil.withAlpha(0xFFFFFFFF, Math.round(36 + 20 * hv + 80 * fo))
                : ColorUtil.lerp(t.border, t.accent, fo));
        float tx = x + (icon != null ? 34 : 14);
        if (icon != null) Icons.draw(g, icon, x + 18, y + h / 2f, 13, ColorUtil.lerp(t.textMuted, t.text, fo));
        boolean clear = !e.isEmpty() && cleared != null;
        float right = x + w - (clear ? h : 12);
        float room = right - tx, sc = screen.SMALL;
        float[] shift = fieldShift.computeIfAbsent(e, k -> new float[1]);
        String s = e.text();
        float caretX = Render2D.widthF(s.substring(0, e.cursor())) * sc;
        if (caretX - shift[0] > room - 2) shift[0] = caretX - room + 2;
        if (caretX - shift[0] < 0) shift[0] = caretX;
        float total = Render2D.widthF(s) * sc;
        shift[0] = Math.max(0, Math.min(shift[0], Math.max(0, total - room + 2)));
        Gfx.pushClip(g, tx - 1, y, room + 2, h, 0, 0, 0);
        float ty = y + h / 2f - 4.5f * sc;
        if (s.isEmpty() && !focused) Render2D.textCrisp(g, Render2D.trim(placeholder, (int) (room / sc)), tx, ty, sc, t.textMuted, false);
        else Render2D.textCrisp(g, s, tx - shift[0], ty, sc, t.text, false);
        if (focused) {
            float ca = e.caretAlpha();
            Gfx.rect(g, tx - shift[0] + caretX - 0.6f, y + h / 2f - 6.5f, 1.4f, 13, 0.7f, ColorUtil.withAlpha(t.glass() ? 0xFFFFFFFF : t.accent, Math.round(255 * ca)));
        }
        Gfx.popClip();
        float sh = shift[0];
        screen.hits.add(new OculusMenuScreen.Hit(Math.round(x), Math.round(y), Math.round(w - (clear ? h : 0)), Math.round(h), b -> {
            focus.run();
            e.setCursor(indexAt(e.text(), (float) (screen.mouseX - tx + sh) / sc));
        }, null, null, null));
        if (clear) {
            float cs = h - 10, cx = x + w - h + 5, cy = y + 5;
            iconButton(g, t, new Key("fc", e), Icon.CLOSE, cx, cy, cs, cs, false, false, () -> { e.clear(); cleared.run(); });
        }
    }

    /** Индекс символа, ближайшего к точке px (единицы шрифта при масштабе 1). */
    static int indexAt(String s, float px) {
        if (px <= 0) return 0;
        float prev = 0;
        for (int i = 1; i <= s.length(); i++) {
            float w = Render2D.widthF(s.substring(0, i));
            if (w >= px) return px - prev < w - px ? i - 1 : i;
            prev = w;
        }
        return s.length();
    }

    /** Общие клавиши редактирования строки. true — клавиша обработана. */
    static boolean editKey(TextEdit e, KeyEvent ev) {
        boolean word = (ev.modifiers() & (Keys.MOD_CONTROL | Keys.MOD_ALT)) != 0;
        boolean cmd = (ev.modifiers() & (Keys.MOD_CONTROL | Keys.MOD_SUPER)) != 0;
        switch (ev.key()) {
            case Keys.BACKSPACE -> e.backspace(word);
            case Keys.DELETE -> e.delete(word);
            case Keys.LEFT -> e.left(word);
            case Keys.RIGHT -> e.right(word);
            case Keys.HOME -> e.home();
            case Keys.END -> e.end();
            case Keys.V -> {
                if (!cmd) return false;
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
                if (clip != null) e.insert(clip.trim());
            }
            default -> { return false; }
        }
        return true;
    }

    // ================================================================================================ мелочи
    /** Разделитель, гаснущий к краям. */
    void divider(GuiGraphicsExtractor g, Theme t, float x, float y, float w) {
        int c = t.glass() ? 0x22FFFFFF : t.border, z = c & 0xFFFFFF;
        float e = Math.min(40, w / 4);
        Gfx.gradient(g, x, y, e, 1, 0, z, c, c, z);
        Gfx.rect(g, x + e, y, w - 2 * e, 1, 0, c);
        Gfx.gradient(g, x + w - e, y, e, 1, 0, c, z, z, c);
    }

    /** Заголовок блока со значком. */
    void heading(GuiGraphicsExtractor g, Theme t, Icon icon, String label, float x, float y) {
        Icons.draw(g, icon, x + 7, y + 4.5f * screen.TXT, 14, t.textMuted);
        Render2D.textCrisp(g, label, x + 22, y, screen.TXT, t.text, false);
    }

    /** Маленькая кнопка «сбросить к значению по умолчанию» (появляется плавно). */
    void resetButton(GuiGraphicsExtractor g, Theme t, Object key, float x, float y, boolean visible, Runnable action) {
        float v = Anim.clamp01(spring(new Key("rs", key), visible ? 1 : 0, 0).to(visible ? 1 : 0).get());
        if (v < 0.01f) return;
        Gfx.pushAlpha(v);
        iconButton(g, t, new Key("rsb", key), Icon.RESET, x, y, 20, 20, false, false, action);
        Gfx.popAlpha();
        if (!visible) screen.hits.removeLast();
    }
}
