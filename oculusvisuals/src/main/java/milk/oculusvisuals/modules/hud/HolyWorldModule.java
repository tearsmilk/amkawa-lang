package milk.oculusvisuals.modules.hud;

import milk.oculusvisuals.core.config.ConfigManager;
import milk.oculusvisuals.core.hud.HudModule;
import milk.oculusvisuals.core.hud.Notifications;
import milk.oculusvisuals.core.hud.Panels;
import milk.oculusvisuals.core.render.Gfx;
import milk.oculusvisuals.core.render.Render2D;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.KeybindSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.theme.Theme;
import milk.oculusvisuals.core.theme.ThemeManager;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.holyworld.CoinArchive;
import milk.oculusvisuals.holyworld.CoinChart;
import milk.oculusvisuals.holyworld.HwClient;
import milk.oculusvisuals.holyworld.HwParse;
import milk.oculusvisuals.holyworld.ModeDetector;
import milk.oculusvisuals.holyworld.Prime;
import milk.oculusvisuals.holyworld.HwModel.Candidate;
import milk.oculusvisuals.holyworld.HwModel.Event;
import milk.oculusvisuals.holyworld.HwModel.PrimeEvent;
import milk.oculusvisuals.holyworld.HwModel.Scheduled;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * HolyWorld: сделки по API (курс последней сделки, стрелка, изменение; это не курс биржи на сервере), события и голосования на текущем сервере — по публичному API
 * api.holyworld.me (только GET, без авторизации). Текущий сервер определяется по скорборду / табу / названию
 * сервера, иначе берётся из настройки. Видна только на HolyWorld; в редакторе HUD — с примерными данными.
 * Режим Prime (/v2/prime/*): сделки по API Prime, события, идущие сейчас, и расписание с обратным отсчётом; «Авто»
 * выбирает Lite / Prime по серверу (holyworld/ModeDetector).
 * <p>
 * История курса: API отдаёт только 100 последних сделок (Lite — минуты), поэтому модуль сам копит сделки Lite и Prime
 * в {@code config/oculusvisuals/holyworld/} (holyworld/CoinArchive), пока включён и игра запущена — на любом сервере
 * и даже в главном меню (настройка «Записывать историю сделок»). Большой график — страница меню «HolyWorld → Сделки по API».
 */
public class HolyWorldModule extends HudModule {
    private static final String AUTO = "Авто", PICKED = "Выбранный", ALL = "Все серверы";
    private static final String NONE = "Не выбран";
    private static final String KIND_AUTO = "Авто", KIND_LITE = "Lite", KIND_PRIME = "Prime";
    private static final int W = 156;

    private final SelectSetting kind = add(new SelectSetting("Режим", "Lite или Prime; «Авто» — по адресу, скорборду и табу сервера", KIND_AUTO, KIND_AUTO, KIND_LITE, KIND_PRIME)
            .onChange(v -> refresh()));
    private final SelectSetting mode = add(new SelectSetting("Сервер", "Авто — по скорборду и табу, иначе выбранный ниже; «Все серверы» — сводка событий", AUTO, AUTO, PICKED, ALL)
            .visibleWhen(() -> !kind.is(KIND_PRIME)));
    private final SelectSetting picked = add(new SelectSetting("Выбранный сервер", "Список приходит из API HolyWorld; в режиме «Авто» — запасной вариант", NONE, NONE)
            .dynamic().onChange(v -> refresh()).visibleWhen(() -> !kind.is(KIND_PRIME)));
    private final BooleanSetting showCoins = add(new BooleanSetting("Сделки по API", "Курс последней сделки по API (не курс биржи на сервере), стрелка и изменение; график — в меню «HolyWorld → Сделки по API»", true)
            .key("курс_монет"));
    private final BooleanSetting record = add(new BooleanSetting("Записывать историю сделок", "Копить сделки Lite и Prime для графика, пока игра запущена — на любом сервере", true));
    private final KeybindSetting chartKey = add(new KeybindSetting("Клавиша графика", "Открыть график сделок по API", KeybindSetting.NONE));
    private final BooleanSetting showEvents = add(new BooleanSetting("События", "Активные события на сервере (Lite)", true).visibleWhen(() -> !kind.is(KIND_PRIME)));
    private final BooleanSetting showVotings = add(new BooleanSetting("Голосования", "Кандидаты и голоса (Lite)", true).visibleWhen(() -> !kind.is(KIND_PRIME)));
    private final BooleanSetting showCurrent = add(new BooleanSetting("Сейчас идёт", "Prime: события, которые идут прямо сейчас, — сервер, статус, сколько идёт", true)
            .visibleWhen(() -> !kind.is(KIND_LITE)));
    private final BooleanSetting showSchedule = add(new BooleanSetting("Расписание", "Prime: ближайшие запуски событий с обратным отсчётом", true)
            .visibleWhen(() -> !kind.is(KIND_LITE)));
    private final NumberSetting scheduleRows = add(new NumberSetting("Строк расписания", "", 6, 1, 10, 1, "")
            .visibleWhen(() -> !kind.is(KIND_LITE) && showSchedule.on()));
    private final NumberSetting dataEvery = add(new NumberSetting("Обновление событий", "Как часто спрашивать события и голосования", 30, 15, 300, 5, " с"));
    private final NumberSetting coinsEvery = add(new NumberSetting("Обновление сделок", "", 15, 10, 300, 5, " с").visibleWhen(() -> showCoins.on() || record.on())
            .key("обновление_курса"));
    private final NumberSetting scheduleEvery = add(new NumberSetting("Обновление расписания", "Prime: как часто спрашивать расписание; отсчёт идёт локально каждую секунду", 60, 30, 600, 10, " с")
            .visibleWhen(() -> !kind.is(KIND_LITE)));
    private final BooleanSetting onlyHolyWorld = add(new BooleanSetting("Только на HolyWorld", "Показывать панель, только когда адрес сервера содержит holyworld", true));
    private final BooleanSetting notifyEvents = add(new BooleanSetting("Уведомлять о событиях", "Уведомление, когда на вашем сервере начинается новое событие", false)
            .visibleWhen(() -> !kind.is(KIND_PRIME)));
    private final BooleanSetting notifyPrime = add(new BooleanSetting("Уведомлять о Prime-событиях", "За несколько минут до события из расписания и при его старте", false)
            .visibleWhen(() -> !kind.is(KIND_LITE)));
    private final NumberSetting notifyBefore = add(new NumberSetting("Предупреждать за", "", 5, 1, 60, 1, " мин")
            .visibleWhen(() -> !kind.is(KIND_LITE) && notifyPrime.on()));
    private final BooleanSetting background = add(new BooleanSetting("Фон", "", true));
    private final ColorSetting bgColor = add(new ColorSetting("Цвет фона", "Тёмно-серый по умолчанию; прозрачность — ползунком альфы", 0xE61C1C20, true).visibleWhen(background::on));
    private final BooleanSetting outline = add(new BooleanSetting("Обводка", "", true).visibleWhen(background::on));
    private final ColorSetting outlineColor = add(new ColorSetting("Цвет обводки", "", 0xCCFFFFFF, true).visibleWhen(() -> background.on() && outline.on()));

    private final HwClient api = new HwClient();
    private CoinArchive archive;
    private Map<String, String> optionsFor;              // для какого списка серверов уже собраны варианты настройки
    private volatile String currentServer;                // id сервера, о котором панель (null — неизвестен)
    private String detected;                              // последний определённый по тексту (держится до отключения)
    private int detectTimer;
    private final Set<String> knownEvents = new HashSet<>();
    private boolean eventsSeeded;
    private volatile ModeDetector.Kind detectedKind;      // режим, найденный «Авто» (держится, пока не найдётся другой)
    private final Set<String> primeKnown = new HashSet<>();       // uuid текущих событий Prime, о которых уже знаем
    private boolean primeSeeded;
    private final Set<String> primeNotified = new HashSet<>();    // «pre:id:время» / «start:id:время» — уже уведомили
    private final Map<String, Long> primeStartedAt = new HashMap<>(); // ключ события → когда уведомили о старте
    private int primeNotifyTimer;

    public HolyWorldModule() {
        super("HolyWorld", "HolyWorld", "Сделки по API, события, голосования и расписание Prime — по публичному API HolyWorld", 0.012, 0.3);
    }

    @Override public boolean holyWorld() { return true; }

    private void refresh() { api.refreshSoon(); ConfigManager.markDirty(); }

    @Override public void onEnable() { api.refreshSoon(); }

    @Override public void onDisable() { if (archive != null) archive.saveNow(); }

    // ================================================================================================ история курса

    /** Локальная история курса (создаётся при первом обращении, файлы — в папке конфига). */
    public synchronized CoinArchive archive() {
        if (archive == null) {
            java.nio.file.Path root = ConfigManager.root();
            archive = new CoinArchive(root == null ? null : root.resolve("holyworld"));
            api.onTrades((l, at) -> archive.lite.add(l, at), (l, at) -> archive.prime.add(l, at));
        }
        return archive;
    }

    public boolean recording() { return isEnabled() && !isBlocked() && record.on(); }

    /** Режим панели сейчас — Prime (для страницы графика: какой курс показать по умолчанию). */
    public boolean primeNow() { return prime(); }

    /** Опрос интервала курса (для подписи на странице графика). */
    public int coinsEverySeconds() { return coinsEvery.getInt(); }

    /**
     * Каждый тик клиента, и в мире, и в меню: запись истории курса. Lite — с интервалом «Обновление сделок», Prime
     * (сделки там редкие, 100 штук — это дни) — не чаще раза в минуту. Не зависит от «Только на HolyWorld».
     */
    public void backgroundTick() {
        if (!recording()) return;
        CoinArchive a = archive();
        a.ensureLoaded();
        long now = System.currentTimeMillis();
        api.pollLiteTrades(now, coinsEvery.getInt() * 1000L);
        api.pollPrimeTrades(now, Math.max(60_000L, coinsEvery.getInt() * 1000L));
        a.tick(now);
    }

    /** Выход из игры: дописать историю. */
    public void shutdown() { if (archive != null) archive.saveNow(); }

    /** Клавиша графика (KeybindSetting.NONE — не назначена). */
    public int chartKey() { return isEnabled() && !isBlocked() ? chartKey.get() : KeybindSetting.NONE; }

    @Override public void onDisconnect() {
        detected = null;
        detectedKind = null;
        currentServer = null;
        synchronized (knownEvents) { knownEvents.clear(); eventsSeeded = false; }
        resetPrimeNotify();
    }

    private void resetPrimeNotify() {
        synchronized (primeKnown) { primeKnown.clear(); primeSeeded = false; primeNotified.clear(); primeStartedAt.clear(); }
    }

    /** Режим, в котором сейчас работает панель: из настройки или найденный «Авто» (по умолчанию — Lite). */
    private boolean prime() {
        if (kind.is(KIND_PRIME)) return true;
        if (kind.is(KIND_LITE)) return false;
        return detectedKind == ModeDetector.Kind.PRIME;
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
        boolean prime = prime();
        if (!prime) {
            api.poll(now, active && (showEvents.on() || mode.is(ALL) || notifyEvents.on()), active && showVotings.on() && !mode.is(ALL),
                    active && showCoins.on(), dataEvery.getInt() * 1000L, coinsEvery.getInt() * 1000L, this::onEventsFetched);
        } else {
            if (kind.is(KIND_AUTO)) api.pollServers(now);             // чтобы «Авто» узнало Lite-сервер, если перейдём на него
            api.pollPrime(now, active && showCoins.on(), active && (showCurrent.on() || notifyPrime.on()),
                    active && (showSchedule.on() || notifyPrime.on()), coinsEvery.getInt() * 1000L, dataEvery.getInt() * 1000L,
                    scheduleEvery.getInt() * 1000L, this::onPrimeCurrent);
            if (active && --primeNotifyTimer <= 0) { primeNotifyTimer = 20; primeTimetableNotify(now); }  // раз в секунду
        }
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
            if (mc().level != null) {
                List<String> texts = gatherTexts();
                String d = servers == null ? null : ServerMatcher.match(servers, texts);
                if (d != null) detected = d;
                var sd = mc().getCurrentServer();
                ModeDetector.Kind k = ModeDetector.detect(sd == null ? null : sd.ip, d, texts);
                if (k != null && k != detectedKind) {
                    detectedKind = k;
                    if (kind.is(KIND_AUTO)) { api.refreshSoon(); resetPrimeNotify(); }
                }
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

    /** Новые события Prime, идущие сейчас → уведомление о старте (первый ответ только запоминается). Сетевой поток. */
    private void onPrimeCurrent(List<PrimeEvent> list) {
        List<PrimeEvent> fresh = new ArrayList<>();
        long now = System.currentTimeMillis();
        synchronized (primeKnown) {
            for (PrimeEvent e : list) {
                if (!primeKnown.add(e.uuid()) || !primeSeeded) continue;
                // о старте этого события уже сказало расписание — второй раз не нужно
                Long told = primeStartedAt.get(Prime.key(e.template()));
                if (told != null && now - told < 10 * 60_000L) continue;
                primeStartedAt.put(Prime.key(e.template()), now);
                fresh.add(e);
            }
            primeSeeded = true;
        }
        if (!notifyPrime.on() || !isEnabled() || !shouldShow() || !prime()) return;
        for (PrimeEvent e : fresh) {
            Notifications.push("HolyWorld Prime", "Началось: " + Prime.name(e.template()) + (e.server().isEmpty() ? "" : " · " + e.server()),
                    Notifications.Type.INFO, 5000);
        }
    }

    /** Раз в секунду по расписанию (без запросов): «через N мин» и «началось». */
    private void primeTimetableNotify(long now) {
        if (!notifyPrime.on()) return;
        long before = notifyBefore.getInt() * 60_000L;
        for (Scheduled s : Prime.upcoming(api.primeTimetable(), now)) {
            long left = s.time() - now;
            String name = Prime.name(s.id());
            synchronized (primeKnown) {
                if (left > 0 && left <= before && primeNotified.add("pre:" + s.id() + ":" + s.time())) {
                    long min = Math.max(1, (left + 59_999) / 60_000);
                    Notifications.push("HolyWorld Prime", name + " — через " + min + " мин", Notifications.Type.INFO, 5000);
                }
                // старт: только если застали момент (не позже минуты), чтобы не сыпать уведомления о прошедшем при входе
                if (left <= 0 && left > -60_000 && primeNotified.add("start:" + s.id() + ":" + s.time())) {
                    Long told = primeStartedAt.get(Prime.key(s.id()));
                    if (told == null || now - told >= 10 * 60_000L) {
                        primeStartedAt.put(Prime.key(s.id()), now);
                        Notifications.push("HolyWorld Prime", "Началось: " + name, Notifications.Type.INFO, 5000);
                    }
                }
            }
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
        try { if (prime()) drawPrime(g, editor); else drawPanel(g, editor); } finally { g.pose().popMatrix(); }
    }

    private final milk.oculusvisuals.core.util.Anim tabHide = new milk.oculusvisuals.core.util.Anim(0, 12f);
    private final BooleanSetting hideOnTab = add(new BooleanSetting("Прятать при TAB", "Уезжает за край экрана, пока открыт список игроков", true));

    private void drawPanel(GuiGraphicsExtractor g, boolean editor) {
        Theme t = ThemeManager.current();
        List<Trade> trades = HwParse.withoutOutliers(api.trades());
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
            if (draw) frame(g, h);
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

    /** Фон панели нужной высоты: тень, тёмная подложка и обводка из настроек. */
    private void frame(GuiGraphicsExtractor g, int h) {
        setSize(W, h);
        if (!background.on()) return;
        Gfx.shadow(g, 0, 2, W, h, 8, 8, 0x55000000);
        Gfx.rect(g, 0, 0, W, h, 8, bgColor.get());
        if (outline.on()) Gfx.outline(g, 0, 0, W, h, 8, 1f, outlineColor.get());
    }

    // ------------------------------------------------------------------------------------------------ Prime

    private void drawPrime(GuiGraphicsExtractor g, boolean editor) {
        Theme t = ThemeManager.current();
        long now = System.currentTimeMillis();
        List<Trade> trades = HwParse.withoutOutliers(api.primeTrades());
        List<PrimeEvent> current = api.primeCurrent();
        Map<String, Long> timetable = api.primeTimetable();
        boolean sample = editor && trades == null && current == null && timetable == null;
        if (sample) {
            trades = samplePrimeTrades();
            current = List.of(new PrimeEvent("s1", "Prime #1", "events", "bosses", "RUNNING", now - 15 * 60_000L, now - 12 * 60_000L - 30_000L));
            timetable = Map.of("pandora_box", now + 45_000L, "golden_bob", now + 2 * 3_600_000L + 15 * 60_000L,
                    "ancient_city", now + 26 * 60_000L, "test_chamber", now + 5 * 3_600_000L, "new_year", now + 9 * 3_600_000L + 30 * 60_000L);
        }
        int h = 0;
        boolean draw = false;
        for (int pass = 0; pass < 2; pass++) {
            if (draw) frame(g, h);
            int y = 5;
            if (draw) {
                Render2D.text(g, "HolyWorld", 6, y, t.text);
                Render2D.circle(g, W - 8, y + 4, 2, api.primeAnyFailed() && !sample ? t.danger : t.success);
                Render2D.textRight(g, kind.is(KIND_AUTO) ? "Prime · авто" : "Prime", W - 14, y, t.textMuted, false);
            }
            y += 12;
            if (!sample && api.primeOffline()) {
                if (draw) Render2D.text(g, "нет связи с API", 6, y, t.danger);
                y += 12;
            }
            if (showCoins.on() && trades != null && !trades.isEmpty()) y = coins(g, t, trades, y, draw, sample);
            if (showCurrent.on() && current != null) y = primeCurrentSection(g, t, current, now, y, draw);
            if (showSchedule.on() && timetable != null) y = scheduleSection(g, t, Prime.upcoming(timetable, now), now, y, draw);
            h = y + 3;
            draw = true;
        }
    }

    private int primeCurrentSection(GuiGraphicsExtractor g, Theme t, List<PrimeEvent> list, long now, int y, boolean draw) {
        y = separator(g, t, y, draw);
        if (draw) {
            Render2D.text(g, "Сейчас идёт", 6, y, t.textMuted);
            if (!list.isEmpty()) Render2D.textRight(g, String.valueOf(list.size()), W - 6, y, t.textMuted, false);
        }
        y += 11;
        if (list.isEmpty()) {
            if (draw) Render2D.text(g, "сейчас ничего не идёт", 6, y, ColorUtil.withAlpha(t.textMuted, 0.8f));
            return y + 11;
        }
        int shown = 0;
        for (PrimeEvent e : list) {
            if (shown++ == 4) {
                if (draw) Render2D.text(g, "и ещё " + (list.size() - 4), 6, y, t.textMuted);
                y += 11;
                break;
            }
            if (draw) {
                int c = e.running() ? t.success : 0xFFE0A93A;
                String st = Prime.state(e, now);
                int sw = Render2D.width(st);
                Render2D.circle(g, 8, y + 4, 2, c);
                Render2D.text(g, Render2D.trim(Prime.name(e.template()), W - 24 - sw), 13, y, t.text);
                Render2D.textRight(g, st, W - 6, y, e.running() ? t.success : t.textMuted, false);
                if (!e.server().isEmpty()) Render2D.text(g, Render2D.trim(e.server(), W - 19), 13, y + 10, t.textMuted);
            }
            y += e.server().isEmpty() ? 12 : 22;
        }
        return y;
    }

    private int scheduleSection(GuiGraphicsExtractor g, Theme t, List<Scheduled> list, long now, int y, boolean draw) {
        y = separator(g, t, y, draw);
        if (draw) Render2D.text(g, "Расписание", 6, y, t.textMuted);
        y += 11;
        if (list.isEmpty()) {
            if (draw) Render2D.text(g, "нет ближайших событий", 6, y, ColorUtil.withAlpha(t.textMuted, 0.8f));
            return y + 11;
        }
        long soon = Math.max(10 * 60_000L, notifyBefore.getInt() * 60_000L);
        for (Scheduled s : list.subList(0, Math.min(scheduleRows.getInt(), list.size()))) {
            if (draw) {
                long left = s.time() - now;
                String cd = Prime.countdown(left);
                int cw = Render2D.width(cd);
                int col = left <= 0 ? t.success : left <= soon ? t.accent : t.textMuted;
                Render2D.text(g, Render2D.trim(Prime.name(s.id()), W - 16 - cw), 6, y, t.text);
                Render2D.textRight(g, cd, W - 6, y, col, false);
            }
            y += 11;
        }
        return y + 1;
    }

    private int separator(GuiGraphicsExtractor g, Theme t, int y, boolean draw) {
        if (draw) Render2D.rect(g, 6, y, W - 12, 1, ColorUtil.withAlpha(t.border, 0.7f));
        return y + 4;
    }

    private int coins(GuiGraphicsExtractor g, Theme t, List<Trade> trades, int y, boolean draw, boolean sample) {
        y = separator(g, t, y, draw);
        // стрелка, знак и цвет процента — из одного сравнения: последняя сделка против медианы начала окна
        Trade last = trades.get(trades.size() - 1);
        double base = HwParse.changeBase(trades);
        int dir = HwParse.direction(base, last.rate());
        double change = dir == 0 ? 0 : (last.rate() - base) / base * 100;
        int up = 0xFF5FB36A, down = 0xFFE05A4F;
        if (draw) {
            Render2D.text(g, "Сделки по API", 6, y, t.textMuted);
            Render2D.textRight(g, ago(sample ? System.currentTimeMillis() - 12_000 : last.time()), W - 6, y, t.textMuted, false);
            String rate = rate(last.rate());
            Render2D.textScaled(g, rate, 6, y + 11, 1.35f, t.text, false);
            int ax = 6 + Math.round(Render2D.widthF(rate) * 1.35f) + 6, ay = y + 16;
            if (dir != 0) {
                int c = dir > 0 ? up : down;
                if (dir > 0) Gfx.triangle(g, ax, ay + 3, ax + 6, ay + 3, ax + 3, ay - 2, 0.5f, c);
                else Gfx.triangle(g, ax, ay - 2, ax + 6, ay - 2, ax + 3, ay + 3, 0.5f, c);
                Render2D.text(g, percent(change), ax + 9, y + 13, c);
            } else if (trades.size() >= 2) {
                Render2D.text(g, percent(0), ax, y + 13, t.textMuted);
            }
        }
        return y + 26;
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

    static String rate(double r) { return CoinChart.rate(r); }

    /** «+1,2 %», «−3,4 %», «0,0 %» — знак явно, минус типографский. */
    static String percent(double pct) {
        String v = String.format(Locale.ROOT, "%.1f", Math.abs(pct)).replace('.', ',');
        return (v.equals("0,0") ? "" : pct > 0 ? "+" : "−") + v + " %";
    }

    static String ago(long time) {
        long s = Math.max(0, (System.currentTimeMillis() - time) / 1000);
        if (s < 60) return s + " с назад";
        if (s < 3600) return s / 60 + " мин назад";
        if (s < 86400) return s / 3600 + " ч назад";
        return s / 86400 + " д назад";
    }

    private static List<Trade> samplePrimeTrades() {
        List<Trade> l = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 30; i++) l.add(new Trade(12_000 + 600 * Math.sin(i / 3.0) + i * 15, now - (30 - i) * 60_000L));
        return l;
    }

    private static List<Trade> sampleTrades() {
        List<Trade> l = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (int i = 0; i < 30; i++) l.add(new Trade(160_000 + 4_000 * Math.sin(i / 4.0) + i * 120, now - (30 - i) * 20_000L));
        return l;
    }
}
