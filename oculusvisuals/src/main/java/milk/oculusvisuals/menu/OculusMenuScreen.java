package milk.oculusvisuals.menu;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.config.ConfigManager;
import milk.oculusvisuals.core.hud.HudEditorScreen;
import milk.oculusvisuals.core.hud.HudModule;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.setting.*;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.theme.ThemeManager;
import milk.oculusvisuals.core.ui.Icons;
import milk.oculusvisuals.core.ui.Icons.Icon;
import milk.oculusvisuals.core.ui.Spring;
import milk.oculusvisuals.core.ui.TextEdit;
import milk.oculusvisuals.core.util.Anim;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Friends;
import milk.oculusvisuals.modules.client.ThemeModule;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import milk.oculusvisuals.core.util.Keys;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Главное меню. Рисуется в «дизайнерских» единицах 1120×660 и масштабируется под экран.
 * Контролы (кнопки, переключатели, слайдеры, списки, поля) — в {@link Widgets}, значки — векторные (core/ui/Icons).
 */
public class OculusMenuScreen extends Screen {
    public static final int DESIGN_W = 1120, DESIGN_H = 660;
    private static final int PAD = 14, RADIUS = 26;
    // Желаемые множители шрифта в дизайнерских единицах; в init() пересчитываются так, чтобы итоговый масштаб
    // на экране был «чистым» (кратным 0,5 и не меньше 1) — иначе текст размывается и становится нечитаемым.
    private static final float TXT_D = 1.2f, SMALL_D = 1.05f, HEAD_D = 1.7f;
    float TXT = TXT_D, SMALL = SMALL_D, HEAD = HEAD_D, LOGO = HEAD_D * 1.3f;

    record Hit(int x, int y, int w, int h, IntConsumer onClick, Consumer<double[]> onDrag, Consumer<Double> onScroll, Runnable onRelease) {
        boolean contains(double px, double py) { return px >= x && px < x + w && py >= y && py < y + h; }
    }

    final List<Hit> hits = new ArrayList<>();
    final Widgets ui = new Widgets(this);
    private Hit active;                 // удерживаемый элемент (ползунок, пикер)
    private float scale = 1f;
    private int ox, oy;                 // смещение меню на экране
    private final Anim open = new Anim(0f, 14f);
    private final Spring openSpring = Spring.bouncy(0f);
    private final Anim listScroll = new Anim(0f, 18f), settingsScroll = new Anim(0f, 18f);
    private float listMax, settingsMax;
    double mouseX, mouseY;      // в дизайнерских единицах
    private boolean mouseDown;          // левая кнопка зажата
    private double pressX, pressY;      // где её нажали (для эффекта нажатия кнопок)
    private boolean closing;

    private final TextField search = new TextField(null, 24);
    private final TextField friendField = new TextField(null, 16);
    private final TextField profileField = new TextField(null, 32);
    private TextField focused;
    private KeybindSetting binding;
    private final Set<ColorSetting> expandedColors = new HashSet<>();
    private final Screen parent;
    private final MusicPage music = new MusicPage(this);
    private final HolyWorldPage holyworld = new HolyWorldPage(this);

    public OculusMenuScreen() { this(null); }

    public OculusMenuScreen(Screen parent) {
        super(Component.literal(OculusVisuals.NAME));
        this.parent = parent;
    }

    public static OculusMenuScreen forModule(Module m) {
        MenuState.page = MenuState.Page.MODULES;
        MenuState.section = MenuState.Section.of(m);
        MenuState.selected = m.isBlocked() ? null : m;
        return new OculusMenuScreen();
    }

    /** Меню сразу на странице «HolyWorld → Сделки по API» (клавиша графика модуля HolyWorld). */
    public static OculusMenuScreen forCoins() {
        MenuState.page = MenuState.Page.HOLYWORLD;
        MenuState.hwTab = 0;
        MenuState.selected = null;
        return new OculusMenuScreen();
    }

    @Override
    protected void init() {
        // в 26.x (SDL3) символы приходят только при включённом вводе текста — иначе поиск и поля молчат
        minecraft.textInputManager().startTextInput(this);
        ModuleRegistry.get(ThemeModule.class).onMenuOpen();
        open.to(1f);
        openSpring.to(1f);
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
    // Ваниль размывает фон один раз за кадр внутри extractBackground (второй вызов blurBeforeThisStratum —
    // IllegalStateException «Can only blur once per frame»), поэтому размытие только здесь, без градиента ванили.
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float partial) {
        ThemeModule theme = ModuleRegistry.get(ThemeModule.class);
        theme.syncBlur();
        if (theme.blur() && minecraft.level != null && minecraft.options.getMenuBackgroundBlurriness() >= 1) g.blurBeforeThisStratum();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
        Gfx.reset();
        Theme t = ThemeManager.current();
        ThemeModule theme = ModuleRegistry.get(ThemeModule.class);
        float a = open.get();
        if (closing && a < 0.02f) { minecraft.gui.setScreen(parent); return; }
        g.fill(0, 0, width, height, ColorUtil.argb(Math.round(theme.dim() * a), 0, 0, 0));

        hits.clear();
        mouseX = (mx - ox) / scale;
        mouseY = (my - oy) / scale;

        // появление окна: масштаб на пружине (лёгкий перелёт), прозрачность — плавно
        float s = scale * (0.93f + 0.07f * openSpring.get());
        int cx = ox + Math.round(DESIGN_W * scale / 2f), cy = oy + Math.round(DESIGN_H * scale / 2f);
        g.pose().pushMatrix();
        g.pose().translate(cx, cy);
        g.pose().scale(s, s);
        g.pose().translate(-DESIGN_W / 2f, -DESIGN_H / 2f);

        float fadeK = Anim.easeOut(a);
        int fade = Math.round(255 * fadeK);
        drawWindow(g, t, fade);
        Gfx.pushAlpha(fadeK);
        drawHeader(g, t);
        MenuState.dropBlocked();
        drawSidebar(g, t);
        switch (MenuState.page) {
            case MODULES -> {
                if (MenuState.selected != null) drawModulePage(g, t);
                else if (MenuState.section == MenuState.Section.HOME && search.e.isEmpty()) drawHome(g, t);
                else drawGrid(g, t);
            }
            case FRIENDS -> drawFriends(g, t);
            case PROFILES -> drawProfiles(g, t);
            case MUSIC -> music.draw(g, t, CX0, CY0, CX1 - CX0, CY1 - CY0);
            case HOLYWORLD -> holyworld.draw(g, t, CX0, CY0 + 2, CX1 - CX0, CY1 - CY0 - 2);
        }
        music.drawPlayerBar(g, t, 0, DESIGN_H - PLAYER_H, DESIGN_W, PLAYER_H);
        ui.drawPopover(g, t);
        Gfx.popAlpha();
        g.pose().popMatrix();
    }

    private static int withA(int c, int a) { return ColorUtil.withAlpha(c, Math.min(ColorUtil.alpha(c), a)); }

    /** Шапка, боковая панель, нижний плеер и область содержимого раздела. */
    static final int HEADER_H = 66, SIDE_W = 206, PLAYER_H = 80;
    static final int CX0 = SIDE_W, CY0 = HEADER_H, CX1 = DESIGN_W - 18, CY1 = DESIGN_H - PLAYER_H - 8;
    private double bubbleTime;

    /** Стеклянное окно: полупрозрачная заливка поверх размытого мира, мягкие блики, светлая кромка. */
    private void drawWindow(GuiGraphicsExtractor g, Theme t, int fade) {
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


    /** Стеклянная панель: заливка белым 4–6 %, светлая кромка, едва заметный блик сверху. */
    void glassPanel(GuiGraphicsExtractor g, Theme t, float x, float y, float w, float h, float r, float hover) {
        if (!t.glass()) {
            Gfx.rect(g, x, y, w, h, r, ColorUtil.lerp(t.panel, t.panelAlt, hover));
            Gfx.outline(g, x, y, w, h, r, 1f, t.border);
            return;
        }
        Gfx.gradient(g, x, y, w, h, r, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(16 + 10 * hover)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(12 + 10 * hover)),
                ColorUtil.withAlpha(0xFFFFFFFF, Math.round(7 + 8 * hover)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(9 + 8 * hover)));
        Gfx.shape(g, x + 1, y + 1, w - 2, Math.min(h * 0.5f, 40), r - 1, r - 1, 0, 0,
                ColorUtil.withAlpha(0xFFFFFFFF, Math.round(10 + 8 * hover)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(6 + 6 * hover)), 0, 0, 0, 0);
        Gfx.outline(g, x, y, w, h, r, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(26 + 22 * hover)));
    }

    // --- шапка: логотип-кубик, поле (поиск модулей или ссылка на музыку), свернуть / развернуть / закрыть --------
    private boolean maximized;

    private void drawHeader(GuiGraphicsExtractor g, Theme t) {
        int lx = 24, ly = 14;
        cube(g, lx + 19, ly + 20, 15, t);
        Render2D.textCrisp(g, "OculusVisuals", lx + 46, ly + 6, TXT * 1.35f, t.text, false);
        Render2D.textCrisp(g, "v" + OculusVisuals.version(), lx + 46, ly + 24, SMALL * 0.95f, t.textMuted, false);

        int fx = CX0, fh = 36, fy = (HEADER_H - fh) / 2 + 2, fw = DESIGN_W - 24 - 3 * 34 - 24 - fx;
        if (MenuState.page == MenuState.Page.MUSIC) {
            // «‹ Назад» — справа в шапке, поле ссылки чуть короче
            float bw = backChipWidth();
            music.drawLinkBar(g, t, fx, fy, Math.round(fw - bw - 12), fh);
            backChip(g, t, "musicback", fx + fw, fy + (fh - 26) / 2f, this::goHome);
        } else if (MenuState.page == MenuState.Page.MODULES)
            ui.field(g, t, search.e, focused == search, fx, fy, Math.min(fw, 460), fh, "Поиск модулей…", Icon.SEARCH,
                    () -> focus(search), () -> listScroll.snap(0));
        else {
            String title = MenuState.page == MenuState.Page.FRIENDS ? "Друзья" : MenuState.page == MenuState.Page.PROFILES ? "Профили" : "HolyWorld";
            Render2D.textCrisp(g, title, fx, fy + fh / 2f - 4.5f * HEAD * 0.8f, HEAD * 0.8f, t.text, false);
        }

        // свернуть / развернуть / закрыть — в стеклянной «таблетке»
        int bs = 30, gap = 4, pw = bs * 3 + gap * 2 + 10, px = DESIGN_W - 22 - pw, py = (HEADER_H - bs) / 2 - 2;
        glassPanel(g, t, px, py - 4, pw, bs + 8, (bs + 8) / 2f, 0);
        int bx = px + 5;
        ui.iconButton(g, t, "hmin", Icon.MINUS, bx, py, bs, bs, false, false, this::onClose);
        ui.iconButton(g, t, "hmax", maximized ? Icon.LAYERS : Icon.SQUARE, bx + bs + gap, py, bs, bs, false, false, () -> { maximized = !maximized; init(); });
        // закрыть: при наведении — красный круг, как у системных окон
        float cxb = bx + 2 * (bs + gap);
        float hc = ui.hover("hclose", cxb, py, bs, bs), pc = ui.press("hclose", cxb, py, bs, bs);
        ui.pushPress(g, cxb, py, bs, bs, pc);
        if (hc > 0.01f) {
            Gfx.circle(g, cxb + bs / 2f, py + bs / 2f, bs / 2f, ColorUtil.withAlpha(t.danger, Math.round(220 * hc)));
            Gfx.shape(g, cxb + 3, py + 2, bs - 6, bs * 0.45f, bs / 2f, bs / 2f, 4, 4, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(50 * hc)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(50 * hc)), 0, 0, 0, 0);
        }
        Icons.draw(g, Icon.CLOSE, cxb + bs / 2f, py + bs / 2f, 15, ColorUtil.lerp(ColorUtil.withAlpha(t.text, 215), 0xFFFFFFFF, hc));
        ui.pop(g);
        hits.add(new Hit(Math.round(cxb), py, bs, bs, b -> onClose(), null, null, null));
    }

    /** Параллелограмм: единичный квадрат в осях (ax, ay) от точки (ox, oy). */
    private static void face(GuiGraphicsExtractor g, float ox, float oy, float axx, float axy, float ayx, float ayy, int color) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.mul(new org.joml.Matrix3x2f(axx, axy, ayx, ayy, ox, oy));
        Gfx.rect(g, 0, 0, 1, 1, 0.06f, color);
        pose.popMatrix();
    }

    /** Изометрический кубик-логотип: три грани разной яркости. */
    private void cube(GuiGraphicsExtractor g, float cx, float cy, float s, Theme t) {
        int top = 0xFFF4F4F7, left = 0xFFB9B9C2, right = 0xFF7E7E88;
        if (!t.glass()) { top = ColorUtil.lerp(t.accent, 0xFFFFFFFF, 0.4f); left = t.accent; right = ColorUtil.darker(t.accent, 0.7f); }
        face(g, cx, cy - s, s, s / 2, -s, s / 2, top);          // верх: от верхней вершины к правой и левой
        face(g, cx - s, cy - s / 2, s, s / 2, 0, s, left);      // левая грань
        face(g, cx, cy, s, -s / 2, 0, s, right);                // правая грань
    }


    // --- боковая панель разделов ------------------------------------------------------------------------
    // Выделение — одна стеклянная «таблетка», которая переезжает к выбранному пункту на пружине.
    private final Spring pillY = new Spring(-1f, 300f, 26f), pillH = Spring.snappy(38f), pillA = Spring.snappy(0f);
    private float pillTargetY, pillTargetH;
    private boolean pillSeen;

    private void drawSidebar(GuiGraphicsExtractor g, Theme t) {
        int x = 14, w = SIDE_W - 14 - 26, ih = 38, y = HEADER_H + 8;
        float pa = Anim.clamp01(pillA.get()), py = pillY.get(), ph = pillH.get();
        if (pa > 0.01f) {
            Gfx.pushAlpha(pa);
            if (t.glass()) ui.glass(g, t, x, py, w, ph, ph / 2f, 0.3f, 0, 1f);
            else Gfx.rect(g, x, py, w, ph, ph / 2f, ColorUtil.withAlpha(t.accent, 70));
            Gfx.popAlpha();
        }
        pillSeen = false;
        // разделы с модулями — карточками на главной; здесь только «Главная» и «Настройки».
        // «Главная» подсвечена и внутри раздела, открытого с главной, и на странице «Музыка».
        boolean settings = MenuState.page == MenuState.Page.MODULES && MenuState.section == MenuState.Section.SETTINGS;
        boolean home = MenuState.page == MenuState.Page.MUSIC || MenuState.page == MenuState.Page.HOLYWORLD || (MenuState.page == MenuState.Page.MODULES && !settings);
        y = sideItem(g, t, "sHOME", Icon.HOME, "Главная", x, y, w, ih, home, this::goHome);
        y = sideItem(g, t, "sSETTINGS", Icon.GEAR, "Настройки", x, y, w, ih, settings, () -> openSection(MenuState.Section.SETTINGS));
        y += 10;
        ui.divider(g, t, x + 8, y, w - 16);
        y += 10;
        y = sideItem(g, t, "sfriends", Icon.USERS, "Друзья", x, y, w, 32, MenuState.page == MenuState.Page.FRIENDS, () -> MenuState.page = MenuState.Page.FRIENDS);
        y = sideItem(g, t, "sprof", Icon.FOLDER, "Профили", x, y, w, 32, MenuState.page == MenuState.Page.PROFILES, () -> MenuState.page = MenuState.Page.PROFILES);
        sideItem(g, t, "shud", Icon.PENCIL, "Редактор HUD", x, y, w, 32, false, this::openHudEditor);
        if (pillSeen) {
            if (pillY.target() < 0) { pillY.snap(pillTargetY); pillH.snap(pillTargetH); }
            pillY.to(pillTargetY);
            pillH.to(pillTargetH);
            pillA.to(1f);
        } else pillA.to(0f);
    }

    /** На главную: карточки разделов, поиск сброшен. */
    void goHome() {
        MenuState.page = MenuState.Page.MODULES;
        MenuState.section = MenuState.Section.HOME;
        MenuState.selected = null;
        search.e.clear();
        listScroll.snap(0);
    }

    /** Открыть раздел со списком модулей (с главной или из бокового меню). */
    private void openSection(MenuState.Section sec) {
        MenuState.page = MenuState.Page.MODULES;
        if (MenuState.section != sec || MenuState.selected != null) listScroll.snap(0);
        MenuState.section = sec;
        MenuState.selected = null;
        search.e.clear();
    }

    private void openModule(Module m) {
        MenuState.page = MenuState.Page.MODULES;
        MenuState.selected = m;
        settingsScroll.snap(0);
    }

    private void openHudEditor() { minecraft.gui.setScreen(new HudEditorScreen(this)); }

    private int sideItem(GuiGraphicsExtractor g, Theme t, String id, Icon icon, String label, int x, int y, int w, int h, boolean sel, Runnable action) {
        float hv = ui.hover(id, x, y, w, h), pr = ui.press(id, x, y, w, h);
        float sp = Anim.clamp01(ui.spring(id + "sel", sel ? 1 : 0, 0).to(sel ? 1 : 0).get());
        if (sel) { pillSeen = true; pillTargetY = y; pillTargetH = h; }
        if (hv > 0.01f && sp < 0.99f) Gfx.rect(g, x, y, w, h, h / 2f, ColorUtil.withAlpha(t.glass() ? 0xFFFFFFFF : t.text, Math.round(14 * hv * (1 - sp))));
        ui.pushPress(g, x, y, w, h, pr);
        int col = ColorUtil.lerp(ColorUtil.lerp(t.textMuted, t.text, hv), t.glass() ? 0xFFFFFFFF : t.text, sp);
        Icons.draw(g, icon, x + 24, y + h / 2f, 16, col);
        Render2D.textCrisp(g, label, x + 44, y + h / 2f - 4.5f * TXT, TXT, col, false);
        ui.pop(g);
        hits.add(new Hit(x, y, w, h, b -> action.run(), null, null, null));
        return y + h + 6;
    }

    /** Гладкая линия со скруглёнными концами (шейдер фигур). */
    static void line(GuiGraphicsExtractor g, float x1, float y1, float x2, float y2, float thick, int color) {
        Gfx.line(g, x1, y1, x2, y2, thick, color);
    }

    private List<Module> visibleModules() {
        List<Module> out = new ArrayList<>();
        String q = search.text().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return MenuState.section.modules();
        }
        // запрещённые сервером модули не находятся и поиском (Feature Control)
        for (Module m : ModuleRegistry.visible())
            if (m.displayName().toLowerCase(Locale.ROOT).contains(q) || m.id().toLowerCase(Locale.ROOT).contains(q) || m.title().toLowerCase(Locale.ROOT).contains(q)) out.add(m);
        return out;
    }


    // --- модули: панель-список карточек + правая панель «Стиль интерфейса» -------------------------------
    static final int RIGHT_W = 330;

    private static Icon moduleIcon(Module m) {
        if (m.holyWorld()) return Icon.CROWN;
        return switch (m.category()) {
            case HUD -> Icon.MONITOR;
            case VISUALS -> Icon.SPARKLES;
            case PARTICLES -> Icon.PARTICLES;
            case WORLD -> Icon.CLOUD;
            case OTHER -> Icon.LAYERS;
            case CLIENT -> Icon.GEAR;
        };
    }

    private void drawGrid(GuiGraphicsExtractor g, Theme t) {
        List<Module> mods = visibleModules();
        int px = CX0, py = CY0 + 2, pw = CX1 - CX0 - RIGHT_W - 16, ph = CY1 - py;
        glassPanel(g, t, px, py, pw, ph, 22, 0);
        // заголовок раздела
        int hx = px + 18, hy = py + 18, hs = 46;
        glassPanel(g, t, hx, hy, hs, hs, 14, 0.6f);
        Icon icon = search.e.isEmpty() ? MenuState.section.icon : Icon.SEARCH;
        Icons.draw(g, icon, hx + hs / 2f, hy + hs / 2f, 22, t.text);
        String title = search.e.isEmpty() ? MenuState.section.title : "Поиск";
        Render2D.textCrisp(g, title, hx + hs + 14, hy + 5, HEAD * 0.95f, t.text, false);
        String sub = search.e.isEmpty() ? MenuState.section.subtitle : mods.size() + " найдено";
        Render2D.textCrisp(g, sub, hx + hs + 14, hy + 28, SMALL, t.textMuted, false);
        // справа в заголовке — «‹ Назад» на главную (из раздела, «Настроек» и поиска)
        backChip(g, t, "secback", px + pw - 18, hy + 10, this::goHome);

        int x0 = px + 14, top = hy + hs + 12, bottom = py + ph - 6, w = pw - 28, rowH = 58, rowGap = 8;
        listMax = Math.max(0, mods.size() * (rowH + rowGap) - rowGap - (bottom - top) + 16);
        float sc = listScroll.get();
        // список растворяется у краёв панели, а не режется по линейке
        Render2D.scissor(g, px, top, pw, bottom - top);
        Gfx.pushClip(g, px, top, pw, bottom - top, 18, Math.min(18, sc), Math.min(22, listMax - sc));
        if (mods.isEmpty()) {
            String e = "Ничего не найдено";
            Icons.draw(g, Icon.SEARCH, px + pw / 2f, top + 50, 28, ColorUtil.withAlpha(t.textMuted, 150));
            Render2D.textCrisp(g, e, px + pw / 2f - Render2D.widthF(e) * TXT / 2f, top + 76, TXT, t.textMuted, false);
        }
        boolean inView = mouseY >= top && mouseY < bottom;
        for (int i = 0; i < mods.size(); i++) {
            Module m = mods.get(i);
            int x = x0, y = top + 6 + i * (rowH + rowGap) - Math.round(sc);
            if (y + rowH < top || y > bottom) continue;
            boolean on = m.isEnabled();
            float hv = inView ? ui.hover("row" + m.id(), x, y, w, rowH) : 0;
            float pr = inView ? ui.press("row" + m.id(), x, y, w - 74, rowH) : 0;
            float en = Anim.clamp01(ui.spring(m, on ? 1 : 0, 0).to(on ? 1 : 0).get());
            ui.pushPress(g, x, y, w, rowH, pr * 0.5f);
            glassPanel(g, t, x, y, w, rowH, 16, hv * 0.8f + en * 0.25f);
            // значок в стеклянной плитке; у включённого модуля плитка светлее
            int tile = 36, tx0 = x + 12, ty0 = y + (rowH - tile) / 2;
            if (t.glass()) Gfx.gradient(g, tx0, ty0, tile, tile, 11, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(26 + 40 * en)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(20 + 30 * en)),
                    ColorUtil.withAlpha(0xFFFFFFFF, Math.round(10 + 20 * en)), ColorUtil.withAlpha(0xFFFFFFFF, Math.round(14 + 20 * en)));
            else Gfx.rect(g, tx0, ty0, tile, tile, 11, ColorUtil.lerp(t.panelAlt, ColorUtil.withAlpha(t.accent, 0x60), en));
            Gfx.outline(g, tx0, ty0, tile, tile, 11, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(30 + 40 * en)));
            Icons.draw(g, moduleIcon(m), tx0 + tile / 2f, ty0 + tile / 2f, 17, ColorUtil.lerp(t.textMuted, t.text, Math.max(en, hv)));
            int tx = x + 60, room = w - 60 - 80;
            String name = Render2D.trim(m.displayName(), (int) (room / (TXT * 1.08f)));
            Render2D.textCrisp(g, name, tx, y + 13, TXT * 1.08f, t.text, false);
            String d = m.description() == null || m.description().isBlank() ? m.title() : m.description();
            Render2D.textCrisp(g, Render2D.trim(d, (int) (room / SMALL)), tx, y + 33, SMALL, t.textMuted, false);
            if (m.bind.isBound()) {
                String k = m.bind.display();
                float kx = tx + Render2D.widthF(name) * TXT * 1.08f + 8, kw = Render2D.widthF(k) * SMALL * 0.9f + 12;
                Gfx.rect(g, kx, y + 12, kw, 15, 5, ColorUtil.withAlpha(0xFFFFFFFF, 18));
                Gfx.outline(g, kx, y + 12, kw, 15, 5, 1f, ColorUtil.withAlpha(0xFFFFFFFF, 30));
                Render2D.textCrisp(g, k, kx + 6, y + 19.5f - 4.5f * SMALL * 0.9f, SMALL * 0.9f, t.textMuted, false);
            }
            ui.pop(g);
            final Module mod = m;
            if (m.alwaysOn()) {
                // служебный модуль (тема) не выключается — вместо переключателя стрелка «открыть»
                Icons.draw(g, Icon.CHEVRON_RIGHT, x + w - 30 + 3 * hv, y + rowH / 2f, 12, 2f, ColorUtil.withAlpha(t.text, Math.round(120 + 135 * hv)));
                hits.add(new Hit(x, y, w, rowH, b -> openModule(mod), null, null, null));
            } else {
                ui.toggle(g, t, m, x + w - 64, y + rowH / 2f - 13, 50, 26, on, x + w - 74, y, 74, rowH);
                hits.add(new Hit(x + w - 74, y, 74, rowH, b -> mod.toggle(), null, null, null));
                hits.add(new Hit(x, y, w - 74, rowH, b -> {
                    if (b == Keys.MOUSE_RIGHT) mod.toggle();
                    else openModule(mod);
                }, null, null, null));
            }
        }
        Gfx.popClip();
        Render2D.unscissor(g);
        hits.add(new Hit(px, top, pw, bottom - top, null, null, d -> listScroll.to(clamp(listScroll.target() - d.floatValue() * 40, 0, listMax)), null));
        ui.scrollbar(g, t, "list", px + pw - 8, top + 6, bottom - top - 12, sc, listMax, v -> listScroll.snap((float) v));

        drawStylePanel(g, t, CX1 - RIGHT_W, py, RIGHT_W, ph);
    }

    // --- главная: карточки разделов ----------------------------------------------------------------------
    /** Карточка-ссылка на главной: раздел со списком модулей или страница «Музыка» (section == null). */
    private record HomeCard(String id, String title, String desc, Icon icon, int tint, MenuState.Section section) {}

    private static final HomeCard[] HOME_CARDS = {
            new HomeCard("visuals", "Визуалы", "Крылья, плащи, руки, предметы и эффекты удара", Icon.SPARKLES, 0xFFA78BFA, MenuState.Section.VISUALS),
            new HomeCard("interface", "Интерфейс", "HUD, остров, бронька, боссбары и уведомления", Icon.MONITOR, 0xFF60A5FA, MenuState.Section.INTERFACE),
            new HomeCard("effects", "Эффекты", "Частицы вокруг, при ударе, тотемы и свечение", Icon.PARTICLES, 0xFFF472B6, MenuState.Section.EFFECTS),
            new HomeCard("sky", "Небо", "Погода, время, звёзды, сезоны и шейдеры мира", Icon.CLOUD, 0xFF7DD3FC, MenuState.Section.SKY),
            new HomeCard("music", "Музыка", "Треки, радио и плейлисты прямо в игре", Icon.NOTE, 0xFF34D399, null),
            new HomeCard("holyworld", "HolyWorld", "Сделки по API с графиком, события и голосования сервера", Icon.CROWN, 0xFFFBBF24, MenuState.Section.HOLYWORLD),
    };

    private void drawHome(GuiGraphicsExtractor g, Theme t) {
        int px = CX0, py = CY0 + 2, pw = CX1 - CX0 - RIGHT_W - 16, ph = CY1 - py;
        glassPanel(g, t, px, py, pw, ph, 22, 0);
        int hx = px + 18, hy = py + 18, hs = 46;
        glassPanel(g, t, hx, hy, hs, hs, 14, 0.6f);
        Icons.draw(g, Icon.HOME, hx + hs / 2f, hy + hs / 2f, 22, t.text);
        Render2D.textCrisp(g, "Главная", hx + hs + 14, hy + 5, HEAD * 0.95f, t.text, false);
        Render2D.textCrisp(g, MenuState.Section.HOME.subtitle, hx + hs + 14, hy + 28, SMALL, t.textMuted, false);
        // справа в заголовке — сколько модулей включено всего (запрещённые сервером не считаем)
        int total = 0, on = 0;
        for (Module m : ModuleRegistry.visible()) { total++; if (m.isEnabled()) on++; }
        String stat = on + " из " + total + " включено";
        float sw = Render2D.widthF(stat) * SMALL + 30, sx = px + pw - 18 - sw;
        Gfx.rect(g, sx, hy + 11, sw, 24, 12, t.glass() ? 0x16FFFFFF : t.panelAlt);
        Gfx.circle(g, sx + 13, hy + 23, 3, on > 0 ? 0xFF5FD38A : ColorUtil.withAlpha(t.textMuted, 160));
        Render2D.textCrisp(g, stat, sx + 22, hy + 23 - 4.5f * SMALL, SMALL, t.textMuted, false);

        // карточки: раздел без единого разрешённого модуля (сервер всё запретил) не показываем
        List<HomeCard> cards = new ArrayList<>();
        for (HomeCard c : HOME_CARDS) if (c.section == null || !c.section.modules().isEmpty()) cards.add(c);
        int gap = 12, top = hy + hs + 16, cols = 2, rows = Math.max(1, (cards.size() + cols - 1) / cols);
        int cw = (pw - 28 - gap * (cols - 1)) / cols, chh = Math.min(140, (py + ph - 14 - top - gap * (rows - 1)) / rows);
        for (int i = 0; i < cards.size(); i++) {
            int cx = px + 14 + (i % cols) * (cw + gap), cy = top + (i / cols) * (chh + gap);
            homeCard(g, t, cards.get(i), cx, cy, cw, chh);
        }
        drawStylePanel(g, t, CX1 - RIGHT_W, py, RIGHT_W, ph);
    }

    private void homeCard(GuiGraphicsExtractor g, Theme t, HomeCard c, int x, int y, int w, int h) {
        float hv = ui.hover("home" + c.id, x, y, w, h), pr = ui.press("home" + c.id, x, y, w, h);
        float lift = 2.5f * hv * (1 - pr);
        int tint = c.tint;
        ui.pushPress(g, x, y, w, h, pr * 0.6f);
        g.pose().pushMatrix();
        g.pose().translate(0, -lift);
        Gfx.shadow(g, x, y + 4 + lift, w, h, 18, 10 + 6 * hv, ColorUtil.withAlpha(0xFF000000, Math.round(50 + 30 * hv)));
        glassPanel(g, t, x, y, w, h, 18, 0.35f + 0.65f * hv);
        // цветное свечение из угла карточки: при наведении ярче и больше
        Render2D.scissor(g, x, y, w, h);
        Gfx.pushClip(g, x, y, w, h, 18, 0, 0);
        float gr = 70 + 18 * hv;
        Gfx.shadow(g, x + w - gr * 1.1f, y - gr * 0.5f, gr * 1.6f, gr * 1.3f, gr * 0.65f, gr * 0.7f, ColorUtil.withAlpha(tint, Math.round(34 + 40 * hv)));
        Gfx.gradient(g, x, y, w, h, 18, ColorUtil.withAlpha(tint, Math.round(10 + 10 * hv)), ColorUtil.withAlpha(tint, Math.round(22 + 18 * hv)), 0, 0);
        Gfx.popClip();
        Render2D.unscissor(g);
        Gfx.outline(g, x, y, w, h, 18, 1f, ColorUtil.withAlpha(ColorUtil.lerp(0xFFFFFFFF, tint, 0.4f * hv), Math.round(30 + 60 * hv)));
        // значок в плитке с оттенком раздела
        int tile = 46, tx = x + 16, ty = y + 16;
        Gfx.shadow(g, tx, ty + 3, tile, tile, 14, 8, ColorUtil.withAlpha(tint, Math.round(40 + 40 * hv)));
        Gfx.gradient(g, tx, ty, tile, tile, 14, ColorUtil.lerp(tint, 0xFFFFFFFF, 0.25f), tint, ColorUtil.darker(tint, 0.7f), ColorUtil.darker(tint, 0.85f));
        Gfx.shape(g, tx + 1, ty + 1, tile - 2, tile * 0.45f, 13, 13, 4, 4, 0x50FFFFFF, 0x40FFFFFF, 0, 0, 0, 0);
        Gfx.outline(g, tx, ty, tile, tile, 14, 1f, 0x40FFFFFF);
        Icons.draw(g, c.icon, tx + tile / 2f, ty + tile / 2f, 23, 1.8f, 0xFFFFFFFF);
        // число модулей (или что играет) — таблетка справа сверху
        String badge;
        if (c.section != null) {
            List<Module> mods = c.section.modules();
            int on = 0;
            for (Module m : mods) if (m.isEnabled()) on++;
            badge = on > 0 ? on + " / " + mods.size() + " вкл." : mods.size() + " " + plural(mods.size(), "модуль", "модуля", "модулей");
        } else badge = milk.oculusvisuals.music.MusicPlayer.get().isPlaying() ? "играет" : "плеер";
        float bw = Render2D.widthF(badge) * SMALL * 0.95f + 18, bx = x + w - 14 - bw;
        Gfx.rect(g, bx, y + 16, bw, 20, 10, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(16 + 10 * hv)));
        Render2D.textCrisp(g, badge, bx + 9, y + 26 - 4.5f * SMALL * 0.95f, SMALL * 0.95f, t.text, false);
        // название, описание, «Открыть →»
        float ny = ty + tile + 12;
        Render2D.textCrisp(g, c.title, x + 16, ny, HEAD * 0.82f, t.text, false);
        String desc = c.desc;
        if (c.section == null) {
            var tr = milk.oculusvisuals.music.MusicPlayer.get().display();
            if (tr != null && tr.title() != null && !tr.title().isBlank()) desc = "Сейчас: " + tr.title();
        }
        float room = w - 32;
        List<String> lines = wrap(desc, (int) (room / SMALL));
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            String ln = i == 1 && lines.size() > 2 ? Render2D.trim(lines.get(1) + "…", (int) (room / SMALL)) : lines.get(i);
            if (ny + 24 + i * 13 + 10 < y + h - 4) Render2D.textCrisp(g, ln, x + 16, ny + 24 + i * 13, SMALL, t.textMuted, false);
        }
        Icons.draw(g, Icon.ARROW_RIGHT, x + w - 24 + 4 * hv, ny + 4.5f * HEAD * 0.82f, 14, ColorUtil.withAlpha(t.text, Math.round(90 + 165 * hv)));
        g.pose().popMatrix();
        ui.pop(g);
        hits.add(new Hit(x, y, w, h, b -> {
            if (c.section == null) { MenuState.page = MenuState.Page.MUSIC; return; }
            // HolyWorld — своя страница: «Сделки по API» (график) и «Настройки модуля»
            if (c.section == MenuState.Section.HOLYWORLD) { openHolyWorld(); return; }
            openSection(c.section);
        }, null, null, null));
    }

    private static String plural(int n, String one, String few, String many) {
        int m10 = n % 10, m100 = n % 100;
        if (m10 == 1 && m100 != 11) return one;
        if (m10 >= 2 && m10 <= 4 && (m100 < 12 || m100 > 14)) return few;
        return many;
    }

    private void openHolyWorld() {
        MenuState.page = MenuState.Page.HOLYWORLD;
        MenuState.selected = null;
        MenuState.hwTab = 0;
        search.e.clear();
        settingsScroll.snap(0);
    }

    float backChipWidth() { return Render2D.widthF("Назад") * SMALL + 36; }

    /** Единая кнопка «‹ Назад» в правой части заголовка панели (прижата правым краем к right). */
    void backChip(GuiGraphicsExtractor g, Theme t, String id, float right, float y, Runnable action) {
        String label = "Назад";
        float bw = backChipWidth(), bh = 26, x = right - bw;
        float hb = ui.hover(id, x, y, bw, bh), pb = ui.press(id, x, y, bw, bh);
        ui.pushPress(g, x, y, bw, bh, pb);
        ui.glass(g, t, x, y, bw, bh, bh / 2, hb, pb, 0);
        Icons.draw(g, Icon.CHEVRON_LEFT, x + 14 - 2 * hb, y + bh / 2, 10, 2f, t.text);
        Render2D.textCrisp(g, label, x + 25, y + bh / 2 - 4.5f * SMALL, SMALL, t.text, false);
        ui.pop(g);
        hits.add(new Hit(Math.round(x), Math.round(y), Math.round(bw), Math.round(bh), b -> action.run(), null, null, null));
    }

    // --- правая панель: предпросмотр, стиль интерфейса, цвет акцента, окно ---------------------------------
    private static final int[] ACCENTS = {0, 0xFF8B5CF6, 0xFFEC4899, 0xFF60A5FA, 0xFF34D399, 0xFFF59E0B};

    private void drawStylePanel(GuiGraphicsExtractor g, Theme t, int x, int y, int w, int h) {
        glassPanel(g, t, x, y, w, h, 22, 0);
        ThemeModule tm = ModuleRegistry.get(ThemeModule.class);
        // предпросмотр: уменьшенное окно в текущей теме, клик — редактор HUD
        int cx = x + 16, cw = w - 32, cy = y + 16, ch = 136;
        float hp = ui.hover("preview", cx, cy, cw, ch), pp = ui.press("preview", cx, cy, cw, ch);
        ui.pushPress(g, cx, cy, cw, ch, pp * 0.6f);
        Gfx.shadow(g, cx, cy + 3, cw, ch, 16, 10, 0x50000000);
        Gfx.gradient(g, cx, cy, cw, ch, 16, 0xFF26262C, 0xFF1A1A1F, 0xFF0E0E11, 0xFF16161A);
        miniWindow(g, t, cx + 16, cy + 14, cw - 32, ch - 44);
        Gfx.outline(g, cx, cy, cw, ch, 16, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(40 + 40 * hp)));
        Gfx.circle(g, cx + 22, cy + ch - 18, 10, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(36 + 40 * hp)));
        Icons.draw(g, Icon.PENCIL, cx + 22, cy + ch - 18, 11, 0xFFFFFFFF);
        Render2D.textCrisp(g, "Редактор HUD", cx + 40, cy + ch - 18 - 4.5f * SMALL, SMALL, t.text, false);
        Icons.draw(g, Icon.ARROW_RIGHT, cx + cw - 20 + 3 * hp, cy + ch - 18, 11, ColorUtil.withAlpha(t.text, Math.round(120 + 135 * hp)));
        ui.pop(g);
        hits.add(new Hit(cx, cy, cw, ch, b -> openHudEditor(), null, null, null));
        // модуль «Тема» запрещён сервером (Feature Control) — его настроек здесь тоже нет
        if (tm.isBlocked()) return;

        // стиль интерфейса
        int sy = cy + ch + 16;
        ui.heading(g, t, Icon.LAYERS, "Стиль интерфейса", cx, sy);
        String[][] styles = {{Theme.GLASS.name(), "Liquid Glass"}, {Theme.MONO.name(), "Монохром"}, {Theme.BLACK.name(), "Классика"}};
        Theme curTheme = Theme.byName(tm.themeName());
        int tw = (cw - 16) / 3, ty = sy + 20, th = 70;
        for (int i = 0; i < styles.length; i++) {
            int tx = cx + i * (tw + 8);
            Theme preview = Theme.byName(styles[i][0]);
            boolean sel = curTheme == preview;
            float hv = ui.hover("style" + i, tx, ty, tw, th), pr = ui.press("style" + i, tx, ty, tw, th);
            float sl = Anim.clamp01(ui.spring("stylesel" + i, sel ? 1 : 0, 0).to(sel ? 1 : 0).get());
            int a = preview.background | 0xFF000000;
            ui.pushPress(g, tx, ty, tw, th, pr);
            Gfx.shadow(g, tx, ty + 2, tw, th, 14, 6, ColorUtil.withAlpha(0xFF000000, Math.round(40 + 30 * sl)));
            Gfx.gradient(g, tx, ty, tw, th, 14, ColorUtil.lerp(a, 0xFFFFFFFF, i == 0 ? 0.28f : 0.08f), ColorUtil.lerp(a, 0xFFFFFFFF, 0.04f), a, a);
            if (i == 0) Gfx.shadow(g, tx + tw * 0.2f, ty + th * 0.25f, tw * 0.6f, th * 0.35f, 12, 10, 0x30FFFFFF);
            Gfx.rect(g, tx + 10, ty + 12, tw * 0.45f, 5, 2.5f, ColorUtil.withAlpha(preview.text, 120));
            Gfx.rect(g, tx + 10, ty + 22, tw * 0.3f, 5, 2.5f, ColorUtil.withAlpha(preview.accent, 200));
            Gfx.outline(g, tx, ty, tw, th, 14, 1f + 0.6f * sl, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(34 + 50 * hv + 140 * sl)));
            if (sl > 0.01f) {
                Gfx.circle(g, tx + tw - 13, ty + 13, 7 * sl, 0xF0FFFFFF);
                Icons.draw(g, Icon.CHECK, tx + tw - 13, ty + 13, 9 * sl, 2.4f, 0xFF16161A);
            }
            String lbl = styles[i][1];
            Render2D.textCrisp(g, lbl, tx + tw / 2f - Render2D.widthF(lbl) * SMALL / 2f, ty + th - 18, SMALL, ColorUtil.lerp(t.textMuted, t.text, Math.max(sl, hv)), false);
            ui.pop(g);
            final String name = styles[i][0];
            hits.add(new Hit(tx, ty, tw, th, b -> { tm.setTheme(name); ConfigManager.markDirty(); }, null, null, null));
        }

        // цвет акцента
        int ay = ty + th + 16;
        ui.heading(g, t, Icon.DROP, "Цвет акцента", cx, ay);
        int r = 15, gap = (cw - (ACCENTS.length + 1) * r * 2) / ACCENTS.length, axx = cx + r, ayy = ay + 20 + r;
        Integer cur = tm.accentOverride();
        for (int i = 0; i <= ACCENTS.length; i++) {
            float ccx = axx + i * (r * 2 + gap);
            if (i == ACCENTS.length) {
                // «+» — свой цвет: страница модуля «Тема» с пикером акцента
                ui.iconButton(g, t, "accmore", Icon.PLUS, ccx - r, ayy - r, r * 2, r * 2, true, false, () -> openModule(tm));
                continue;
            }
            float hv = ui.hover("acc" + i, ccx - r, ayy - r, r * 2, r * 2), pr = ui.press("acc" + i, ccx - r, ayy - r, r * 2, r * 2);
            int col = ACCENTS[i] == 0 ? 0xFFF2F2F5 : ACCENTS[i];
            boolean sel = ACCENTS[i] == 0 ? cur == null : cur != null && (cur & 0xFFFFFF) == (ACCENTS[i] & 0xFFFFFF);
            float sl = ui.spring("accsel" + i, sel ? 1 : 0, 1).to(sel ? 1 : 0).get();
            float rr = r * (1f - 0.08f * pr + 0.04f * hv);
            Gfx.shadow(g, ccx - rr, ayy - rr + 2, rr * 2, rr * 2, rr, 5, 0x40000000);
            Gfx.gradient(g, ccx - rr, ayy - rr, rr * 2, rr * 2, rr, ColorUtil.lerp(col, 0xFFFFFFFF, 0.35f), col, ColorUtil.darker(col, 0.8f), col);
            Gfx.shape(g, ccx - rr * 0.6f, ayy - rr + 2, rr * 1.2f, rr * 0.7f, rr * 0.6f, rr * 0.6f, rr * 0.6f, rr * 0.6f, 0x70FFFFFF, 0x70FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0, 0);
            float ring = 3 + 1.5f * sl;
            if (sl > 0.01f) Gfx.ring(g, ccx, ayy, r + ring, 1.6f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(230 * Anim.clamp01(sl))));
            else if (hv > 0.01f) Gfx.ring(g, ccx, ayy, r + 3, 1f, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(120 * hv)));
            final Integer value = ACCENTS[i] == 0 ? null : ACCENTS[i];
            hits.add(new Hit(Math.round(ccx - r), ayy - r, r * 2, r * 2, b -> { tm.setAccent(value); ConfigManager.markDirty(); }, null, null, null));
        }

        // окно: размытие мира за меню и прозрачность — слайдеры модуля «Тема»
        int wy = ayy + r + 18;
        if (wy + 20 + 2 * 46 > y + h - 8) return;
        ui.heading(g, t, Icon.SQUARE, "Окно", cx, wy);
        int ry = wy + 22;
        BooleanSetting blur = tm.blurSetting();
        ry = panelSlider(g, t, "Размытие", tm.blurStrengthSetting(), blur, cx, ry, cw);
        panelSlider(g, t, "Прозрачность окна", tm.opacitySetting(), null, cx, ry, cw);
    }

    /** Компактный слайдер правой панели: подпись, значение, (необязательный) переключатель, полоса. */
    private int panelSlider(GuiGraphicsExtractor g, Theme t, String label, NumberSetting n, BooleanSetting toggle, int x, int y, int w) {
        boolean on = toggle == null || toggle.get();
        Render2D.textCrisp(g, label, x, y + 2, SMALL * 1.05f, t.text, false);
        float right = x + w;
        if (toggle != null) {
            int tw = 36, th = 20;
            float tx = right - tw;
            ui.toggle(g, t, toggle, tx, y - 2, tw, th, on, tx - 4, y - 6, tw + 8, th + 8);
            hits.add(new Hit(Math.round(tx - 4), y - 6, tw + 8, th + 8, b -> { toggle.toggle(); ConfigManager.markDirty(); }, null, null, null));
            right = tx - 8;
        }
        String val = on ? n.format() : "выкл.";
        float vw = Render2D.widthF(val) * SMALL + 14;
        Gfx.rect(g, right - vw, y - 2, vw, 18, 9, t.glass() ? 0x1CFFFFFF : t.panelAlt);
        Render2D.textCrisp(g, val, right - vw + 7, y + 7 - 4.5f * SMALL, SMALL, t.glass() ? t.text : t.accent, false);
        int sy = y + 30, sx = x + 4, sw = w - 8;
        int steps = n.step() > 0 ? (int) Math.round((n.max() - n.min()) / n.step()) : 0;
        Gfx.pushAlpha(on ? 1f : 0.35f);
        ui.slider(g, t, n, sx, sy, sw, (float) n.fraction(), steps, n.format(), sx - 8, sy - 10, sw + 16, 20, 5, 16);
        Gfx.popAlpha();
        if (on) hits.add(new Hit(sx - 8, sy - 10, sw + 16, 20, null, p -> { n.setFraction((p[0] - sx) / sw); ConfigManager.markDirty(); }, null, null));
        return y + 46;
    }

    /** Миниатюра окна меню в текущей теме (для предпросмотра). */
    private void miniWindow(GuiGraphicsExtractor g, Theme t, float x, float y, float w, float h) {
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


    /** «Назад» со страницы модуля: к списку раздела; раздел из одного модуля (HolyWorld) — сразу на главную. */
    private void back() {
        MenuState.selected = null;
        if (MenuState.section == MenuState.Section.HOLYWORLD && MenuState.section.modules().size() <= 1 && search.e.isEmpty())
            MenuState.section = MenuState.Section.HOME;
    }

    /** Настройки модуля — на месте списка; «‹ Назад» — справа в заголовке, рядом с переключателем. */
    private void drawModulePage(GuiGraphicsExtractor g, Theme t) {
        drawSettings(g, t, MenuState.selected, CX0 - PAD, CX1 - CX0 + PAD, CY0 + 6, CY1, this::back);
    }

    // --- настройки ---------------------------------------------------------------------------------
    /** Настройки модуля в области [x0, x0 + w] × [top, bottom]; back != null — кнопка «‹ Назад» в заголовке. */
    void drawSettings(GuiGraphicsExtractor g, Theme t, Module m, int x0, int w, int top, int bottom, Runnable back) {
        drawSettings(g, t, m, x0, w, top, bottom, back, true);
    }

    /**
     * header == false — без заголовка модуля (значок и название уже в заголовке страницы, как на «HolyWorld»):
     * первой строкой «Модуль включён» с переключателем.
     */
    void drawSettings(GuiGraphicsExtractor g, Theme t, Module m, int x0, int w, int top, int bottom, Runnable back, boolean header) {
        int cw = w - PAD * 2;
        float sc = settingsScroll.get();
        Render2D.scissor(g, x0, top, w, bottom - top);
        Gfx.pushClip(g, x0, top, w, bottom - top, 0, Math.min(20, sc), Math.min(26, settingsMax - sc));
        int y = top - Math.round(sc);
        if (header) {
            // заголовок: значок, название, переключатель
            glassPanel(g, t, x0 + PAD, y, 44, 44, 13, 0.5f);
            Icons.draw(g, moduleIcon(m), x0 + PAD + 22, y + 22, 21, t.text);
            Render2D.textCrisp(g, m.displayName(), x0 + PAD + 58, y + 4, HEAD, t.text, false);
            Render2D.textCrisp(g, m.title(), x0 + PAD + 58, y + 28, SMALL, t.textMuted, false);
            float right = x0 + w - PAD;
            if (!m.alwaysOn()) {
                ui.toggle(g, t, m, x0 + w - PAD - 50, y + 9, 50, 26, m.isEnabled(), x0 + w - PAD - 56, y + 4, 56, 36);
                hits.add(new Hit(x0 + w - PAD - 56, y + 4, 56, 36, b -> m.toggle(), null, null, null));
                right -= 50 + 14;
            }
            if (back != null) backChip(g, t, "back", right, y + 9, back);
            y += 56;
            for (String line : wrap(m.description(), (int) (cw / SMALL))) { Render2D.textCrisp(g, line, x0 + PAD, y, SMALL, t.textMuted, false); y += 13; }
            y += 8;
            ui.divider(g, t, x0 + PAD, y, cw);
            y += 12;
        } else if (!m.alwaysOn()) {
            int x = x0 + PAD, rh = 42;
            rowHover(g, t, m, x, y, cw, rh);
            Render2D.textCrisp(g, "Модуль включён", x, y + 6, TXT, t.text, false);
            Render2D.textCrisp(g, Render2D.trim(m.description(), (int) ((cw - 80) / SMALL)), x, y + 21, SMALL, t.textMuted, false);
            ui.toggle(g, t, m, x + cw - 50, y + 8, 50, 26, m.isEnabled(), x + cw - 56, y + 3, 56, 36);
            hits.add(new Hit(x + cw - 56, y + 3, 56, 36, b -> m.toggle(), null, null, null));
            y += rh + 4;
        }
        // клавиша и скрытие
        y = drawKeybind(g, t, m.bind, m, x0 + PAD, y, cw);
        if (m instanceof HudModule) y = drawButtonRow(g, t, "Позиция на экране", "Редактор HUD", Icon.PENCIL, x0 + PAD, y, cw, Widgets.Kind.GLASS, this::openHudEditor);
        y = drawBoolean(g, t, m.hideInList, x0 + PAD, y, cw);
        y += 4;
        ui.divider(g, t, x0 + PAD, y, cw);
        y += 12;
        y = drawSettingList(g, t, m.settings(), x0 + PAD, y, cw);
        y += 6;
        y = drawButtonRow(g, t, "Сбросить настройки модуля", "Сбросить", Icon.RESET, x0 + PAD, y, cw, Widgets.Kind.DANGER, () -> { m.resetSettings(); ConfigManager.markDirty(); });
        settingsMax = Math.max(0, y + Math.round(sc) - bottom + 16);
        Gfx.popClip();
        Render2D.unscissor(g);
        hits.add(new Hit(x0, top, w, bottom - top, null, null, d -> settingsScroll.to(clamp(settingsScroll.target() - d.floatValue() * 40, 0, settingsMax)), null));
        ui.scrollbar(g, t, "settings", x0 + w - 4, top + 4, bottom - top - 8, sc, settingsMax, v -> settingsScroll.snap((float) v));
    }

    private int drawSettingList(GuiGraphicsExtractor g, Theme t, List<Setting<?>> list, int x, int y, int w) {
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

    /** Подпись настройки (название и описание), room — сколько места по ширине. */
    private int label(GuiGraphicsExtractor g, Theme t, Setting<?> s, int x, int y, float room) {
        Render2D.textCrisp(g, Render2D.trim(s.name(), (int) (room / TXT)), x, y + 6, TXT, t.text, false);
        if (!s.description().isBlank()) Render2D.textCrisp(g, Render2D.trim(s.description(), (int) (room / SMALL)), x, y + 21, SMALL, t.textMuted, false);
        return s.description().isBlank() ? 32 : 42;
    }

    /** Подсветка строки настройки при наведении — видно, к чему относится контрол справа. */
    private void rowHover(GuiGraphicsExtractor g, Theme t, Object key, int x, int y, int w, int h) {
        float hv = ui.hover(key, x - 8, y, w + 16, h);
        if (hv > 0.01f) Gfx.rect(g, x - 8, y, w + 16, h, 12, ColorUtil.withAlpha(t.glass() ? 0xFFFFFFFF : t.text, Math.round(8 * hv)));
    }

    private int drawBoolean(GuiGraphicsExtractor g, Theme t, BooleanSetting b, int x, int y, int w) {
        int h = b.description().isBlank() ? 32 : 42;
        rowHover(g, t, b, x, y, w, h);
        label(g, t, b, x, y, w - 70);
        ui.toggle(g, t, b, x + w - 46, y + (h - 24) / 2f, 46, 24, b.get(), x, y, w, h);
        hits.add(new Hit(x, y, w, h, btn -> { b.toggle(); ConfigManager.markDirty(); }, null, null, null));
        return y + h;
    }

    private int drawNumber(GuiGraphicsExtractor g, Theme t, NumberSetting n, int x, int y, int w) {
        boolean desc = !n.description().isBlank();
        int h = desc ? 58 : 48;
        rowHover(g, t, n, x, y, w, h);
        String val = n.format();
        float vw = Render2D.widthF(val) * SMALL + 14;
        label(g, t, n, x, y, w - vw - 34);
        // значение — в маленькой стеклянной «таблетке»
        Gfx.rect(g, x + w - vw, y + 3, vw, 20, 10, t.glass() ? 0x1CFFFFFF : t.panelAlt);
        Render2D.textCrisp(g, val, x + w - vw + 7, y + 13 - 4.5f * SMALL, SMALL, t.glass() ? t.text : t.accent, false);
        boolean changed = Math.abs(n.get() - n.defaultValue()) > 1e-9;
        ui.resetButton(g, t, n, x + w - vw - 24, y + 3, changed, () -> { n.reset(); ConfigManager.markDirty(); });
        int sy = y + (desc ? 44 : 34), sw = w - 10, sx = x + 5;
        int steps = n.step() > 0 ? (int) Math.round((n.max() - n.min()) / n.step()) : 0;
        ui.slider(g, t, n, sx, sy, sw, (float) n.fraction(), steps, val, sx - 8, sy - 12, sw + 16, 24);
        Consumer<double[]> drag = p -> { n.setFraction((p[0] - sx) / sw); ConfigManager.markDirty(); };
        hits.add(new Hit(sx - 8, sy - 12, sw + 16, 24, null, drag, null, null));
        return y + h;
    }

    private int drawColor(GuiGraphicsExtractor g, Theme t, ColorSetting c, int x, int y, int w) {
        int h = c.description().isBlank() ? 32 : 42;
        rowHover(g, t, c, x, y, w, h);
        label(g, t, c, x, y, w - 120);
        int col = c.color();
        boolean open = expandedColors.contains(c);
        float hv = ui.hover("swatch" + c.key(), x + w - 60, y + 4, 60, 24);
        // образец цвета: шахматка под прозрачным цветом, стеклянная кромка
        float bx = x + w - 60, by = y + (h - 24) / 2f;
        checker(g, bx, by, 60, 24, 9);
        Gfx.rect(g, bx, by, 60, 24, 9, col);
        Gfx.shape(g, bx + 1, by + 1, 58, 10, 8, 8, 2, 2, 0x40FFFFFF, 0x40FFFFFF, 0, 0, 0, 0);
        Gfx.outline(g, bx, by, 60, 24, 9, 1f + 0.5f * hv, ColorUtil.withAlpha(0xFFFFFFFF, Math.round(60 + 80 * hv + (open ? 80 : 0))));
        boolean changed = c.get() != c.defaultValue().intValue() || c.mode() != ColorSetting.Mode.CUSTOM;
        ui.resetButton(g, t, c, bx - 26, by + 2, changed, () -> { c.reset(); c.setMode(ColorSetting.Mode.CUSTOM); ConfigManager.markDirty(); });
        hits.add(new Hit(x, y, w - 90, h, b -> toggleColor(c), null, null, null));
        hits.add(new Hit(Math.round(bx), Math.round(by), 60, 24, b -> toggleColor(c), null, null, null));
        y += h;
        if (!open) return y;
        // пикер
        int ph = 156;
        glassPanel(g, t, x, y, w, ph, 16, 0.2f);
        float[] hsv = toHsv(c.get());
        int sq = 124, sqx = x + 14, sqy = y + 16;
        int hueColor = ColorUtil.hsv(hsv[0], 1f, 1f);
        // насыщенность / яркость: градиент по четырём углам даёт ровно HSV (белый → оттенок по x, к чёрному по y)
        Gfx.gradient(g, sqx, sqy, sq, sq, 10, 0xFFFFFFFF, hueColor, 0xFF000000, 0xFF000000);
        Gfx.outline(g, sqx, sqy, sq, sq, 10, 1f, 0x30FFFFFF);
        float px = sqx + hsv[1] * sq, py = sqy + (1 - hsv[2]) * sq;
        Gfx.shadow(g, px - 7, py - 6, 14, 14, 7, 3, 0x60000000);
        Gfx.circle(g, px, py, 6, c.get() | 0xFF000000);
        Gfx.ring(g, px, py, 7, 2.2f, 0xFFFFFFFF);
        Consumer<double[]> dragSv = p -> {
            float sat = clamp((float) ((p[0] - sqx) / sq), 0, 1), val = 1 - clamp((float) ((p[1] - sqy) / sq), 0, 1);
            c.set(ColorUtil.withAlpha(ColorUtil.hsv(hsv[0], sat, val), ColorUtil.alpha(c.get())));
            ConfigManager.markDirty();
        };
        hits.add(new Hit(sqx - 4, sqy - 4, sq + 8, sq + 8, null, dragSv, null, null));
        // оттенок: шесть градиентов, обрезанных по скруглённой полосе
        int hx = sqx + sq + 14, hy = sqy, hw = 14;
        Gfx.pushClip(g, hx, hy, hw, sq, hw / 2f, 0, 0);
        for (int i = 0; i < 6; i++) {
            int c0 = ColorUtil.hsv(i / 6f, 1f, 1f), c1 = ColorUtil.hsv(((i + 1) % 6) / 6f, 1f, 1f);
            Gfx.gradient(g, hx, hy + sq * i / 6f, hw, sq / 6f + 0.5f, 0, c0, c0, c1, c1);
        }
        Gfx.popClip();
        float hp = hy + hsv[0] * sq;
        ui.knob(g, hx - 2, hp - 4, hw + 4, 8, 0xFFFFFFFF);
        hits.add(new Hit(hx - 4, hy - 4, hw + 8, sq + 8, null, p -> {
            float hue = clamp((float) ((p[1] - hy) / sq), 0, 0.999f);
            c.set(ColorUtil.withAlpha(ColorUtil.hsv(hue, hsv[1], hsv[2]), ColorUtil.alpha(c.get())));
            ConfigManager.markDirty();
        }, null, null));
        // альфа
        int ax = hx + hw + 12;
        if (c.hasAlpha()) {
            Gfx.pushClip(g, ax, hy, hw, sq, hw / 2f, 0, 0);
            checker(g, ax, hy, hw, sq, 0);
            Gfx.gradient(g, ax, hy, hw, sq, 0, c.rgb() | 0xFF000000, c.rgb() | 0xFF000000, c.rgb() & 0xFFFFFF, c.rgb() & 0xFFFFFF);
            Gfx.popClip();
            Gfx.outline(g, ax, hy, hw, sq, hw / 2f, 1f, 0x30FFFFFF);
            float ap = hy + (1 - ColorUtil.alpha(c.get()) / 255f) * sq;
            ui.knob(g, ax - 2, ap - 4, hw + 4, 8, 0xFFFFFFFF);
            hits.add(new Hit(ax - 4, hy - 4, hw + 8, sq + 8, null, p -> {
                int al = Math.round((1 - clamp((float) ((p[1] - hy) / sq), 0, 1)) * 255);
                c.set(ColorUtil.withAlpha(c.get(), al));
                ConfigManager.markDirty();
            }, null, null));
            ax += hw + 12;
        }
        // режимы, hex и пресеты
        int bx2 = ax + 6, bw2 = Math.min(220, x + w - 14 - bx2);
        List<String> modes = new ArrayList<>();
        for (ColorSetting.Mode mode : ColorSetting.Mode.values()) modes.add(mode.title);
        ui.segmented(g, t, "mode" + c.key(), bx2, sqy, bw2, 26, modes, c.mode().ordinal(),
                k -> { c.setMode(ColorSetting.Mode.values()[k]); ConfigManager.markDirty(); });
        Gfx.rect(g, bx2, sqy + 36, bw2, 26, 13, t.glass() ? 0x14FFFFFF : t.panel);
        Gfx.circle(g, bx2 + 13, sqy + 49, 6, c.get() | 0xFF000000);
        Render2D.textCrisp(g, ColorUtil.hex(c.get()), bx2 + 26, sqy + 49 - 4.5f * SMALL, SMALL, t.text, false);
        int[] presets = {0xFFD97757, 0xFFE05A4F, 0xFFE8B84A, 0xFF5FB36A, 0xFF4FB3D9, 0xFF7E8ED8, 0xFFE88AA8, 0xFFFFFFFF, 0xFF2B2A28};
        int per = Math.max(1, (bw2 + 6) / 22);
        for (int i = 0; i < presets.length; i++) {
            int pc = presets[i];
            float pcx = bx2 + 9 + (i % per) * 22, pcy = sqy + 82 + (i / per) * 22;
            float hv2 = ui.hover("preset" + i + c.key(), pcx - 9, pcy - 9, 18, 18);
            boolean same = (c.get() & 0xFFFFFF) == (pc & 0xFFFFFF);
            Gfx.circle(g, pcx, pcy, 8 + hv2, pc);
            Gfx.ring(g, pcx, pcy, 8 + hv2, 1f, 0x30FFFFFF);
            if (same) Gfx.ring(g, pcx, pcy, 11, 1.4f, 0xE6FFFFFF);
            final int preset = pc;
            hits.add(new Hit(Math.round(pcx - 9), Math.round(pcy - 9), 18, 18, b -> { c.set(ColorUtil.withAlpha(preset, ColorUtil.alpha(c.get()))); ConfigManager.markDirty(); }, null, null, null));
        }
        return y + ph + 8;
    }

    private void toggleColor(ColorSetting c) { if (!expandedColors.remove(c)) expandedColors.add(c); }

    /** Шахматка под прозрачными цветами. */
    private static void checker(GuiGraphicsExtractor g, float x, float y, float w, float h, float r) {
        Gfx.rect(g, x, y, w, h, r, 0xFFE8E8EC);
        Gfx.pushClip(g, x, y, w, h, r, 0, 0);
        float s = 5;
        for (int i = 0; i * s < w; i++)
            for (int j = 0; j * s < h; j++)
                if (((i + j) & 1) == 0) Gfx.rect(g, x + i * s, y + j * s, Math.min(s, w - i * s), Math.min(s, h - j * s), 0, 0xFFB8B8C0);
        Gfx.popClip();
    }

    /** Выбор варианта: до 4 коротких — сегменты, иначе — выпадающий список. */
    private int drawSelect(GuiGraphicsExtractor g, Theme t, SelectSetting s, int x, int y, int w) {
        int h = s.description().isBlank() ? 34 : 42;
        rowHover(g, t, s, x, y, w, h);
        float segW = Math.min(w * 0.55f, s.options().size() * 96f);
        boolean seg = ui.segmentsFit(s.options(), segW);
        float cw = seg ? segW : Math.min(220, w * 0.5f);
        label(g, t, s, x, y, w - cw - 40);
        float cx = x + w - cw, cy = y + (h - 26) / 2f;
        if (seg) ui.segmented(g, t, s, cx, cy, cw, 26, s.options(), s.index(), k -> { s.set(s.options().get(k)); ConfigManager.markDirty(); });
        else ui.dropdown(g, t, s, cx, cy, cw, 26, s.get(), s.options(), v -> { s.set(v); ConfigManager.markDirty(); });
        ui.resetButton(g, t, s, cx - 26, cy + 3, !s.get().equals(s.defaultValue()), () -> { s.reset(); ConfigManager.markDirty(); });
        return y + h + 2;
    }

    private int drawMultiSelect(GuiGraphicsExtractor g, Theme t, MultiSelectSetting s, int x, int y, int w) {
        Render2D.textCrisp(g, s.name(), x, y + 6, TXT, t.text, false);
        int yy = y + 24;
        if (!s.description().isBlank()) { Render2D.textCrisp(g, s.description(), x, y + 21, SMALL, t.textMuted, false); yy += 14; }
        int cx = x;
        for (String o : s.options()) {
            boolean sel = s.has(o);
            float on = Anim.clamp01(ui.spring(s.key() + "|" + o, sel ? 1 : 0, 0).to(sel ? 1 : 0).get());
            int cw = (int) (Render2D.widthF(o) * SMALL) + 38;
            if (cx + cw > x + w) { cx = x; yy += 30; }
            Object id = s.key() + "#" + o;
            float hv = ui.hover(id, cx, yy, cw, 24), pr = ui.press(id, cx, yy, cw, 24);
            ui.pushPress(g, cx, yy, cw, 24, pr);
            ui.glass(g, t, cx, yy, cw, 24, 12, hv, pr, on);
            if (on > 0.01f) Icons.draw(g, Icon.CHECK, cx + 13, yy + 12, 10 * on, 2.2f, ColorUtil.withAlpha(t.text, Math.round(255 * on)));
            Render2D.textCrisp(g, o, cx + 11 + 16 * on + 8 * (1 - on), yy + 12 - 4.5f * SMALL, SMALL, ColorUtil.lerp(t.textMuted, t.text, Math.max(on, hv)), false);
            ui.pop(g);
            final String opt = o;
            hits.add(new Hit(cx, yy, cw, 24, b -> { s.toggle(opt); ConfigManager.markDirty(); }, null, null, null));
            cx += cw + 6;
        }
        return yy + 34;
    }

    private int drawKeybind(GuiGraphicsExtractor g, Theme t, KeybindSetting k, Module owner, int x, int y, int w) {
        int h = k.description().isBlank() ? 32 : 42;
        rowHover(g, t, k, x, y, w, h);
        boolean waiting = binding == k;
        String txt = waiting ? "Нажмите клавишу…" : k.isBound() ? k.display() : "Не назначена";
        float bw = Render2D.widthF(txt) * SMALL + 42, bh = 26, bx = x + w - bw, by = y + (h - bh) / 2f;
        label(g, t, k, x, y, w - bw - 16);
        float hv = ui.hover(k, bx, by, bw, bh), pr = ui.press(k, bx, by, bw, bh);
        ui.pushPress(g, bx, by, bw, bh, pr);
        if (waiting) {
            // ожидание клавиши: кромка «дышит»
            float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 180.0);
            ui.primary(g, t, bx, by, bw, bh, bh / 2, 0, pr);
            Gfx.ring(g, bx + 15, by + bh / 2, 4 + pulse, 1.4f, ColorUtil.withAlpha(t.onAccent(), Math.round(120 + 120 * pulse)));
        } else {
            ui.glass(g, t, bx, by, bw, bh, bh / 2, hv, pr, 0);
            Icons.draw(g, Icon.KEY, bx + 15, by + bh / 2, 13, k.isBound() ? t.text : t.textMuted);
        }
        Render2D.textCrisp(g, txt, bx + 28, by + bh / 2 - 4.5f * SMALL, SMALL, waiting ? t.onAccent() : k.isBound() ? t.text : t.textMuted, false);
        ui.pop(g);
        hits.add(new Hit(Math.round(bx), Math.round(by), Math.round(bw), Math.round(bh), b -> {
            if (b == Keys.MOUSE_RIGHT) { k.set(KeybindSetting.NONE); ConfigManager.markDirty(); binding = null; }
            else { binding = k; focused = null; }
        }, null, null, null));
        return y + h;
    }

    private int drawText(GuiGraphicsExtractor g, Theme t, TextSetting s, int x, int y, int w) {
        Render2D.textCrisp(g, s.name(), x, y + 6, TXT, t.text, false);
        int yy = y + 24;
        if (!s.description().isBlank()) { Render2D.textCrisp(g, s.description(), x, y + 21, SMALL, t.textMuted, false); yy += 14; }
        TextField f = fieldFor(s);
        ui.field(g, t, f.e, focused == f, x, yy, w, 30, "", Icon.PENCIL, () -> focus(f), () -> { s.set(""); ConfigManager.markDirty(); });
        return yy + 38;
    }

    private int drawGroup(GuiGraphicsExtractor g, Theme t, GroupSetting gr, int x, int y, int w) {
        float hv = ui.hover(gr, x, y, w, 32), pr = ui.press(gr, x, y, w, 32);
        float ex = Anim.clamp01(ui.spring(gr, gr.expanded() ? 1 : 0, 1).to(gr.expanded() ? 1 : 0).get());
        ui.pushPress(g, x, y, w, 32, pr * 0.5f);
        ui.glass(g, t, x, y, w, 32, 12, hv, pr, 0);
        g.pose().pushMatrix();
        g.pose().translate(x + 16, y + 16);
        g.pose().rotate((float) (Math.PI / 2 * ex));
        Icons.draw(g, Icon.CHEVRON_RIGHT, 0, 0, 10, 2.1f, t.text);
        g.pose().popMatrix();
        Render2D.textCrisp(g, gr.name(), x + 30, y + 16 - 4.5f * TXT, TXT, t.text, false);
        if (!gr.description().isBlank()) Render2D.textCrisp(g, gr.description(), x + w - Render2D.widthF(gr.description()) * SMALL - 12, y + 16 - 4.5f * SMALL, SMALL, t.textMuted, false);
        ui.pop(g);
        hits.add(new Hit(x, y, w, 32, b -> gr.toggleExpanded(), null, null, null));
        y += 38;
        if (!gr.expanded()) return y;
        int startY = y;
        y = drawSettingList(g, t, gr.children(), x + 16, y, w - 16);
        Gfx.rect(g, x + 4, startY, 2, Math.max(0, y - 6 - startY), 1, t.glass() ? 0x22FFFFFF : t.border);
        return y + 4;
    }

    private int drawButtonRow(GuiGraphicsExtractor g, Theme t, String label, String button, Icon icon, int x, int y, int w, Widgets.Kind kind, Runnable action) {
        Render2D.textCrisp(g, label, x, y + 9, TXT, t.text, false);
        float bw = ui.buttonWidth(button, icon);
        ui.button(g, t, "btn" + label, button, icon, x + w - bw, y + 2, bw, 28, kind, action);
        return y + 36;
    }

    // --- друзья / профили ------------------------------------------------------------------------------
    private void drawFriends(GuiGraphicsExtractor g, Theme t) {
        int x0 = CX0, w = CX1 - CX0;
        Render2D.textCrisp(g, "Друзья", x0, CY0 + 4, HEAD, t.text, false);
        backChip(g, t, "frback", x0 + w, CY0 + 6, this::goHome);
        Render2D.textCrisp(g, "Друзья подсвечиваются отдельным цветом в HUD и визуалах. Ник без учёта регистра.", x0, CY0 + 30, SMALL, t.textMuted, false);
        ui.field(g, t, friendField.e, focused == friendField, x0, CY0 + 54, w - 130, 32, "Ник игрока", Icon.USER, () -> focus(friendField), () -> {});
        ui.button(g, t, "addfriend", "Добавить", Icon.PLUS, x0 + w - 120, CY0 + 54, 120, 32, Widgets.Kind.PRIMARY, this::addFriend);
        int y = CY0 + 102;
        List<String> names = new ArrayList<>(Friends.all());
        if (minecraft.getConnection() != null) {
            // онлайн-игроки, которых можно добавить одним кликом
            int cx = x0, yy = y;
            Render2D.textCrisp(g, "Сейчас на сервере:", x0, yy, SMALL, t.textMuted, false);
            yy += 18;
            for (var info : minecraft.getConnection().getOnlinePlayers()) {
                String n = info.getProfile().name();
                if (minecraft.player != null && n.equals(minecraft.player.getGameProfile().name())) continue;
                boolean f = Friends.contains(n);
                int cw = (int) (Render2D.widthF(n) * SMALL) + 38;
                if (cx + cw > x0 + w) { cx = x0; yy += 30; }
                float hv = ui.hover("on" + n, cx, yy, cw, 24), pr = ui.press("on" + n, cx, yy, cw, 24);
                ui.pushPress(g, cx, yy, cw, 24, pr);
                ui.glass(g, t, cx, yy, cw, 24, 12, hv, pr, f ? 1 : 0);
                Icons.draw(g, f ? Icon.HEART_FILL : Icon.PLUS, cx + 13, yy + 12, 10, f ? 0xFFFF5C8A : t.textMuted);
                Render2D.textCrisp(g, n, cx + 25, yy + 12 - 4.5f * SMALL, SMALL, t.text, false);
                ui.pop(g);
                hits.add(new Hit(cx, yy, cw, 24, b -> Friends.toggle(n), null, null, null));
                cx += cw + 6;
            }
            y = yy + 42;
        }
        if (names.isEmpty()) {
            Icons.draw(g, Icon.USERS, x0 + w / 2f, y + 40, 30, ColorUtil.withAlpha(t.textMuted, 140));
            String e = "Список пуст — впиши ник сверху";
            Render2D.textCrisp(g, e, x0 + w / 2f - Render2D.widthF(e) * TXT / 2f, y + 66, TXT, t.textMuted, false);
        }
        for (String n : names) {
            float hv = ui.hover("fr" + n, x0, y, w, 40);
            glassPanel(g, t, x0, y, w, 40, 14, hv * 0.6f);
            Gfx.circle(g, x0 + 22, y + 20, 13, ColorUtil.withAlpha(0xFFFFFFFF, 26));
            Icons.draw(g, Icon.USER, x0 + 22, y + 20, 14, t.text);
            Render2D.textCrisp(g, n, x0 + 44, y + 20 - 4.5f * TXT, TXT, t.text, false);
            float bw = ui.buttonWidth("Удалить", Icon.TRASH);
            ui.button(g, t, "frdel" + n, "Удалить", Icon.TRASH, x0 + w - bw - 8, y + 7, bw, 26, Widgets.Kind.DANGER, () -> Friends.remove(n));
            y += 46;
        }
    }

    private void addFriend() {
        if (Friends.add(friendField.text())) friendField.e.clear();
    }

    private void drawProfiles(GuiGraphicsExtractor g, Theme t) {
        int x0 = CX0, w = CX1 - CX0;
        Render2D.textCrisp(g, "Профили", x0, CY0 + 4, HEAD, t.text, false);
        backChip(g, t, "prback", x0 + w, CY0 + 6, this::goHome);
        Render2D.textCrisp(g, "Файлы config/oculusvisuals/profiles/<имя>.json. Текущий: " + ConfigManager.profile(), x0, CY0 + 30, SMALL, t.textMuted, false);
        ui.field(g, t, profileField.e, focused == profileField, x0, CY0 + 54, w - 262, 32, "Имя нового профиля", Icon.FOLDER, () -> focus(profileField), () -> {});
        ui.button(g, t, "pcreate", "Создать", Icon.PLUS, x0 + w - 252, CY0 + 54, 122, 32, Widgets.Kind.PRIMARY, this::createProfile);
        ui.button(g, t, "psave", "Сохранить", Icon.CHECK, x0 + w - 122, CY0 + 54, 122, 32, Widgets.Kind.GLASS, ConfigManager::save);
        int y = CY0 + 102;
        for (String p : ConfigManager.profiles()) {
            boolean cur = p.equals(ConfigManager.profile());
            float hv = ui.hover("pr" + p, x0, y, w, 40);
            glassPanel(g, t, x0, y, w, 40, 14, hv * 0.6f + (cur ? 0.4f : 0));
            if (cur) Gfx.outline(g, x0, y, w, 40, 14, 1.2f, t.glass() ? 0x80FFFFFF : soft(t.accent));
            Icons.draw(g, Icon.FOLDER, x0 + 22, y + 20, 15, cur ? t.text : t.textMuted);
            Render2D.textCrisp(g, p, x0 + 42, y + 20 - 4.5f * TXT, TXT, t.text, false);
            if (cur) {
                float bx = x0 + 42 + Render2D.widthF(p) * TXT + 10, bw = Render2D.widthF("активен") * SMALL + 26;
                Gfx.rect(g, bx, y + 11, bw, 18, 9, t.glass() ? 0x26FFFFFF : t.accentSoft);
                Gfx.circle(g, bx + 9, y + 20, 3, 0xFF5FD38A);
                Render2D.textCrisp(g, "активен", bx + 16, y + 20 - 4.5f * SMALL, SMALL, t.text, false);
            } else {
                float dw = ui.buttonWidth("Удалить", Icon.TRASH), lw = ui.buttonWidth("Загрузить", Icon.DOWNLOAD);
                ui.button(g, t, "pdel" + p, "Удалить", Icon.TRASH, x0 + w - dw - 8, y + 7, dw, 26, Widgets.Kind.DANGER, () -> ConfigManager.deleteProfile(p));
                ui.button(g, t, "pload" + p, "Загрузить", Icon.DOWNLOAD, x0 + w - dw - lw - 14, y + 7, lw, 26, Widgets.Kind.PRIMARY, () -> ConfigManager.loadProfile(p));
            }
            y += 46;
        }
    }

    private void createProfile() {
        if (!profileField.text().isBlank()) { ConfigManager.saveAs(profileField.text()); profileField.e.clear(); }
    }

    // --- текстовые поля -------------------------------------------------------------------------------
    private static final class TextField {
        final TextSetting setting;
        final TextEdit e;
        TextField(TextSetting s, int max) { this.setting = s; this.e = new TextEdit(max); if (s != null) e.set(s.get()); }
        String text() { return e.text(); }
    }

    private final java.util.Map<TextSetting, TextField> fields = new java.util.HashMap<>();

    private TextField fieldFor(TextSetting s) {
        TextField f = fields.get(s);
        if (f == null) { f = new TextField(s, s.maxLength()); fields.put(s, f); }
        if (focused != f && !f.text().equals(s.get())) f.e.set(s.get());
        return f;
    }

    private void focus(TextField f) { focused = f; binding = null; music.blur(); }

    // --- ввод -------------------------------------------------------------------------------------------
    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        double px = (e.x() - ox) / scale, py = (e.y() - oy) / scale;
        mouseX = px;
        mouseY = py;
        if (e.button() == Keys.MOUSE_LEFT) { mouseDown = true; pressX = px; pressY = py; }
        if (binding != null) {
            if (e.button() != Keys.MOUSE_LEFT) {
                binding.set(KeybindSetting.ofMouse(e.button()));
                ConfigManager.markDirty();
            }
            binding = null;
            if (e.button() != Keys.MOUSE_LEFT) return true;
        }
        TextField prevFocus = focused;
        focused = null;
        music.blur();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!h.contains(px, py)) continue;
            if (h.onDrag != null && e.button() == Keys.MOUSE_LEFT) { active = h; h.onDrag.accept(new double[]{px, py}); commitField(prevFocus); return true; }
            if (h.onClick != null) { h.onClick.accept(e.button()); commitField(prevFocus); return true; }
        }
        commitField(prevFocus);
        if (px < 0 || py < 0 || px > DESIGN_W || py > DESIGN_H) onClose();
        return true;
    }

    private void commitField(TextField f) {
        if (f != null && f.setting != null && focused != f) { f.setting.set(f.text()); ConfigManager.markDirty(); }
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
        if (e.button() == Keys.MOUSE_LEFT) mouseDown = false;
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
            if (e.key() == Keys.ESCAPE || e.key() == Keys.BACKSPACE || e.key() == Keys.DELETE) binding.set(KeybindSetting.NONE);
            else binding.set(e.key());
            ConfigManager.markDirty();
            binding = null;
            return true;
        }
        if (ui.popoverOpen() && e.key() == Keys.ESCAPE) { ui.closePopover(); return true; }
        if (MenuState.page == MenuState.Page.MUSIC && music.keyPressed(e)) return true;
        if (focused != null) {
            if (e.key() == Keys.ENTER || e.key() == Keys.KP_ENTER) {
                if (focused == friendField) addFriend();
                else if (focused == profileField) createProfile();
                TextField f = focused; focused = null; commitField(f);
                return true;
            }
            if (e.key() == Keys.ESCAPE) { TextField f = focused; focused = null; commitField(f); return true; }
            if (Widgets.editKey(focused.e, e)) {
                if (focused.setting != null) { focused.setting.set(focused.text()); ConfigManager.markDirty(); }
                if (focused == search) listScroll.snap(0);
            }
            return true;
        }
        if (e.key() == Keys.ESCAPE || isMenuKey(e)) {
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
        if (focused.e.insert(e.codepointAsString())) {
            if (focused.setting != null) { focused.setting.set(focused.text()); ConfigManager.markDirty(); }
            if (focused == search) listScroll.snap(0);
        }
        return true;
    }

    @Override
    public void removed() {
        minecraft.textInputManager().stopTextInput(this);
        super.removed();
    }

    @Override
    public void onClose() {
        if (closing) return;
        closing = true;
        open.to(0f);
        openSpring.to(0f);
        ui.closePopover();
        ConfigManager.save();
        ModuleRegistry.get(ThemeModule.class).onMenuClose();
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean shouldCloseOnEsc() { return false; }

    // --- утилиты ------------------------------------------------------------------------------------------
    boolean hover(double x, double y, double w, double h) { return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h; }

    /** Левая кнопка зажата и нажатие началось внутри прямоугольника (для эффекта нажатия и перетаскивания). */
    boolean pressedIn(double x, double y, double w, double h) { return mouseDown && pressX >= x && pressX < x + w && pressY >= y && pressY < y + h; }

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
    private static int soft(int c) { return ColorUtil.withAlpha(c, Math.round(ColorUtil.alpha(c) * 0.45f)); }
}
