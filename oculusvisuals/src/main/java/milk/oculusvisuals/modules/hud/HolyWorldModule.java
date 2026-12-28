package milk.oculusvisuals.modules.hud;

import milk.oculusvisuals.core.config.ConfigManager;
import milk.oculusvisuals.core.hud.HudModule;
import milk.oculusvisuals.core.hud.Notifications;
import milk.oculusvisuals.core.hud.Panels;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.theme.ThemeManager;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.holyworld.HwClient;
import milk.oculusvisuals.holyworld.HwModel.Candidate;
import milk.oculusvisuals.holyworld.HwModel.Event;
import milk.oculusvisuals.holyworld.HwModel.Trade;
import milk.oculusvisuals.holyworld.HwModel.Voting;
import milk.oculusvisuals.holyworld.Rarity;
import milk.oculusvisuals.holyworld.ServerMatcher;
import milk.oculusvisuals.mixin.PlayerTabOverlayAccessor;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * HolyWorld: курс монет со спарклайном, события и голосования на текущем сервере — по публичному API
 * api.holyworld.me (только GET, без авторизации). Текущий сервер определяется по скорборду / табу / названию
 * сервера, иначе берётся из настройки. Видна только на HolyWorld; в редакторе HUD — с примерными данными.
 */
public class HolyWorldModule extends HudModule {
    private static final String AUTO = "Авто", PICKED = "Выбранный", ALL = "Все серверы";
    private static final String NONE = "Не выбран";
    private static final int W = 156;

    private final SelectSetting mode = add(new SelectSetting("Сервер", "Авто — по скорборду и табу, иначе выбранный ниже; «Все серверы» — сводка событий", AUTO, AUTO, PICKED, ALL));
    private final SelectSetting picked = add(new SelectSetting("Выбранный сервер", "Список приходит из API HolyWorld; в режиме «Авто» — запасной вариант", NONE, NONE)
            .dynamic().onChange(v -> refresh()));
    private final BooleanSetting showCoins = add(new BooleanSetting("Курс монет", "Последняя сделка обмена, изменение и график", true));
    private final BooleanSetting sparkline = add(new BooleanSetting("График курса", "Мини-график по последним " + HwClient.TRADES_LIMIT + " сделкам", true).visibleWhen(showCoins::on));
    private final BooleanSetting showEvents = add(new BooleanSetting("События", "Активные события на сервере", true));
    private final BooleanSetting showVotings = add(new BooleanSetting("Голосования", "Кандидаты и голоса", true));
    private final NumberSetting dataEvery = add(new NumberSetting("Обновление событий", "Как часто спрашивать события и голосования", 30, 15, 300, 5, " с"));
    private final NumberSetting coinsEvery = add(new NumberSetting("Обновление курса", "", 15, 10, 300, 5, " с").visibleWhen(showCoins::on));
    private final BooleanSetting onlyHolyWorld = add(new BooleanSetting("Только на HolyWorld", "Показывать панель, только когда адрес сервера содержит holyworld", true));
    private final BooleanSetting notifyEvents = add(new BooleanSetting("Уведомлять о событиях", "Уведомление, когда на вашем сервере начинается новое событие", false));
    private final BooleanSetting background = add(new BooleanSetting("Фон", "", true));
    private final ColorSetting bgColor = add(new ColorSetting("Цвет фона", "Тёмно-серый по умолчанию; прозрачность — ползунком альфы", 0xE61C1C20, true).visibleWhen(background::on));
    private final BooleanSetting outline = add(new BooleanSetting("Обводка", "", true).visibleWhen(background::on));
    private final ColorSetting outlineColor = add(new ColorSetting("Цвет обводки", "", 0xCCFFFFFF, true).visibleWhen(() -> background.on() && outline.on()));

    private final HwClient api = new HwClient();
    private Map<String, String> optionsFor;              // для какого списка серверов уже собраны варианты настройки
    private volatile String currentServer;                // id сервера, о котором панель (null — неизвестен)
    private String detected;                              // последний определённый по тексту (держится до отключения)
    private int detectTimer;
    private final Set<String> knownEvents = new HashSet<>();
    private boolean eventsSeeded;

    public HolyWorldModule() {
        super("HolyWorld", "HolyWorld", "Курс монет, события и голосования HolyWorld по публичному API", 0.012, 0.3);
    }

    @Override public boolean holyWorld() { return true; }

    private void refresh() { api.refreshSoon(); ConfigManager.markDirty(); }

    @Override public void onEnable() { api.refreshSoon(); }

    @Override public void onDisconnect() {
        detected = null;
        currentServer = null;
        synchronized (knownEvents) { knownEvents.clear(); eventsSeeded = false; }
    }

    @Override public void onJoinWorld() { api.refreshSoon(); }

    // ================================================================================================ данные

    private boolean onHolyWorld() {
        var sd = mc().getCurrentServer();
        return sd != null && sd.ip != null && sd.ip.toLowerCase(Locale.ROOT).contains("holyworld");
    }

    private boolean shouldShow() { return !onlyHolyWorld.on() || onHolyWorld(); }

    @Override
    public void onTick() {
        boolean active = shouldShow() && mc().level != null;
        long now = System.currentTimeMillis();
        api.poll(now, active && (showEvents.on() || mode.is(ALL) || notifyEvents.on()), active && showVotings.on() && !mode.is(ALL),
                active && showCoins.on(), dataEvery.getInt() * 1000L, coinsEvery.getInt() * 1000L, this::onEventsFetched);
        Map<String, String> servers = api.servers();
        if (servers != null && servers != optionsFor) {
            optionsFor = servers;
            List<String> labels = new ArrayList<>();
            servers.entrySet().stream().sorted(Comparator.comparing((Map.Entry<String, String> e) -> sortKey(e.getValue())))
                    .forEach(e -> labels.add(label(e.getKey(), e.getValue())));
            picked.setOptions(labels);
        }
        if (--detectTimer <= 0) {
            detectTimer = 40;                                                      // раз в 2 с
            if (servers != null && mc().level != null) {
                String d = ServerMatcher.match(servers, gatherTexts());
                if (d != null) detected = d;
            }
            String id = mode.is(AUTO) ? (detected != null ? detected : pickedId()) : mode.is(PICKED) ? pickedId() : detected;
            if (id != null && !id.equals(currentServer)) synchronized (knownEvents) { knownEvents.clear(); eventsSeeded = false; }
            currentServer = id;
        }
    }

    /** Новые события на своём сервере → уведомление (первый ответ после входа только запоминается). Сетевой поток. */
    private void onEventsFetched(Map<String, List<Event>> all) {
        String id = currentServer;
        if (id == null) return;
        List<Event> list = all.getOrDefault(id, List.of());
        List<Event> fresh = new ArrayList<>();
        synchronized (knownEvents) {
            for (Event e : list) if (knownEvents.add(e.instanceId()) && eventsSeeded) fresh.add(e);
            eventsSeeded = true;
        }
        if (!notifyEvents.on() || !isEnabled() || !shouldShow()) return;
        for (Event e : fresh) {
            String r = Rarity.label(e.rare());
            Notifications.push("HolyWorld", "Началось событие: " + e.name() + (r.isEmpty() ? "" : " (" + r + ")"), Notifications.Type.INFO, 5000);
        }
    }

    /** Текст, по которому узнаём сервер, в порядке доверия: скорборд, шапка и подвал таба, название сервера в списке. */
    private List<String> gatherTexts() {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        try {
            Scoreboard board = mc().level.getScoreboard();
            Objective obj = board.getDisplayObjective(DisplaySlot.SIDEBAR);
            if (obj != null) {
                sb.append(obj.getDisplayName().getString()).append('\n');
                for (PlayerScoreEntry e : board.listPlayerScores(obj)) {
                    if (e.isHidden()) continue;
                    PlayerTeam team = board.getPlayersTeam(e.owner());
                    sb.append(PlayerTeam.formatNameForTeam(team, e.ownerName()).getString()).append('\n');
                }
            }
        } catch (Exception ignored) {}
        out.add(sb.toString());
        try {
            var tab = (PlayerTabOverlayAccessor) mc().gui.hud.getTabList();
            Component h = tab.oculusvisuals$header(), f = tab.oculusvisuals$footer();
            out.add((h == null ? "" : h.getString()) + "\n" + (f == null ? "" : f.getString()));
        } catch (Exception ignored) {}
        var sd = mc().getCurrentServer();
        if (sd != null && sd.name != null) out.add(sd.name);
        return out;
    }

    private static String label(String id, String name) { return name + " (" + id + ")"; }

    /** id из подписи «Имя (ID)»; null — не выбран. */
    static String idFromLabel(String label) {
        if (label == null || label.equals(NONE)) return null;
        int a = label.lastIndexOf('('), b = label.lastIndexOf(')');
        return a >= 0 && b > a ? label.substring(a + 1, b).trim() : label.trim();
    }

    private String pickedId() { return idFromLabel(picked.get()); }

    /** Сортировка «по-человечески»: «ДуоЛайт #9» раньше «ДуоЛайт #17». */
    private static String sortKey(String name) {
        StringBuilder b = new StringBuilder();
        var m = java.util.regex.Pattern.compile("\\d+").matcher(name.toLowerCase(Locale.ROOT));
        int last = 0;
        while (m.find()) {
            b.append(name.toLowerCase(Locale.ROOT), last, m.start()).append(String.format("%08d", Long.parseLong(m.group().length() > 15 ? "0" : m.group())));
            last = m.end();
        }
        return b.append(name.toLowerCase(Locale.ROOT).substring(last)).toString();
    }

    private String serverName(String id) {
        Map<String, String> s = api.servers();
        String n = s == null ? null : s.get(id);
        return n == null ? id : n;
    }

    // ================================================================================================ отрисовка

    @Override
    protected void renderHud(GuiGraphicsExtractor g, float partial, boolean editor) {
        if (!editor && !shouldShow()) { setSize(10, 10); return; }
        // пока зажат TAB (список игроков) — уезжает к ближнему краю экрана, отпустил — возвращается
        tabHide.to(!editor && hideOnTab.on() && mc().options.keyPlayerList.isDown() ? 1 : 0);
        float hide = milk.oculusvisuals.core.util.Anim.easeInOut(tabHide.get());
        if (hide > 0.995f) return;
        int sw = mc().getWindow().getGuiScaledWidth();
        float off = x() + W / 2f < sw / 2f ? -(x() + W + 8) : (sw - x() + 8);
        g.pose().pushMatrix();
        g.pose().translate(off * hide, 0);
        try { drawPanel(g, editor); } finally { g.pose().popMatrix(); }
    }

    private final milk.oculusvisuals.core.util.Anim tabHide = new milk.oculusvisuals.core.util.Anim(0, 12f);
    private final BooleanSetting hideOnTab = add(new BooleanSetting("Прятать при TAB", "Уезжает за край экрана, пока открыт список игроков", true));

    private void drawPanel(GuiGraphicsExtractor g, boolean editor) {
        Theme t = ThemeManager.current();
        List<Trade> trades = api.trades();
        Map<String, List<Event>> events = api.events();
        Map<String, List<Voting>> votings = api.votings();
        String server = currentServer;
        boolean sample = editor && trades == null && events == null;
        if (sample) {
            trades = sampleTrades();
            events = Map.of("SAMPLE", List.of(new Event("1", "MINE", "Смертельная шахта", "default"), new Event("2", "PARCELS", "Посылка", "legendary_desert")));
            votings = Map.of("SAMPLE", List.of(new Voting("v", "MAYOR", "Выборы мэра", List.of(
                    new Candidate("a", "Steve", 42, ""), new Candidate("b", "Alex", 27, ""), new Candidate("c", "Notch", 9, "")))));
            server = "SAMPLE";
        }

        int h = 0;
        boolean draw = false;
        // два прохода: сначала меряем высоту (draw = false), потом рисуем на фоне нужного размера
        for (int pass = 0; pass < 2; pass++) {
            if (draw) { setSize(W, h); if (background.on()) {
                milk.oculusvisuals.core.render.Gfx.shadow(g, 0, 2, W, h, 8, 8, 0x55000000);
                milk.oculusvisuals.core.render.Gfx.rect(g, 0, 0, W, h, 8, bgColor.get());
                if (outline.on()) milk.oculusvisuals.core.render.Gfx.outline(g, 0, 0, W, h, 8, 1f, outlineColor.get());
            } }
            int y = 5;
            String title = mode.is(ALL) ? "Все серверы" : server == null ? (sample ? "ДуоЛайт #17" : "сервер не определён")
                    : sample ? "ДуоЛайт #17" : serverName(server);
            if (draw) {
                Render2D.text(g, "HolyWorld", 6, y, t.text);
                int dot = api.anyFailed() && !sample ? t.danger : t.success;
                Render2D.circle(g, W - 8, y + 4, 2, dot);
                Render2D.textRight(g, Render2D.trim(title, W - 26 - Render2D.width("HolyWorld")), W - 14, y, t.textMuted, false);
            }
            y += 12;
            if (!sample && api.offline() && trades == null && events == null) {
                if (draw) Render2D.text(g, "нет связи с API", 6, y, t.danger);
                y += 12;
            }

            if (showCoins.on() && trades != null && !trades.isEmpty()) y = coins(g, t, trades, y, draw, sample);

            if (mode.is(ALL)) {
                if (events != null) y = allServers(g, t, events, y, draw);
            } else {
                if (showEvents.on() && events != null) y = eventsSection(g, t, server == null ? List.of() : events.getOrDefault(server, List.of()), server != null, y, draw);
                if (showVotings.on() && votings != null && server != null) y = votingsSection(g, t, votings.getOrDefault(server, List.of()), y, draw);
            }
            h = y + 3;
            draw = true;
        }
    }

    private int separator(GuiGraphicsExtractor g, Theme t, int y, boolean draw) {
        if (draw) Render2D.rect(g, 6, y, W - 12, 1, ColorUtil.withAlpha(t.border, 0.7f));
        return y + 4;
    }

    private int coins(GuiGraphicsExtractor g, Theme t, List<Trade> trades, int y, boolean draw, boolean sample) {
        y = separator(g, t, y, draw);
        Trade last = trades.get(trades.size() - 1);
        Trade prev = null;
        for (int i = trades.size() - 2; i >= 0; i--) if (trades.get(i).rate() != last.rate()) { prev = trades.get(i); break; }
        double first = trades.get(0).rate();
        double change = first == 0 ? 0 : (last.rate() - first) / first * 100;
        int up = 0xFF5FB36A, down = 0xFFE05A4F;
        int dir = prev == null ? 0 : Double.compare(last.rate(), prev.rate());
        if (draw) {
            Render2D.text(g, "Курс монет", 6, y, t.textMuted);
            Render2D.textRight(g, ago(sample ? System.currentTimeMillis() - 12_000 : last.time()), W - 6, y, t.textMuted, false);
            String rate = rate(last.rate());
            Render2D.textScaled(g, rate, 6, y + 11, 1.35f, t.text, false);
            int ax = 6 + Math.round(Render2D.widthF(rate) * 1.35f) + 6, ay = y + 16;
            if (dir != 0) {
                int c = dir > 0 ? up : down;
                if (dir > 0) Gfx.triangle(g, ax, ay + 3, ax + 6, ay + 3, ax + 3, ay - 2, 0.5f, c);
                else Gfx.triangle(g, ax, ay - 2, ax + 6, ay - 2, ax + 3, ay + 3, 0.5f, c);
                String pct = (change >= 0 ? "+" : "") + String.format(Locale.ROOT, "%.1f", change).replace('.', ',') + " %";
                Render2D.text(g, pct, ax + 9, y + 13, change >= 0 ? up : down);
            }
        }
        y += 25;
        if (sparkline.on() && trades.size() >= 2) {
            int sh = 18;
            if (draw) spark(g, t, trades, 6, y, W - 12, sh, dir < 0 ? down : dir > 0 ? up : t.accent);
            y += sh + 3;
        }
        return y + 1;
    }

    private void spark(GuiGraphicsExtractor g, Theme t, List<Trade> trades, int x, int y, int w, int h, int color) {
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        for (Trade tr : trades) { min = Math.min(min, tr.rate()); max = Math.max(max, tr.rate()); }
        double span = max - min;
        int n = trades.size();
        float[] pts = new float[n * 2];
        for (int i = 0; i < n; i++) {
            pts[i * 2] = x + w * i / (float) (n - 1);
            pts[i * 2 + 1] = span <= 0 ? y + h / 2f : (float) (y + h - (trades.get(i).rate() - min) / span * h);
        }
        Render2D.rect(g, x, y + h, w, 1, ColorUtil.withAlpha(t.border, 0.5f));
        if (Gfx.active()) {
            Gfx.polyline(g, 1.4f, color, pts);
            Gfx.circle(g, pts[n * 2 - 2], pts[n * 2 - 1], 2f, color);
        } else {
            for (int i = 0; i < n; i++) Render2D.rect(g, Math.round(pts[i * 2]), Math.round(pts[i * 2 + 1]), 1, 1, color);
        }
    }

    private int eventsSection(GuiGraphicsExtractor g, Theme t, List<Event> list, boolean known, int y, boolean draw) {
        y = separator(g, t, y, draw);
        if (draw) {
            Render2D.text(g, "События", 6, y, t.textMuted);
            if (!list.isEmpty()) Render2D.textRight(g, String.valueOf(list.size()), W - 6, y, t.textMuted, false);
        }
        y += 11;
        if (list.isEmpty()) {
            if (draw) Render2D.text(g, known ? "нет активных событий" : "выберите сервер в настройках", 6, y, ColorUtil.withAlpha(t.textMuted, 0.8f));
            return y + 11;
        }
        int shown = 0;
        for (Event e : list) {
            if (shown++ == 5) {
                if (draw) Render2D.text(g, "и ещё " + (list.size() - 5), 6, y, t.textMuted);
                y += 11;
                break;
            }
            if (draw) {
                Rarity r = Rarity.of(e.rare());
                String tag = Rarity.label(e.rare());
                int tw = tag.isEmpty() ? 0 : Math.min(70, Render2D.width(tag) + 8);
                if (tw > 0) {
                    Render2D.roundedRect(g, W - 6 - tw, y - 1, tw, 10, 3, ColorUtil.withAlpha(r.color, 0.28f));
                    Render2D.textCentered(g, Render2D.trim(tag, tw - 6), W - 6 - tw / 2, y, ColorUtil.brighter(r.color, 0.25f), false);
                }
                Render2D.circle(g, 8, y + 4, 2, r.color);
                Render2D.text(g, Render2D.trim(e.name(), W - 20 - tw - 4), 13, y, t.text);
            }
            y += 12;
        }
        return y;
    }

    private int votingsSection(GuiGraphicsExtractor g, Theme t, List<Voting> list, int y, boolean draw) {
        if (list.isEmpty()) return y;
        for (Voting v : list.subList(0, Math.min(2, list.size()))) {
            y = separator(g, t, y, draw);
            if (draw) {
                Render2D.text(g, Render2D.trim(v.title(), W - 50), 6, y, t.textMuted);
                Render2D.textRight(g, v.total() + " гол.", W - 6, y, t.textMuted, false);
            }
            y += 11;
            long total = Math.max(1, v.total());
            int leader = v.leader();
            List<Candidate> cs = v.candidates();
            for (int i = 0; i < Math.min(4, cs.size()); i++) {
                Candidate c = cs.get(i);
                if (draw) {
                    boolean lead = i == leader;
                    int col = lead ? t.accent : t.text;
                    Render2D.text(g, Render2D.trim(c.name(), W - 50), 6, y, col);
                    Render2D.textRight(g, String.valueOf(c.votes()), W - 6, y, lead ? t.accent : t.textMuted, false);
                    Render2D.bar(g, 6, y + 10, W - 12, 2, c.votes() / (float) total, ColorUtil.withAlpha(t.border, 0.6f),
                            lead ? t.accent : ColorUtil.withAlpha(t.textMuted, 0.8f));
                }
                y += 15;
            }
        }
        return y;
    }

    private int allServers(GuiGraphicsExtractor g, Theme t, Map<String, List<Event>> events, int y, boolean draw) {
        y = separator(g, t, y, draw);
        int total = 0;
        for (List<Event> l : events.values()) total += l.size();
        if (draw) {
            Render2D.text(g, "События", 6, y, t.textMuted);
            Render2D.textRight(g, String.valueOf(total), W - 6, y, t.textMuted, false);
        }
        y += 11;
        if (events.isEmpty()) {
            if (draw) Render2D.text(g, "нигде нет событий", 6, y, t.textMuted);
            return y + 11;
        }
        List<String> ids = new ArrayList<>(events.keySet());
        ids.sort(Comparator.comparing(id -> sortKey(serverName(id))));
        int rows = 0;
        for (String id : ids) {
            if (rows++ == 10) {
                if (draw) Render2D.text(g, "и ещё серверов: " + (ids.size() - 10), 6, y, t.textMuted);
                y += 11;
                break;
            }
            if (draw) {
                String name = Render2D.trim(serverName(id), 62);
                Render2D.text(g, name, 6, y, id.equals(currentServer) ? t.accent : t.textMuted);
                StringBuilder sb = new StringBuilder();
                int best = 0;
                for (Event e : events.get(id)) {
                    if (!sb.isEmpty()) sb.append(", ");
                    sb.append(e.name());
                    best = Math.max(best, Rarity.of(e.rare()).ordinal() == Rarity.UNKNOWN.ordinal() ? 0 : Rarity.of(e.rare()).ordinal());
                }
                int x = 70;
                Render2D.circle(g, x, y + 4, 2, Rarity.values()[best].color);
                Render2D.text(g, Render2D.trim(sb.toString(), W - x - 10), x + 5, y, t.text);
            }
            y += 11;
        }
        return y;
    }

    // ================================================================================================ формат

    static String rate(double r) {
        String s = r >= 1000 || r == Math.rint(r) ? String.format(Locale.ROOT, "%,.0f", r) : String.format(Locale.ROOT, "%,.2f", r);
        return s.replace(',', ' ');
    }

    static String ago(long time) {
        long s = Math.max(0, (System.currentTimeMillis() - time) / 1000);
        if (s < 60) return s + " с назад";
        if (s < 3600) return s / 60 + " мин назад";
        if (s < 86400) return s / 3600 + " ч назад";
        return s / 86400 + " д назад";
    }

    private static List<Trade> sampleTrades() {
        List<Trade> l = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 30; i++) l.add(new Trade(160_000 + 4_000 * Math.sin(i / 4.0) + i * 120, now - (30 - i) * 20_000L));
        return l;
    }
}
