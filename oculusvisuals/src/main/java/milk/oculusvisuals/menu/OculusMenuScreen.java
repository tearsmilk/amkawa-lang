package milk.oculusvisuals.menu;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.config.ConfigManager;
import milk.oculusvisuals.core.hud.HudEditorScreen;
import milk.oculusvisuals.core.hud.HudModule;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.setting.*;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.theme.ThemeManager;
import milk.oculusvisuals.core.util.Anim;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Friends;
import milk.oculusvisuals.modules.client.ThemeModule;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Главное меню. Рисуется в «дизайнерских» единицах 966×699 (в 3 раза больше классических 322×233)
 * и масштабируется под экран (не меньше 1.5× от классического размера).
 */
public class OculusMenuScreen extends Screen {
    public static final int DESIGN_W = 1120, DESIGN_H = 660;
    private static final int SIDEBAR_W = 200, LIST_W = 300, PAD = 14, RADIUS = 26, TILE = 22, GAP = 8;
    // Желаемые множители шрифта в дизайнерских единицах; в init() пересчитываются так, чтобы итоговый масштаб
    // на экране был «чистым» (кратным 0,5 и не меньше 1) — иначе текст размывается и становится нечитаемым.
    private static final float TXT_D = 1.2f, SMALL_D = 1.05f, HEAD_D = 1.7f;
    float TXT = TXT_D, SMALL = SMALL_D, HEAD = HEAD_D, LOGO = HEAD_D * 1.3f;

    record Hit(int x, int y, int w, int h, IntConsumer onClick, Consumer<double[]> onDrag, Consumer<Double> onScroll, Runnable onRelease) {
        boolean contains(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }

    final List<Hit> hits = new ArrayList<>();
    private Hit active;                 // удерживаемый элемент (ползунок, пикер)
    private float scale = 1f;
    private int ox, oy;                 // смещение меню на экране
    private final Anim open = new Anim(0f, 14f);
    private final Anim listScroll = new Anim(0f, 18f), settingsScroll = new Anim(0f, 18f);
    private float listMax, settingsMax;
    double mouseX, mouseY;      // в дизайнерских единицах
    private boolean closing;

    private final TextField search = new TextField(null, 24);
    private final TextField friendField = new TextField(null, 16);
    private final TextField profileField = new TextField(null, 32);
    private TextField focused;
    private KeybindSetting binding;
    private final Set<ColorSetting> expandedColors = new HashSet<>();
    private final Screen parent;
    private final MusicPage music = new MusicPage(this);

    public OculusMenuScreen() { this(null); }

    public OculusMenuScreen(Screen parent) {
        super(Component.literal(OculusVisuals.NAME));
        this.parent = parent;
    }

    public static OculusMenuScreen forModule(Module m) {
        MenuState.page = MenuState.Page.MODULES;
        MenuState.category = m.category();
        MenuState.section = MenuState.Section.of(m.category());
        MenuState.selected = m;
        return new OculusMenuScreen();
    }

    @Override
    protected void init() {
        ModuleRegistry.get(ThemeModule.class).onMenuOpen();
        open.to(1f);
        // окно по центру: до 90 % ширины и 88 % высоты экрана; текст рисует свой рендер шрифта,
        // поэтому масштаб может быть любым — буквы растеризуются сразу в нужном размере
        float k = maximized ? 0.98f : 0.9f;
        scale = Math.max(0.3f, Math.min(width * k / DESIGN_W, height * (maximized ? 0.97f : 0.88f) / DESIGN_H));
        TXT = Render2D.prettyFont ? TXT_D : crisp(TXT_D); SMALL = Render2D.prettyFont ? SMALL_D : crisp(SMALL_D);
        HEAD = Render2D.prettyFont ? HEAD_D : crisp(HEAD_D); LOGO = HEAD * 1.3f;
        ox = Math.round((width - DESIGN_W * scale) / 2f);
        oy = Math.round((height - DESIGN_H * scale) / 2f);
    }

    public float menuScale() { return scale; }

    /** Множитель в дизайнерских единицах, дающий на экране чистый масштаб шрифта (см. Render2D.crispScale). */
    private float crisp(float design) { return Render2D.crispScale(design * scale) / scale; }

    // --- отрисовка ----------------------------------------------------------------------------------
    // Ваниль размывает фон один раз за кадр внутри renderBackground (второй вызов blurBeforeThisStratum —
    // IllegalStateException «Can only blur once per frame»), поэтому размытие только здесь, без градиента ванили.
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        ThemeModule theme = ModuleRegistry.get(ThemeModule.class);
        if (theme.blur() && minecraft.level != null) g.blurBeforeThisStratum();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        long nowNs = System.nanoTime();
        float dt = lastFrameNanos == 0 ? 0.016f : Math.min(0.1f, (nowNs - lastFrameNanos) / 1e9f);
        lastFrameNanos = nowNs;
        frameLerp = 1f - (float) Math.exp(-dt * 14f);
        Theme t = ThemeManager.current();
        ThemeModule theme = ModuleRegistry.get(ThemeModule.class);
        float a = open.get();
        if (closing && a < 0.02f) { minecraft.setScreen(parent); return; }
        g.fill(0, 0, width, height, ColorUtil.argb(Math.round(theme.dim() * a), 0, 0, 0));

        hits.clear();
        mouseX = (mx - ox) / scale;
        mouseY = (my - oy) / scale;

        float s = scale * (0.96f + 0.04f * Anim.easeOut(a));
        int cx = ox + Math.round(DESIGN_W * scale / 2f), cy = oy + Math.round(DESIGN_H * scale / 2f);
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(s, s);
        g.pose().translate(-DESIGN_W / 2f, -DESIGN_H / 2f);

        int fade = Math.round(255 * Anim.easeOut(a));
        drawWindow(g, t, fade);
        drawHeader(g, t);
        drawSidebar(g, t);
        switch (MenuState.page) {
            case MODULES -> { if (MenuState.selected != null) drawModulePage(g, t); else drawGrid(g, t); }
            case FRIENDS -> drawFriends(g, t);
            case PROFILES -> drawProfiles(g, t);
            case MUSIC -> music.draw(g, t, CX0, CY0, CX1 - CX0, CY1 - CY0);
        }
        music.drawPlayerBar(g, t, 0, DESIGN_H - PLAYER_H, DESIGN_W, PLAYER_H);
        g.pose().popMatrix();
    }

    private static int withA(int c, int a) { return ColorUtil.withAlpha(c, Math.min(ColorUtil.alpha(c), a)); }

    /** Шапка, боковая панель, нижний плеер и область содержимого раздела. */
    static final int HEADER_H = 66, SIDE_W = 206, PLAYER_H = 80;
    static final int CX0 = SIDE_W, CY0 = HEADER_H, CX1 = DESIGN_W - 18, CY1 = DESIGN_H - PLAYER_H - 8;
    private double bubbleTime;

    /** Стеклянное окно: полупрозрачная заливка поверх размытого мира, мягкие блики, светлая кромка. */
    private void drawWindow(GuiGraphics g, Theme t, int fade) {
        Gfx.shadow(g, 0, 8, DESIGN_W, DESIGN_H, RADIUS, 28, ColorUtil.argb(Math.min(fade, 140), 0, 0, 0));
        int bg = withA(t.background, Math.min(fade, ColorUtil.alpha(t.background)));
        if (t.glass()) {
            // стекло: сверху чуть светлее, снизу темнее
            Gfx.gradient(g, 0, 0, DESIGN_W, DESIGN_H, RADIUS, ColorUtil.lerp(bg, withA(0xFF3A3A40, ColorUtil.alpha(bg)), 0.35f),
                    ColorUtil.lerp(bg, withA(0xFF2A2A30, ColorUtil.alpha(bg)), 0.25f), bg, bg);
            bubbleTime += 0.016;
            Render2D.scissor(g, 0, 0, DESIGN_W, DESIGN_H);
            int[][] b = {{150, 110, 170}, {990, 80, 150}, {640, 560, 220}, {1060, 520, 120}, {70, 600, 140}};
            for (int i = 0; i < b.length; i++) {
                double ph = bubbleTime * (0.15 + i * 0.03) + i * 1.9;
                float bx = b[i][0] + (float) Math.sin(ph) * 30, by = b[i][1] + (float) Math.cos(ph * 0.8) * 22, br = b[i][2];
                int col = i % 2 == 0 ? 0xFFFFFFFF : t.accent;
                Gfx.shadow(g, bx - br * 0.6f, by - br * 0.6f, br * 1.2f, br * 1.2f, br * 0.6f, br * 0.5f, ColorUtil.withAlpha(col, Math.round(9 * fade / 255f)));
            }
            Render2D.unscissor(g);
            // блик по верхней кромке
            Gfx.gradient(g, 1, 1, DESIGN_W - 2, 90, RADIUS - 1, withA(0x1AFFFFFF, fade), withA(0x10FFFFFF, fade), 0, 0);
            Gfx.outline(g, 0, 0, DESIGN_W, DESIGN_H, RADIUS, 1.2f, withA(0x38FFFFFF, fade));
            Gfx.outline(g, 1.2f, 1.2f, DESIGN_W - 2.4f, DESIGN_H - 2.4f, RADIUS - 1.2f, 1f, withA(0x10000000, fade));
        } else {
            Gfx.rect(g, 0, 0, DESIGN_W, DESIGN_H, RADIUS, bg);
            Gfx.outline(g, 0, 0, DESIGN_W, DESIGN_H, RADIUS, 1f, withA(t.border, fade));
        }
    }

    /** Стеклянная панель: заливка белым 4–6 %, светлая кромка. */
    void glassPanel(GuiGraphics g, Theme t, float x, float y, float w, float h, float r, float hover) {
        Gfx.gradient(g, x, y, w, h, r, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(16 + 10 * hover)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(12 + 10 * hover)),
                ColorUtil.withAlpha(0xFFFFFFFF, Math.round(7 + 8 * hover)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(9 + 8 * hover)));
        Gfx.outline(g, x, y, w, h, r, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(26 + 22 * hover)));
    }

    private boolean searchOpen;
    private final java.util.Map<String, Anim> hoverAnims = new java.util.HashMap<>();

    private float hoverAnim(String id, int x, int y, int w, int h) {
        Anim k = hoverAnims.computeIfAbsent(id, z -> new Anim(0f, 16f));
        k.to(hover(x, y, w, h) ? 1f : 0f);
        return k.get();
    }

    // --- шапка: логотип-кубик, поле (поиск модулей или ссылка на музыку), свернуть / развернуть / закрыть --------
    private boolean maximized;

    private void drawHeader(GuiGraphics g, Theme t) {
        int lx = 24, ly = 14;
        cube(g, lx + 19, ly + 20, 15, t);
        Render2D.textCrisp(g, "OculusVisuals", lx + 46, ly + 6, TXT * 1.35f, t.text, false);
        Render2D.textCrisp(g, "v" + OculusVisuals.version(), lx + 46, ly + 24, SMALL * 0.95f, t.textMuted, false);

        int fx = CX0, fh = 36, fy = (HEADER_H - fh) / 2 + 2, fw = DESIGN_W - 24 - 3 * 34 - 24 - fx;
        if (MenuState.page == MenuState.Page.MUSIC) music.drawLinkBar(g, t, fx, fy, fw, fh);
        else if (MenuState.page == MenuState.Page.MODULES) drawTextField(g, t, search, fx, fy, Math.min(fw, 460), fh, "Поиск настроек…");
        else {
            String title = MenuState.page == MenuState.Page.FRIENDS ? "Друзья" : "Профили";
            Render2D.textCrisp(g, title, fx, fy + fh / 2f - 4.5f * HEAD * 0.8f, HEAD * 0.8f, t.text, false);
        }

        // свернуть / развернуть / закрыть — в стеклянной «таблетке»
        int bs = 30, gap = 4, pw = bs * 3 + gap * 2 + 10, px = DESIGN_W - 22 - pw, py = (HEADER_H - bs) / 2 - 2;
        glassPanel(g, t, px, py - 4, pw, bs + 8, (bs + 8) / 2f, 0);
        int bx = px + 5;
        float hm = hoverAnim("min", bx, py, bs, bs), hx = hoverAnim("max", bx + bs + gap, py, bs, bs), hc = hoverAnim("close", bx + 2 * (bs + gap), py, bs, bs);
        if (hm > 0.01f) Gfx.circle(g, bx + bs / 2f, py + bs / 2f, bs / 2f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(26 * hm)));
        if (hx > 0.01f) Gfx.circle(g, bx + bs + gap + bs / 2f, py + bs / 2f, bs / 2f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(26 * hx)));
        if (hc > 0.01f) Gfx.circle(g, bx + 2 * (bs + gap) + bs / 2f, py + bs / 2f, bs / 2f, ColorUtil.withAlpha(t.danger, Math.round(210 * hc)));
        int ic = ColorUtil.withAlpha(t.text, 220);
        Gfx.rect(g, bx + 9, py + bs / 2f - 0.75f, 12, 1.5f, 0.75f, ColorUtil.lerp(ic, 0xFFFFFFFF, hm));
        Gfx.outline(g, bx + bs + gap + 9.5f, py + 9.5f, 11, 11, 2, 1.5f, ColorUtil.lerp(ic, 0xFFFFFFFF, hx));
        int cc = ColorUtil.lerp(ic, 0xFFFFFFFF, hc);
        float ccx = bx + 2 * (bs + gap) + bs / 2f, ccy = py + bs / 2f;
        line(g, ccx - 5.5f, ccy - 5.5f, ccx + 5.5f, ccy + 5.5f, 1.5f, cc);
        line(g, ccx + 5.5f, ccy - 5.5f, ccx - 5.5f, ccy + 5.5f, 1.5f, cc);
        hits.add(new Hit(bx, py, bs, bs, b -> onClose(), null, null, null));
        hits.add(new Hit(bx + bs + gap, py, bs, bs, b -> { maximized = !maximized; init(); }, null, null, null));
        hits.add(new Hit(bx + 2 * (bs + gap), py, bs, bs, b -> onClose(), null, null, null));
    }

    /** Параллелограмм: единичный квадрат в осях (ax, ay) от точки (ox, oy). */
    private static void face(GuiGraphics g, float ox, float oy, float axx, float axy, float ayx, float ayy, int color) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.mul(new org.joml.Matrix3x2f(axx, axy, ayx, ayy, ox, oy));
        Gfx.rect(g, 0, 0, 1, 1, 0.06f, color);
        pose.popMatrix();
    }

    /** Изометрический кубик-логотип: три грани разной яркости. */
    private void cube(GuiGraphics g, float cx, float cy, float s, Theme t) {
        int top = 0xFFF4F4F7, left = 0xFFB9B9C2, right = 0xFF7E7E88;
        if (!t.glass()) { top = ColorUtil.lerp(t.accent, 0xFFFFFFFF, 0.4f); left = t.accent; right = ColorUtil.darker(t.accent, 0.7f); }
        face(g, cx, cy - s, s, s / 2, -s, s / 2, top);          // верх: от верхней вершины к правой и левой
        face(g, cx - s, cy - s / 2, s, s / 2, 0, s, left);      // левая грань
        face(g, cx, cy, s, -s / 2, 0, s, right);                // правая грань
    }

    // --- боковая панель разделов ------------------------------------------------------------------------
    private void drawSidebar(GuiGraphics g, Theme t) {
        int x = 14, w = SIDE_W - 14 - 26, ih = 38, y = HEADER_H + 8;
        for (MenuState.Section sec : MenuState.Section.values()) {
            boolean sel = MenuState.page == MenuState.Page.MODULES && MenuState.section == sec;
            y = sideItem(g, t, "s" + sec.name(), sec.icon, sec.title, x, y, w, ih, sel, () -> {
                MenuState.page = MenuState.Page.MODULES;
                if (MenuState.section != sec || MenuState.selected != null) { MenuState.section = sec; MenuState.selected = null; search.text = ""; listScroll.snap(0); }
            });
            if (sec == MenuState.Section.VISUALS)
                y = sideItem(g, t, "smusic", "♫", "Музыка", x, y, w, ih, MenuState.page == MenuState.Page.MUSIC, () -> MenuState.page = MenuState.Page.MUSIC);
        }
        y += 10;
        g.fill(x + 8, y, x + w - 8, y + 1, t.border);
        y += 10;
        y = sideItem(g, t, "sfriends", "♥", "Друзья", x, y, w, 32, MenuState.page == MenuState.Page.FRIENDS, () -> MenuState.page = MenuState.Page.FRIENDS);
        y = sideItem(g, t, "sprof", "▤", "Профили", x, y, w, 32, MenuState.page == MenuState.Page.PROFILES, () -> MenuState.page = MenuState.Page.PROFILES);
        sideItem(g, t, "shud", "✎", "Редактор HUD", x, y, w, 32, false, () -> minecraft.setScreen(new HudEditorScreen(this)));
    }

    private final java.util.Map<String, Object> sideKeys = new java.util.HashMap<>();

    private int sideItem(GuiGraphics g, Theme t, String id, String icon, String label, int x, int y, int w, int h, boolean sel, Runnable action) {
        float hv = hoverAnim(id, x, y, w, h);
        float sp = animate(sideKeys.computeIfAbsent(id, k -> new Object()), sel ? 1f : 0f);
        if (sp > 0.01f) {
            if (t.glass()) {
                Gfx.shadow(g, x, y + 2, w, h, h / 2f, 8, ColorUtil.withAlpha(0xFF000000, Math.round(70 * sp)));
                Gfx.gradient(g, x, y, w, h, h / 2f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(70 * sp)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(46 * sp)),
                        ColorUtil.withAlpha(0xFFFFFFFF, Math.round(30 * sp)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(40 * sp)));
                Gfx.outline(g, x, y, w, h, h / 2f, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(80 * sp)));
            } else {
                Gfx.rect(g, x, y, w, h, h / 2f, ColorUtil.withAlpha(t.accent, Math.round(70 * sp)));
            }
        } else if (hv > 0.01f) Gfx.rect(g, x, y, w, h, h / 2f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(16 * hv)));
        int col = ColorUtil.lerp(ColorUtil.lerp(t.textMuted, t.text, hv), 0xFFFFFFFF, sp);
        float is = TXT * 1.15f;
        Render2D.textCrisp(g, icon, x + 24 - Render2D.widthF(icon) * is / 2f, y + h / 2f - 4.5f * is, is, col, false);
        Render2D.textCrisp(g, label, x + 44, y + h / 2f - 4.5f * TXT, TXT, col, false);
        hits.add(new Hit(x, y, w, h, b -> action.run(), null, null, null));
        return y + h + 6;
    }

    /** Гладкая линия: повёрнутый прямоугольник со скруглёнными концами (шейдер фигур). */
    static void line(GuiGraphics g, float x1, float y1, float x2, float y2, float thick, int color) {
        float dx = x2 - x1, dy = y2 - y1, len = (float) Math.hypot(dx, dy);
        if (len < 0.01f) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x1, y1);
        pose.rotate((float) Math.atan2(dy, dx));
        Gfx.rect(g, -thick / 2, -thick / 2, len + thick, thick, thick / 2, color);
        pose.popMatrix();
    }

    private static void line(GuiGraphics g, int x1, int y1, int x2, int y2, int color) { line(g, x1, y1, x2, y2, 1.5f, color); }

    private List<Module> visibleModules() {
        List<Module> out = new ArrayList<>();
        String q = search.text.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            for (Module m : ModuleRegistry.all()) if (MenuState.section.has(m.category())) out.add(m);
            return out;
        }
        for (Module m : ModuleRegistry.all())
            if (m.displayName().toLowerCase(Locale.ROOT).contains(q) || m.id().toLowerCase(Locale.ROOT).contains(q) || m.title().toLowerCase(Locale.ROOT).contains(q)) out.add(m);
        return out;
    }

    // --- модули: панель-список карточек + правая панель «Стиль интерфейса» -------------------------------
    static final int RIGHT_W = 330;

    private static String sectionSubtitle(MenuState.Section s) {
        return switch (s) {
            case HOME -> "Все модули OculusVisuals";
            case VISUALS -> "Графика, эффекты и атмосфера мира";
            case INTERFACE -> "HUD, остров и виджеты на экране";
            case EFFECTS -> "Частицы и свечение";
            case SETTINGS -> "Тема, клиент и прочее";
        };
    }

    private static String moduleIcon(Module m) {
        return switch (m.category()) {
            case HUD -> "▣";
            case VISUALS -> "✦";
            case PARTICLES -> "✧";
            case WORLD -> "☀";
            case OTHER -> "◈";
            case CLIENT -> "⚙";
        };
    }

    private void drawGrid(GuiGraphics g, Theme t) {
        List<Module> mods = visibleModules();
        int px = CX0, py = CY0 + 2, pw = CX1 - CX0 - RIGHT_W - 16, ph = CY1 - py;
        glassPanel(g, t, px, py, pw, ph, 22, 0);
        // заголовок раздела
        int hx = px + 18, hy = py + 18, hs = 46;
        glassPanel(g, t, hx, hy, hs, hs, 14, 0.6f);
        String icon = search.text.isBlank() ? MenuState.section.icon : "⌕";
        float is = TXT * 1.9f;
        Render2D.textCrisp(g, icon, hx + hs / 2f - Render2D.widthF(icon) * is / 2f, hy + hs / 2f - 4.5f * is, is, t.text, false);
        String title = search.text.isBlank() ? MenuState.section.title : "Поиск";
        Render2D.textCrisp(g, title, hx + hs + 14, hy + 5, HEAD * 0.95f, t.text, false);
        String sub = search.text.isBlank() ? sectionSubtitle(MenuState.section) : mods.size() + " найдено";
        Render2D.textCrisp(g, sub, hx + hs + 14, hy + 28, SMALL, t.textMuted, false);

        int x0 = px + 14, top = hy + hs + 16, bottom = py + ph - 12, w = pw - 28, rowH = 58, rowGap = 8;
        listMax = Math.max(0, mods.size() * (rowH + rowGap) - rowGap - (bottom - top));
        float sc = listScroll.get();
        Render2D.scissor(g, px, top - 2, pw, bottom - top + 4);
        if (mods.isEmpty()) {
            String e = "Ничего не найдено";
            Render2D.textCrisp(g, e, px + pw / 2f - Render2D.width(e) * TXT / 2f, top + 60, TXT, t.textMuted, false);
        }
        boolean inView = mouseY >= top && mouseY < bottom;
        for (int i = 0; i < mods.size(); i++) {
            Module m = mods.get(i);
            int x = x0, y = top + i * (rowH + rowGap) - Math.round(sc);
            if (y + rowH < top || y > bottom) continue;
            boolean on = m.isEnabled();
            float hv = inView ? hoverAnim("row" + m.id(), x, y, w, rowH) : 0;
            float en = animate(m, on ? 1f : 0f);
            glassPanel(g, t, x, y, w, rowH, 16, hv * 0.8f + en * 0.25f);
            // значок
            String mi = moduleIcon(m);
            float ms = TXT * 1.55f;
            Render2D.textCrisp(g, mi, x + 30 - Render2D.widthF(mi) * ms / 2f, y + rowH / 2f - 4.5f * ms, ms, ColorUtil.lerp(t.textMuted, t.text, Math.max(en, hv)), false);
            int tx = x + 58, room = w - 58 - 80;
            String name = Render2D.trim(m.displayName(), (int) (room / TXT));
            Render2D.textCrisp(g, name, tx, y + 13, TXT * 1.08f, t.text, false);
            String d = m.description() == null || m.description().isBlank() ? m.title() : m.description();
            Render2D.textCrisp(g, Render2D.trim(d, (int) (room / SMALL)), tx, y + 33, SMALL, t.textMuted, false);
            if (m.bind.isBound()) {
                String k = "[" + m.bind.display() + "]";
                float kx = tx + Render2D.widthF(name) * TXT * 1.08f + 8;
                Render2D.textCrisp(g, k, kx, y + 14, SMALL, ColorUtil.withAlpha(t.textMuted, 170), false);
            }
            drawSwitch(g, t, x + w - 64, y + rowH / 2 - 13, on, m);
            final Module mod = m;
            hits.add(new Hit(x + w - 74, y, 74, rowH, b -> mod.toggle(), null, null, null));
            hits.add(new Hit(x, y, w - 74, rowH, b -> {
                if (b == GLFW.GLFW_MOUSE_BUTTON_RIGHT) mod.toggle();
                else { MenuState.selected = mod; settingsScroll.snap(0); }
            }, null, null, null));
        }
        Render2D.unscissor(g);
        scrollbar(g, t, px + pw - 7, top, bottom - top, sc, listMax);
        hits.add(new Hit(px, top, pw, bottom - top, null, null, d -> listScroll.to(clamp(listScroll.target() - d.floatValue() * 40, 0, listMax)), null));

        drawStylePanel(g, t, CX1 - RIGHT_W, py, RIGHT_W, ph);
    }

    // --- правая панель: предпросмотр, стиль интерфейса, цвет акцента ----------------------------------------
    private static final int[] ACCENTS = {0, 0xFF8B5CF6, 0xFFEC4899, 0xFF60A5FA, 0xFF34D399, 0xFFF59E0B};

    private void drawStylePanel(GuiGraphics g, Theme t, int x, int y, int w, int h) {
        glassPanel(g, t, x, y, w, h, 22, 0);
        ThemeModule tm = ModuleRegistry.get(ThemeModule.class);
        // предпросмотр: уменьшенное окно в текущей теме
        int cx = x + 16, cw = w - 32, cy = y + 16, ch = 150;
        float hp = hoverAnim("preview", cx, cy, cw, ch);
        Gfx.gradient(g, cx, cy, cw, ch, 16, 0xFF26262C, 0xFF1A1A1F, 0xFF0E0E11, 0xFF16161A);
        miniWindow(g, t, cx + 16, cy + 14, cw - 32, ch - 44);
        Gfx.outline(g, cx, cy, cw, ch, 16, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(40 + 40 * hp)));
        Gfx.circle(g, cx + 22, cy + ch - 18, 9, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(40 + 40 * hp)));
        Gfx.rect(g, cx + 19.5f, cy + ch - 22, 2, 8, 0.5f, 0xFFFFFFFF);
        Gfx.rect(g, cx + 23.5f, cy + ch - 22, 2, 8, 0.5f, 0xFFFFFFFF);
        Render2D.textCrisp(g, "Редактор HUD", cx + 38, cy + ch - 18 - 4.5f * SMALL, SMALL, t.text, false);
        hits.add(new Hit(cx, cy, cw, ch, b -> minecraft.setScreen(new HudEditorScreen(this)), null, null, null));

        // стиль интерфейса
        int sy = cy + ch + 18;
        Render2D.textCrisp(g, "◫  Стиль интерфейса", cx, sy, TXT, t.text, false);
        String[][] styles = {{Theme.GLASS.name(), "Liquid Glass"}, {Theme.MONO.name(), "Монохром"}, {Theme.BLACK.name(), "Классика"}};
        int tw = (cw - 16) / 3, ty = sy + 20, th = 74;
        for (int i = 0; i < styles.length; i++) {
            int tx = cx + i * (tw + 8);
            boolean sel = tm.themeName().equals(styles[i][0]) || (i == 0 && Theme.byName(tm.themeName()) == Theme.GLASS);
            float hv = hoverAnim("style" + i, tx, ty, tw, th);
            Theme preview = Theme.byName(styles[i][0]);
            int a = preview.background | 0xFF000000;
            Gfx.gradient(g, tx, ty, tw, th, 14, ColorUtil.lerp(a, 0xFFFFFFFF, i == 0 ? 0.28f : 0.08f), ColorUtil.lerp(a, 0xFFFFFFFF, 0.04f), a, a);
            if (i == 0) Gfx.shadow(g, tx + tw * 0.2f, ty + th * 0.25f, tw * 0.6f, th * 0.35f, 12, 10, 0x30FFFFFF);
            Gfx.rect(g, tx + 10, ty + 12, tw * 0.45f, 5, 2.5f, ColorUtil.withAlpha(preview.text, 120));
            Gfx.rect(g, tx + 10, ty + 22, tw * 0.3f, 5, 2.5f, ColorUtil.withAlpha(preview.accent, 200));
            Gfx.outline(g, tx, ty, tw, th, 14, sel ? 1.6f : 1f, ColorUtil.withAlpha(0xFFFFFFFF, sel ? 210 : Math.round(34 + 50 * hv)));
            String lbl = styles[i][1];
            Render2D.textCrisp(g, lbl, tx + tw / 2f - Render2D.widthF(lbl) * SMALL / 2f, ty + th - 18, SMALL, sel ? t.text : t.textMuted, false);
            final String name = styles[i][0];
            hits.add(new Hit(tx, ty, tw, th, b -> tm.setTheme(name), null, null, null));
        }

        // цвет акцента
        int ay = ty + th + 22;
        Render2D.textCrisp(g, "✎  Цвет акцента", cx, ay, TXT, t.text, false);
        int r = 15, gap = (cw - (ACCENTS.length + 1) * r * 2) / ACCENTS.length, axx = cx + r, ayy = ay + 20 + r;
        Integer cur = tm.accentOverride();
        for (int i = 0; i <= ACCENTS.length; i++) {
            float ccx = axx + i * (r * 2 + gap);
            float hv = hoverAnim("acc" + i, Math.round(ccx - r), ayy - r, r * 2, r * 2);
            if (i == ACCENTS.length) {
                Gfx.circle(g, ccx, ayy, r, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(18 + 24 * hv)));
                Gfx.outline(g, ccx - r, ayy - r, r * 2, r * 2, r, 1f, ColorUtil.withAlpha(0xFFFFFFFF, 50));
                Gfx.rect(g, ccx - 6, ayy - 0.75f, 12, 1.5f, 0.75f, t.text);
                Gfx.rect(g, ccx - 0.75f, ayy - 6, 1.5f, 12, 0.75f, t.text);
                hits.add(new Hit(Math.round(ccx - r), ayy - r, r * 2, r * 2, b -> { MenuState.selected = tm; settingsScroll.snap(0); }, null, null, null));
                continue;
            }
            int col = ACCENTS[i] == 0 ? 0xFFF2F2F5 : ACCENTS[i];
            boolean sel = ACCENTS[i] == 0 ? cur == null : cur != null && (cur & 0xFFFFFF) == (ACCENTS[i] & 0xFFFFFF);
            Gfx.shadow(g, ccx - r, ayy - r + 2, r * 2, r * 2, r, 5, 0x40000000);
            Gfx.gradient(g, ccx - r, ayy - r, r * 2, r * 2, r, ColorUtil.lerp(col, 0xFFFFFFFF, 0.35f), col, ColorUtil.darker(col, 0.8f), col);
            if (sel) Gfx.outline(g, ccx - r - 4, ayy - r - 4, r * 2 + 8, r * 2 + 8, r + 4, 1.6f, 0xE6FFFFFF);
            else if (hv > 0.01f) Gfx.outline(g, ccx - r - 3, ayy - r - 3, r * 2 + 6, r * 2 + 6, r + 3, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(120 * hv)));
            final Integer value = ACCENTS[i] == 0 ? null : ACCENTS[i];
            hits.add(new Hit(Math.round(ccx - r), ayy - r, r * 2, r * 2, b -> tm.setAccent(value), null, null, null));
        }
    }

    /** Миниатюра окна меню в текущей теме (для предпросмотра). */
    private void miniWindow(GuiGraphics g, Theme t, float x, float y, float w, float h) {
        Gfx.rect(g, x, y, w, h, 10, ColorUtil.withAlpha(t.background, 220));
        Gfx.outline(g, x, y, w, h, 10, 1f, 0x30FFFFFF);
        float sw = w * 0.26f;
        for (int i = 0; i < 4; i++) Gfx.rect(g, x + 8, y + 10 + i * 14, sw - 14, 8, 4, i == 1 ? 0x55FFFFFF : 0x22FFFFFF);
        for (int i = 0; i < 3; i++) {
            float ry = y + 10 + i * 22;
            Gfx.rect(g, x + sw + 4, ry, w - sw - 14, 16, 6, 0x18FFFFFF);
            Gfx.rect(g, x + w - 30, ry + 4, 18, 8, 4, i == 2 ? 0x40FFFFFF : t.accent);
        }
    }

    private void scrollbar(GuiGraphics g, Theme t, int x, int top, int h, float scroll, float max) {
        if (max <= 0) return;
        float view = h / (h + max);
        int bh = Math.max(24, Math.round(h * view));
        int by = top + Math.round((h - bh) * (scroll / max));
        Render2D.roundedRect(g, x, top, 3, h, 1, ColorUtil.withAlpha(t.text, 12));
        Render2D.roundedRect(g, x, by, 3, bh, 1, ColorUtil.withAlpha(t.text, 120));
    }

    /** Настройки модуля — на месте списка, с кнопкой «назад». */
    private void drawModulePage(GuiGraphics g, Theme t) {
        Module m = MenuState.selected;
        int top = CY0 + 2, bottom = CY1;
        float hb = hoverAnim("back", CX0, top, 90, 24);
        Render2D.textCrisp(g, "‹  Назад", CX0, top + 6, TXT, ColorUtil.lerp(t.textMuted, t.text, hb), false);
        hits.add(new Hit(CX0 - 4, top, 90, 24, b -> MenuState.selected = null, null, null, null));
        drawSettings(g, t, m, CX0 - PAD, CX1 - CX0 + PAD, top + 28, bottom);
    }


    private void drawSwitch(GuiGraphics g, Theme t, int x, int y, boolean on) { drawSwitch(g, t, x, y, on, null); }

    /** Переключатель с плавным ходом ручки и перетеканием цвета (key — объект настройки/модуля для анимации). */
    private void drawSwitch(GuiGraphics g, Theme t, int x, int y, boolean on, Object key) {
        float p = key == null ? (on ? 1f : 0f) : Anim.easeInOut(animate(key, on ? 1f : 0f));
        int w = 50, h = 26;
        int track = t.glass() ? ColorUtil.lerp(0x2EFFFFFF, ColorUtil.withAlpha(t.accent, 0xB4), p)
                : ColorUtil.lerp(ColorUtil.withAlpha(t.textMuted, 70), t.accent, p);
        Gfx.rect(g, x, y, w, h, h / 2f, track);
        Gfx.outline(g, x, y, w, h, h / 2f, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(30 + 40 * p)));
        float kr = 10, kx = x + 3 + kr + (w - 6 - kr * 2) * p, ky = y + h / 2f;
        Gfx.shadow(g, kx - kr, ky - kr + 1.5f, kr * 2, kr * 2, kr, 4, 0x55000000);
        int knob = t.glass() ? 0xFFFFFFFF : ColorUtil.lerp(0xFFFFFFFF, knobOn(t), p);
        Gfx.gradient(g, kx - kr, ky - kr, kr * 2, kr * 2, kr, knob, knob, ColorUtil.lerp(knob, 0xFFD8D8DE, 0.6f), ColorUtil.lerp(knob, 0xFFE6E6EA, 0.4f));
    }

    /** Ручка включённого переключателя: на белом акценте (монохром) — графитовая, иначе белая. */
    private static int knobOn(Theme t) { return t.onAccent() == 0xFFFFFFFF ? 0xFFFFFFFF : 0xFF1C1C1E; }

    private final java.util.IdentityHashMap<Object, float[]> anims = new java.util.IdentityHashMap<>();
    private long lastFrameNanos;
    private float frameLerp = 1f;

    /** Экспоненциальное сглаживание значения к цели, независимое от FPS. */
    private float animate(Object key, float target) {
        float[] v = anims.computeIfAbsent(key, k -> new float[]{target});
        v[0] += (target - v[0]) * frameLerp;
        if (Math.abs(target - v[0]) < 0.001f) v[0] = target;
        return v[0];
    }

    // --- настройки ---------------------------------------------------------------------------------
    private void drawSettings(GuiGraphics g, Theme t, Module m, int x0, int w, int top, int bottom) {
        int cw = w - PAD * 2;
        float sc = settingsScroll.get();
        Render2D.scissor(g, x0, top, w, bottom - top);
        int y = top - Math.round(sc);
        // заголовок
        Render2D.textCrisp(g, m.displayName(), x0 + PAD, y + 4, HEAD, t.text, false);
        drawSwitch(g, t, x0 + w - PAD - 46 - 44, y + 2, m.isEnabled(), m);
        hits.add(new Hit(x0 + w - PAD - 46 - 44, y, 46, 24, b -> m.toggle(), null, null, null));
        y += 30;
        for (String line : wrap(m.description(), (int) (cw / SMALL))) { Render2D.textCrisp(g, line, x0 + PAD, y, SMALL, t.textMuted, false); y += 13; }
        y += 8;
        g.fill(x0 + PAD, y, x0 + w - PAD, y + 1, t.border);
        y += 12;
        // клавиша и скрытие
        y = drawKeybind(g, t, m.bind, m, x0 + PAD, y, cw);
        if (m instanceof HudModule) y = drawButtonRow(g, t, "Позиция на экране", "Редактор HUD", x0 + PAD, y, cw, () -> minecraft.setScreen(new HudEditorScreen(this)));
        y = drawBoolean(g, t, m.hideInList, x0 + PAD, y, cw);
        y += 4;
        g.fill(x0 + PAD, y, x0 + w - PAD, y + 1, t.border);
        y += 12;
        y = drawSettingList(g, t, m.settings(), x0 + PAD, y, cw);
        y += 6;
        y = drawButtonRow(g, t, "Сбросить настройки модуля", "Сбросить", x0 + PAD, y, cw, () -> { m.resetSettings(); ConfigManager.markDirty(); });
        settingsMax = Math.max(0, y + Math.round(sc) - bottom + 8);
        Render2D.unscissor(g);
        hits.add(new Hit(x0, top, w, bottom - top, null, null, d -> settingsScroll.to(clamp(settingsScroll.target() - d.floatValue() * 40, 0, settingsMax)), null));
    }

    private int drawSettingList(GuiGraphics g, Theme t, List<Setting<?>> list, int x, int y, int w) {
        for (Setting<?> s : list) {
            if (!s.isVisible()) continue;
            if (s instanceof BooleanSetting b) y = drawBoolean(g, t, b, x, y, w);
            else if (s instanceof NumberSetting n) y = drawNumber(g, t, n, x, y, w);
            else if (s instanceof ColorSetting c) y = drawColor(g, t, c, x, y, w);
            else if (s instanceof SelectSetting sel) y = drawSelect(g, t, sel, x, y, w);
            else if (s instanceof MultiSelectSetting ms) y = drawMultiSelect(g, t, ms, x, y, w);
            else if (s instanceof KeybindSetting k) y = drawKeybind(g, t, k, null, x, y, w);
            else if (s instanceof TextSetting txt) y = drawText(g, t, txt, x, y, w);
            else if (s instanceof GroupSetting gr) y = drawGroup(g, t, gr, x, y, w);
        }
        return y;
    }

    private int label(GuiGraphics g, Theme t, Setting<?> s, int x, int y) {
        Render2D.textCrisp(g, s.name(), x, y + 6, TXT, t.text, false);
        if (!s.description().isBlank()) Render2D.textCrisp(g, s.description(), x, y + 21, SMALL, t.textMuted, false);
        return s.description().isBlank() ? 30 : 42;
    }

    private int drawBoolean(GuiGraphics g, Theme t, BooleanSetting b, int x, int y, int w) {
        int h = label(g, t, b, x, y);
        drawSwitch(g, t, x + w - 46, y + 4, b.get(), b);
        hits.add(new Hit(x, y, w, h, btn -> { b.toggle(); ConfigManager.markDirty(); }, null, null, null));
        return y + h;
    }

    private int drawNumber(GuiGraphics g, Theme t, NumberSetting n, int x, int y, int w) {
        Render2D.textCrisp(g, n.name(), x, y + 6, TXT, t.text, false);
        Render2D.textCrisp(g, n.format(), x + w - Render2D.width(n.format()) * TXT, y + 6, TXT, t.accent, false);
        int sy = y + (n.description().isBlank() ? 24 : 36), sw = w;
        if (!n.description().isBlank()) Render2D.textCrisp(g, n.description(), x, y + 21, SMALL, t.textMuted, false);
        Render2D.roundedRect(g, x, sy, sw, 6, 3, ColorUtil.withAlpha(t.textMuted, 60));
        int fw = Math.round(sw * animate(n, (float) n.fraction()));
        Render2D.roundedRect(g, x, sy, Math.max(6, fw), 6, 3, t.accent);
        Render2D.circle(g, x + fw, sy + 4, 8, 0x33000000);
        Render2D.circle(g, x + fw, sy + 3, 8, 0xFFFFFFFF);
        Render2D.circle(g, x + fw, sy + 3, 4, knobOn(t) == 0xFFFFFFFF ? t.accent : knobOn(t));
        final int sx = x;
        Consumer<double[]> drag = p -> { n.setFraction((p[0] - sx) / sw); ConfigManager.markDirty(); };
        hits.add(new Hit(x - 6, sy - 10, sw + 12, 26, null, drag, null, null));
        return y + (n.description().isBlank() ? 42 : 54);
    }

    private int drawColor(GuiGraphics g, Theme t, ColorSetting c, int x, int y, int w) {
        int h = label(g, t, c, x, y);
        int col = c.color();
        Render2D.roundedRect(g, x + w - 60, y + 3, 60, 24, 11, t.border);
        Render2D.roundedRect(g, x + w - 59, y + 4, 58, 22, 6, col);
        hits.add(new Hit(x, y, w, h, b -> { if (expandedColors.contains(c)) expandedColors.remove(c); else expandedColors.add(c); }, null, null, null));
        y += h;
        if (!expandedColors.contains(c)) return y;
        // пикер
        int ph = 150;
        Render2D.roundedRect(g, x, y, w, ph, 16, t.panel);
        Render2D.roundedOutline(g, x, y, w, ph, 16, t.border);
        float[] hsv = toHsv(c.get());
        int sq = 110, sqx = x + 12, sqy = y + 12;
        int hueColor = ColorUtil.hsv(hsv[0], 1f, 1f);
        for (int i = 0; i < sq; i += 2) {
            int cc = ColorUtil.lerp(0xFFFFFFFF, hueColor, i / (float) (sq - 1));
            g.fillGradient(sqx + i, sqy, sqx + i + 2, sqy + sq, cc, 0xFF000000);
        }
        int px = sqx + Math.round(hsv[1] * (sq - 1)), py = sqy + Math.round((1 - hsv[2]) * (sq - 1));
        Render2D.outline(g, px - 3, py - 3, 7, 7, 0xFFFFFFFF);
        Render2D.outline(g, px - 2, py - 2, 5, 5, 0xFF000000);
        Consumer<double[]> dragSv = p -> {
            float sat = clamp((float) ((p[0] - sqx) / (sq - 1)), 0, 1), val = 1 - clamp((float) ((p[1] - sqy) / (sq - 1)), 0, 1);
            c.set(ColorUtil.withAlpha(ColorUtil.hsv(hsv[0], sat, val), ColorUtil.alpha(c.get())));
            ConfigManager.markDirty();
        };
        hits.add(new Hit(sqx, sqy, sq, sq, null, dragSv, null, null));
        // оттенок
        int hx = sqx + sq + 12, hy = y + 12, hw = 14;
        for (int i = 0; i < sq; i++) g.fill(hx, hy + i, hx + hw, hy + i + 1, ColorUtil.hsv(i / (float) sq, 1f, 1f));
        int hp = hy + Math.round(hsv[0] * (sq - 1));
        Render2D.outline(g, hx - 1, hp - 1, hw + 2, 3, 0xFFFFFFFF);
        hits.add(new Hit(hx, hy, hw, sq, null, p -> {
            float hue = clamp((float) ((p[1] - hy) / (sq - 1)), 0, 0.999f);
            c.set(ColorUtil.withAlpha(ColorUtil.hsv(hue, hsv[1], hsv[2]), ColorUtil.alpha(c.get())));
            ConfigManager.markDirty();
        }, null, null));
        // альфа
        int ax = hx + hw + 10;
        if (c.hasAlpha()) {
            for (int i = 0; i < sq; i++) g.fill(ax, hy + i, ax + hw, hy + i + 1, ColorUtil.withAlpha(c.rgb() | 0xFF000000, 255 - Math.round(i / (float) sq * 255)));
            int ap = hy + Math.round((1 - ColorUtil.alpha(c.get()) / 255f) * (sq - 1));
            Render2D.outline(g, ax - 1, ap - 1, hw + 2, 3, 0xFFFFFFFF);
            hits.add(new Hit(ax, hy, hw, sq, null, p -> {
                int al = Math.round((1 - clamp((float) ((p[1] - hy) / (sq - 1)), 0, 1)) * 255);
                c.set(ColorUtil.withAlpha(c.get(), al));
                ConfigManager.markDirty();
            }, null, null));
        }
        // режимы и hex
        int bx = ax + hw + 16, by = y + 12;
        for (ColorSetting.Mode mode : ColorSetting.Mode.values()) {
            boolean sel = c.mode() == mode;
            int bw = (int) (Render2D.width(mode.title) * SMALL) + 16;
            Render2D.roundedRect(g, bx, by, bw, 20, 6, sel ? t.accent : t.panelAlt);
            Render2D.textCrisp(g, mode.title, bx + 8, by + 5, SMALL, sel ? t.onAccent() : t.text, false);
            hits.add(new Hit(bx, by, bw, 20, b -> { c.setMode(mode); ConfigManager.markDirty(); }, null, null, null));
            by += 26;
        }
        Render2D.textCrisp(g, ColorUtil.hex(c.get()), bx, by + 6, SMALL, t.textMuted, false);
        // пресеты
        int[] presets = {0xFFD97757, 0xFFE05A4F, 0xFFE8B84A, 0xFF5FB36A, 0xFF4FB3D9, 0xFF7E8ED8, 0xFFE88AA8, 0xFFFFFFFF, 0xFF2B2A28};
        int pxx = bx;
        for (int pc : presets) {
            Render2D.roundedRect(g, pxx, y + ph - 26, 14, 14, 4, pc);
            final int preset = pc;
            hits.add(new Hit(pxx, y + ph - 26, 14, 14, b -> { c.set(ColorUtil.withAlpha(preset, ColorUtil.alpha(c.get()))); ConfigManager.markDirty(); }, null, null, null));
            pxx += 18;
        }
        return y + ph + 8;
    }

    private int drawSelect(GuiGraphics g, Theme t, SelectSetting s, int x, int y, int w) {
        Render2D.textCrisp(g, s.name(), x, y + 6, TXT, t.text, false);
        int yy = y + 22;
        if (!s.description().isBlank()) { Render2D.textCrisp(g, s.description(), x, y + 21, SMALL, t.textMuted, false); yy += 14; }
        int cx = x;
        for (String o : s.options()) {
            int cw = (int) (Render2D.width(o) * SMALL) + 18;
            if (cx + cw > x + w) { cx = x; yy += 26; }
            boolean sel = s.is(o);
            Render2D.roundedRect(g, cx, yy, cw, 22, 11, sel ? t.accent : t.panel);
            if (!sel) Render2D.roundedOutline(g, cx, yy, cw, 22, 11, t.border);
            Render2D.textCrisp(g, o, cx + 9, yy + 6, SMALL, sel ? t.onAccent() : t.text, false);
            final String opt = o;
            hits.add(new Hit(cx, yy, cw, 22, b -> { s.set(opt); ConfigManager.markDirty(); }, null, null, null));
            cx += cw + 6;
        }
        return yy + 32;
    }

    private int drawMultiSelect(GuiGraphics g, Theme t, MultiSelectSetting s, int x, int y, int w) {
        Render2D.textCrisp(g, s.name(), x, y + 6, TXT, t.text, false);
        int yy = y + 22;
        if (!s.description().isBlank()) { Render2D.textCrisp(g, s.description(), x, y + 21, SMALL, t.textMuted, false); yy += 14; }
        int cx = x;
        for (String o : s.options()) {
            int cw = (int) (Render2D.width(o) * SMALL) + 18;
            if (cx + cw > x + w) { cx = x; yy += 26; }
            boolean sel = s.has(o);
            Render2D.roundedRect(g, cx, yy, cw, 22, 11, sel ? t.accentSoft : t.panel);
            Render2D.roundedOutline(g, cx, yy, cw, 22, 11, sel ? soft(t.accent) : t.border);
            Render2D.textCrisp(g, o, cx + 9, yy + 6, SMALL, t.text, false);
            final String opt = o;
            hits.add(new Hit(cx, yy, cw, 22, b -> { s.toggle(opt); ConfigManager.markDirty(); }, null, null, null));
            cx += cw + 6;
        }
        return yy + 32;
    }

    private int drawKeybind(GuiGraphics g, Theme t, KeybindSetting k, Module owner, int x, int y, int w) {
        int h = label(g, t, k, x, y);
        boolean waiting = binding == k;
        String txt = waiting ? "Нажмите клавишу…" : k.display();
        int bw = (int) (Render2D.width(txt) * SMALL) + 20;
        Render2D.roundedRect(g, x + w - bw, y + 4, bw, 22, 11, waiting ? t.accent : t.panel);
        Render2D.roundedOutline(g, x + w - bw, y + 4, bw, 22, 11, waiting ? soft(t.accent) : t.border);
        Render2D.textCrisp(g, txt, x + w - bw + 10, y + 10, SMALL, waiting ? t.onAccent() : t.text, false);
        hits.add(new Hit(x + w - bw, y + 4, bw, 22, b -> {
            if (b == GLFW.GLFW_MOUSE_BUTTON_RIGHT) { k.set(KeybindSetting.NONE); ConfigManager.markDirty(); binding = null; }
            else { binding = k; focused = null; }
        }, null, null, null));
        return y + h;
    }

    private int drawText(GuiGraphics g, Theme t, TextSetting s, int x, int y, int w) {
        Render2D.textCrisp(g, s.name(), x, y + 6, TXT, t.text, false);
        int yy = y + 22;
        if (!s.description().isBlank()) { Render2D.textCrisp(g, s.description(), x, y + 21, SMALL, t.textMuted, false); yy += 14; }
        TextField f = fieldFor(s);
        drawTextField(g, t, f, x, yy, w, 28, "");
        return yy + 36;
    }

    private int drawGroup(GuiGraphics g, Theme t, GroupSetting gr, int x, int y, int w) {
        Render2D.roundedRect(g, x, y, w, 30, 12, t.panel);
        Render2D.textCrisp(g, (gr.expanded() ? "▾  " : "▸  ") + gr.name(), x + 10, y + 9, TXT, t.text, false);
        if (!gr.description().isBlank()) Render2D.textCrisp(g, gr.description(), x + w - Render2D.width(gr.description()) * SMALL - 10, y + 10, SMALL, t.textMuted, false);
        hits.add(new Hit(x, y, w, 30, b -> gr.toggleExpanded(), null, null, null));
        y += 36;
        if (!gr.expanded()) return y;
        int startY = y;
        y = drawSettingList(g, t, gr.children(), x + 16, y, w - 16);
        g.fill(x + 4, startY, x + 6, y - 6, t.border);
        return y + 4;
    }

    private int drawButtonRow(GuiGraphics g, Theme t, String label, String button, int x, int y, int w, Runnable action) {
        Render2D.textCrisp(g, label, x, y + 6, TXT, t.text, false);
        int bw = (int) (Render2D.width(button) * SMALL) + 20;
        boolean hover = hover(x + w - bw, y + 2, bw, 24);
        Render2D.roundedRect(g, x + w - bw, y + 2, bw, 24, 11, hover ? t.accent : t.panel);
        Render2D.roundedOutline(g, x + w - bw, y + 2, bw, 24, 11, hover ? soft(t.accent) : t.border);
        Render2D.textCrisp(g, button, x + w - bw + 10, y + 9, SMALL, hover ? t.onAccent() : t.text, false);
        hits.add(new Hit(x + w - bw, y + 2, bw, 24, b -> action.run(), null, null, null));
        return y + 32;
    }

    // --- друзья / профили ------------------------------------------------------------------------------
    /** Плитка в стиле виджетов iOS: скруглённая, со своим фоном и едва заметной рамкой. */
    private void tile(GuiGraphics g, Theme t, int x, int y, int w, int h) {
        Render2D.roundedRect(g, x, y, w, h, TILE, t.panelAlt);
        Render2D.roundedOutline(g, x, y, w, h, TILE, t.border);
    }

    private void drawFriends(GuiGraphics g, Theme t) {
        int x0 = CX0, w = CX1 - CX0;
        Render2D.textCrisp(g, "Друзья", x0, CY0 + 4, HEAD, t.text, false);
        Render2D.textCrisp(g, "Друзья подсвечиваются отдельным цветом в HUD и визуалах. Ник без учёта регистра.", x0, CY0 + 30, SMALL, t.textMuted, false);
        drawTextField(g, t, friendField, x0, CY0 + 54, w - 120, 30, "Ник игрока");
        boolean hover = hover(x0 + w - 110, CY0 + 54, 110, 30);
        Render2D.roundedRect(g, x0 + w - 110, CY0 + 54, 110, 30, 12, hover ? ColorUtil.darker(t.accent, 0.9f) : t.accent);
        Render2D.textCrisp(g, "Добавить", x0 + w - 110 + 55 - Render2D.width("Добавить") * TXT / 2f, CY0 + 63, TXT, t.onAccent(), false);
        hits.add(new Hit(x0 + w - 110, CY0 + 54, 110, 30, b -> addFriend(), null, null, null));
        int y = CY0 + 100;
        List<String> names = new ArrayList<>(Friends.all());
        if (minecraft.getConnection() != null) {
            // онлайн-игроки, которых можно добавить одним кликом
            int cx = x0; int yy = y;
            Render2D.textCrisp(g, "Сейчас на сервере:", x0, yy, SMALL, t.textMuted, false);
            yy += 16;
            for (var info : minecraft.getConnection().getOnlinePlayers()) {
                String n = info.getProfile().name();
                if (minecraft.player != null && n.equals(minecraft.player.getGameProfile().name())) continue;
                int cw = (int) (Render2D.width(n) * SMALL) + 18;
                if (cx + cw > x0 + w) { cx = x0; yy += 26; }
                boolean f = Friends.contains(n);
                Render2D.roundedRect(g, cx, yy, cw, 22, 11, f ? t.accentSoft : t.panel);
                Render2D.roundedOutline(g, cx, yy, cw, 22, 11, f ? soft(t.accent) : t.border);
                Render2D.textCrisp(g, n, cx + 9, yy + 6, SMALL, t.text, false);
                hits.add(new Hit(cx, yy, cw, 22, b -> Friends.toggle(n), null, null, null));
                cx += cw + 6;
            }
            y = yy + 40;
        }
        if (names.isEmpty()) Render2D.textCrisp(g, "Список пуст", x0, y, TXT, t.textMuted, false);
        for (String n : names) {
            Render2D.roundedRect(g, x0, y, w, 36, 14, t.panel);
            Render2D.textCrisp(g, n, x0 + 14, y + 11, TXT, t.text, false);
            boolean h = hover(x0 + w - 90, y + 6, 80, 24);
            Render2D.roundedRect(g, x0 + w - 90, y + 6, 80, 24, 11, h ? t.danger : t.panelAlt);
            Render2D.textCrisp(g, "Удалить", x0 + w - 90 + 40 - Render2D.width("Удалить") * SMALL / 2f, y + 13, SMALL, h ? 0xFFFFFFFF : t.text, false);
            hits.add(new Hit(x0 + w - 90, y + 6, 80, 24, b -> Friends.remove(n), null, null, null));
            y += 42;
        }
    }

    private void addFriend() {
        if (Friends.add(friendField.text)) friendField.text = "";
    }

    private void drawProfiles(GuiGraphics g, Theme t) {
        int x0 = CX0, w = CX1 - CX0;
        Render2D.textCrisp(g, "Профили", x0, CY0 + 4, HEAD, t.text, false);
        Render2D.textCrisp(g, "Файлы config/oculusvisuals/profiles/<имя>.json. Текущий: " + ConfigManager.profile(), x0, CY0 + 30, SMALL, t.textMuted, false);
        drawTextField(g, t, profileField, x0, CY0 + 54, w - 250, 30, "Имя нового профиля");
        button(g, t, "Создать", x0 + w - 240, CY0 + 54, 115, 30, true, () -> {
            if (!profileField.text.isBlank()) { ConfigManager.saveAs(profileField.text); profileField.text = ""; }
        });
        button(g, t, "Сохранить", x0 + w - 115, CY0 + 54, 115, 30, false, ConfigManager::save);
        int y = CY0 + 100;
        for (String p : ConfigManager.profiles()) {
            boolean cur = p.equals(ConfigManager.profile());
            Render2D.roundedRect(g, x0, y, w, 36, 14, t.panel);
            if (cur) Render2D.roundedOutline(g, x0, y, w, 36, 14, soft(t.accent));
            Render2D.textCrisp(g, p + (cur ? "  •  активен" : ""), x0 + 14, y + 11, TXT, t.text, false);
            if (!cur) {
                button(g, t, "Загрузить", x0 + w - 190, y + 6, 90, 24, true, () -> ConfigManager.loadProfile(p));
                boolean h = hover(x0 + w - 90, y + 6, 80, 24);
                Render2D.roundedRect(g, x0 + w - 90, y + 6, 80, 24, 11, h ? t.danger : t.panelAlt);
                Render2D.textCrisp(g, "Удалить", x0 + w - 90 + 40 - Render2D.width("Удалить") * SMALL / 2f, y + 13, SMALL, h ? 0xFFFFFFFF : t.text, false);
                hits.add(new Hit(x0 + w - 90, y + 6, 80, 24, b -> ConfigManager.deleteProfile(p), null, null, null));
            }
            y += 42;
        }
    }

    private void button(GuiGraphics g, Theme t, String label, int x, int y, int w, int h, boolean primary, Runnable action) {
        boolean hover = hover(x, y, w, h);
        int bg = primary ? (hover ? ColorUtil.darker(t.accent, 0.9f) : t.accent) : (hover ? t.panelAlt : t.panel);
        Render2D.roundedRect(g, x, y, w, h, 12, bg);
        if (!primary) Render2D.roundedOutline(g, x, y, w, h, 12, t.border);
        Render2D.textCrisp(g, label, x + w / 2f - Render2D.width(label) * SMALL / 2f, y + h / 2f - 5, SMALL, primary ? t.onAccent() : t.text, false);
        hits.add(new Hit(x, y, w, h, b -> action.run(), null, null, null));
    }

    // --- текстовые поля -------------------------------------------------------------------------------
    private static final class TextField {
        final TextSetting setting;
        final int max;
        String text;
        TextField(TextSetting s, int max) { this.setting = s; this.max = max; this.text = s == null ? "" : s.get(); }
    }

    private final java.util.Map<TextSetting, TextField> fields = new java.util.HashMap<>();

    private TextField fieldFor(TextSetting s) {
        TextField f = fields.get(s);
        if (f == null) { f = new TextField(s, s.maxLength()); fields.put(s, f); }
        if (focused != f) f.text = s.get();
        return f;
    }

    private void drawTextField(GuiGraphics g, Theme t, TextField f, int x, int y, int w, int h, String placeholder) {
        boolean foc = focused == f;
        Gfx.rect(g, x, y, w, h, h / 2f, ColorUtil.withAlpha(0xFFFFFFFF, foc ? 30 : 18));
        Gfx.outline(g, x, y, w, h, h / 2f, 1f, foc ? ColorUtil.withAlpha(0xFFFFFFFF, 110) : ColorUtil.withAlpha(0xFFFFFFFF, 40));
        // лупа
        Gfx.ring(g, x + 18, y + h / 2f - 1, 5.5f, 1.5f, t.textMuted);
        line(g, x + 22f, y + h / 2f + 3, x + 25.5f, y + h / 2f + 6.5f, 1.6f, t.textMuted);
        String shown = f.text.isEmpty() && !foc ? placeholder : f.text;
        boolean blink = foc && (System.currentTimeMillis() / 500) % 2 == 0;
        Render2D.textCrisp(g, shown + (blink ? "|" : ""), x + 34, y + h / 2f - 4.5f * SMALL, SMALL, f.text.isEmpty() && !foc ? t.textMuted : t.text, false);
        hits.add(new Hit(x, y, w, h, b -> { focused = f; binding = null; }, null, null, null));
    }

    // --- ввод -------------------------------------------------------------------------------------------
    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        double px = (e.x() - ox) / scale, py = (e.y() - oy) / scale;
        if (binding != null) {
            if (e.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                binding.set(KeybindSetting.ofMouse(e.button()));
                ConfigManager.markDirty();
            }
            binding = null;
            if (e.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return true;
        }
        TextField prevFocus = focused;
        focused = null;
        music.blur();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!h.contains(px, py)) continue;
            if (h.onDrag != null && e.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) { active = h; h.onDrag.accept(new double[]{px, py}); return true; }
            if (h.onClick != null) { h.onClick.accept(e.button()); commitField(prevFocus); return true; }
        }
        commitField(prevFocus);
        if (px < 0 || py < 0 || px > DESIGN_W || py > DESIGN_H) onClose();
        return true;
    }

    private void commitField(TextField f) {
        if (f != null && f.setting != null && focused != f) { f.setting.set(f.text); ConfigManager.markDirty(); }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (active != null && active.onDrag != null) {
            active.onDrag.accept(new double[]{(e.x() - ox) / scale, (e.y() - oy) / scale});
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (active != null) { if (active.onRelease != null) active.onRelease.run(); active = null; return true; }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hx, double vy) {
        double px = (mx - ox) / scale, py = (my - oy) / scale;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (h.onScroll != null && h.contains(px, py)) { h.onScroll.accept(vy); return true; }
        }
        return false;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        if (binding != null) {
            if (e.key() == GLFW.GLFW_KEY_ESCAPE || e.key() == GLFW.GLFW_KEY_BACKSPACE || e.key() == GLFW.GLFW_KEY_DELETE) binding.set(KeybindSetting.NONE);
            else binding.set(e.key());
            ConfigManager.markDirty();
            binding = null;
            return true;
        }
        if (MenuState.page == MenuState.Page.MUSIC && music.keyPressed(e)) return true;
        if (focused != null) {
            if (e.key() == GLFW.GLFW_KEY_BACKSPACE && !focused.text.isEmpty()) {
                focused.text = focused.text.substring(0, focused.text.length() - 1);
                if (focused.setting != null) { focused.setting.set(focused.text); ConfigManager.markDirty(); }
                return true;
            }
            if (e.key() == GLFW.GLFW_KEY_ENTER || e.key() == GLFW.GLFW_KEY_KP_ENTER) {
                if (focused == friendField) addFriend();
                else if (focused == profileField && !profileField.text.isBlank()) { ConfigManager.saveAs(profileField.text); profileField.text = ""; }
                TextField f = focused; focused = null; commitField(f);
                return true;
            }
            if (e.key() == GLFW.GLFW_KEY_ESCAPE) { TextField f = focused; focused = null; commitField(f); return true; }
            return true;
        }
        if (e.key() == GLFW.GLFW_KEY_ESCAPE || isMenuKey(e)) {
            onClose();
            return true;
        }
        return super.keyPressed(e);
    }

    private boolean isMenuKey(KeyEvent e) {
        return milk.oculusvisuals.OculusVisualsClient.menuKey.matches(e);
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        if (MenuState.page == MenuState.Page.MUSIC && music.charTyped(e)) return true;
        if (focused == null) return false;
        String s = e.codepointAsString();
        if (focused.text.length() + s.length() <= focused.max) {
            focused.text += s;
            if (focused.setting != null) { focused.setting.set(focused.text); ConfigManager.markDirty(); }
        }
        return true;
    }

    @Override
    public void onClose() {
        if (closing) return;
        closing = true;
        open.to(0f);
        ConfigManager.save();
        ModuleRegistry.get(ThemeModule.class).onMenuClose();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean shouldCloseOnEsc() { return false; }

    // --- утилиты ------------------------------------------------------------------------------------------
    boolean hover(int x, int y, int w, int h) { return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h; }
    private static float clamp(float v, float a, float b) { return Math.max(a, Math.min(b, v)); }

    private static float[] toHsv(int argb) {
        float r = ColorUtil.red(argb) / 255f, g = ColorUtil.green(argb) / 255f, b = ColorUtil.blue(argb) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        float h = 0;
        if (d > 0) {
            if (max == r) h = ((g - b) / d) % 6; else if (max == g) h = (b - r) / d + 2; else h = (r - g) / d + 4;
            h /= 6f; if (h < 0) h += 1;
        }
        return new float[]{h, max == 0 ? 0 : d / max, max};
    }

    private static List<String> wrap(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (Render2D.width(line + " " + word) > maxChars && !line.isEmpty()) { out.add(line.toString()); line = new StringBuilder(); }
            if (!line.isEmpty()) line.append(' ');
            line.append(word);
        }
        if (!line.isEmpty()) out.add(line.toString());
        return out;
    }

    /** Мягкая обводка выделения: акцент на 45 %. */
    private static int soft(int c) { return milk.oculusvisuals.core.util.ColorUtil.withAlpha(c, Math.round(milk.oculusvisuals.core.util.ColorUtil.alpha(c) * 0.45f)); }
}
