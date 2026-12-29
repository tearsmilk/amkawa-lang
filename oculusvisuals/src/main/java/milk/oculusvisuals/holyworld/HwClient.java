package milk.oculusvisuals.holyworld;

import com.google.gson.JsonElement;
import milk.oculusvisuals.holyworld.HwModel.Event;
import milk.oculusvisuals.holyworld.HwModel.PrimeEvent;
import milk.oculusvisuals.holyworld.HwModel.Trade;
import milk.oculusvisuals.holyworld.HwModel.Voting;
import milk.oculusvisuals.music.api.Http;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Опрос публичного API HolyWorld с кэшем. Запросы асинхронные (общий сетевой пул Http.POOL), каждый ресурс
 * опрашивается не чаще своего интервала и не параллельно сам с собой; после ошибки интервал растёт (до 5 минут),
 * чтобы не долбить API, пока оно недоступно. Lite — /v1/*, Prime — /v2/prime/*; ответ неожиданной формы (разбор
 * вернул null, например problem+json) считается ошибкой и не затирает кэш. Последние удачные данные остаются в кэше и показываются дальше.
 */
public final class HwClient {
    public static final String BASE = "https://api.holyworld.me/v1";
    /** Prime: тот же хост, версия v2 (публичные GET без авторизации). */
    public static final String PRIME = "https://api.holyworld.me/v2/prime";
    private static final String UA = "OculusVisuals-HolyWorld/1.0";
    private static final long SERVERS_EVERY_MS = 10 * 60_000L;
    private static final long MAX_BACKOFF_MS = 5 * 60_000L;
    /** Больше 100 сделок API не отдаёт ни в Lite, ни в Prime. */
    public static final int TRADES_LIMIT = 100;

    /** Свежие сделки Lite / Prime и время ответа (сетевой поток) — для локальной истории курса. */
    public interface TradesListener { void accept(List<Trade> trades, long fetchedAt); }

    private volatile TradesListener onLiteTrades, onPrimeTrades;

    public void onTrades(TradesListener lite, TradesListener prime) { onLiteTrades = lite; onPrimeTrades = prime; }

    /** Один опрашиваемый ресурс: данные, время следующего запроса, признак ошибки. */
    private static final class Slot<T> {
        volatile T data;
        volatile long nextAt;
        volatile long okAt;
        volatile boolean failed;
        volatile boolean inFlight;
        int failures;
    }

    private final Slot<Map<String, String>> servers = new Slot<>();
    private final Slot<Map<String, List<Event>>> events = new Slot<>();
    private final Slot<Map<String, List<Voting>>> votings = new Slot<>();
    private final Slot<List<Trade>> trades = new Slot<>();

    private final Slot<List<Trade>> primeTrades = new Slot<>();
    private final Slot<List<PrimeEvent>> primeCurrent = new Slot<>();
    private final Slot<Map<String, Long>> primeTimetable = new Slot<>();

    public Map<String, String> servers() { return servers.data; }
    public List<Trade> primeTrades() { return primeTrades.data; }
    public List<PrimeEvent> primeCurrent() { return primeCurrent.data; }
    public Map<String, Long> primeTimetable() { return primeTimetable.data; }
    public Map<String, List<Event>> events() { return events.data; }
    public Map<String, List<Voting>> votings() { return votings.data; }
    public List<Trade> trades() { return trades.data; }

    /** Нет связи: последний запрос хоть одного нужного ресурса упал, и свежих данных нет. */
    public boolean offline() {
        return servers.failed && servers.data == null || events.failed && events.data == null || trades.failed && trades.data == null;
    }

    public boolean anyFailed() { return servers.failed || events.failed || votings.failed || trades.failed; }

    /** Prime: нет связи — упал запрос и никаких данных Prime ещё нет. */
    public boolean primeOffline() {
        boolean failed = primeTrades.failed || primeCurrent.failed || primeTimetable.failed;
        return failed && primeTrades.data == null && primeCurrent.data == null && primeTimetable.data == null;
    }

    public boolean primeAnyFailed() { return primeTrades.failed || primeCurrent.failed || primeTimetable.failed; }

    /** Только список серверов Lite (нужен режиму «Авто», чтобы узнать Lite-сервер по скорборду). */
    public void pollServers(long now) {
        fetch(servers, now, SERVERS_EVERY_MS, BASE + "/servers", HwParse::servers, null);
    }

    /**
     * Prime, вызывать с тика: курс (tradesEveryMs), события, идущие сейчас (currentEveryMs), расписание (timetableEveryMs).
     * onCurrent — свежий список текущих событий (сетевой поток, только лёгкая работа).
     */
    public void pollPrime(long now, boolean wantTrades, boolean wantCurrent, boolean wantTimetable,
                          long tradesEveryMs, long currentEveryMs, long timetableEveryMs, Consumer<List<PrimeEvent>> onCurrent) {
        if (wantTrades) pollPrimeTrades(now, tradesEveryMs);
        if (wantCurrent) fetch(primeCurrent, now, currentEveryMs, PRIME + "/events/current", HwParse::primeCurrent, onCurrent);
        if (wantTimetable) fetch(primeTimetable, now, timetableEveryMs, PRIME + "/events/timetable", HwParse::timetable, null);
    }

    /**
     * Вызывать с тика: запускает просроченные запросы. dataEveryMs — события и голосования, tradesEveryMs — курс.
     * onEvents получает свежие события (в клиентском потоке не гарантируется — только для лёгкой работы).
     */
    public void poll(long now, boolean wantEvents, boolean wantVotings, boolean wantTrades, long dataEveryMs, long tradesEveryMs,
                     Consumer<Map<String, List<Event>>> onEvents) {
        pollServers(now);
        if (wantEvents) fetch(events, now, dataEveryMs, BASE + "/events", e -> HwParse.events(e, null), onEvents);
        if (wantVotings) fetch(votings, now, dataEveryMs, BASE + "/votings", e -> HwParse.votings(e, null), null);
        if (wantTrades) pollLiteTrades(now, tradesEveryMs);
    }

    /** Только курс Lite (запись истории идёт и вне HolyWorld-сервера). */
    public void pollLiteTrades(long now, long everyMs) {
        fetch(trades, now, everyMs, BASE + "/coins-trades?limit=" + TRADES_LIMIT, HwParse::trades, l -> {
            TradesListener c = onLiteTrades;
            if (c != null) c.accept(l, System.currentTimeMillis());
        });
    }

    /** Только курс Prime. */
    public void pollPrimeTrades(long now, long everyMs) {
        fetch(primeTrades, now, everyMs, PRIME + "/coins/trades?limit=" + TRADES_LIMIT, HwParse::trades, l -> {
            TradesListener c = onPrimeTrades;
            if (c != null) c.accept(l, System.currentTimeMillis());
        });
    }

    /** Сбросить расписание (например, сменили настройки или зашли на сервер) — следующий poll спросит сразу. */
    public void refreshSoon() {
        for (Slot<?> s : List.of(events, votings, trades, primeTrades, primeCurrent, primeTimetable)) { s.nextAt = 0; }
        if (servers.data == null) servers.nextAt = 0;
    }

    private <T> void fetch(Slot<T> slot, long now, long everyMs, String url, Function<JsonElement, T> parse, Consumer<T> after) {
        if (slot.inFlight || now < slot.nextAt) return;
        slot.inFlight = true;
        slot.nextAt = now + everyMs;
        CompletableFuture<JsonElement> f;
        try {
            f = Http.json(Http.request(url).timeout(Duration.ofSeconds(8)).setHeader("User-Agent", UA).GET().build());
        } catch (Exception e) {
            fail(slot, now, everyMs);
            return;
        }
        f.whenComplete((json, err) -> {
            long t = System.currentTimeMillis();
            if (err != null) { fail(slot, t, everyMs); return; }
            try {
                T data = parse.apply(json);
                if (data == null) throw new IllegalStateException("неожиданная форма ответа");
                slot.data = data;
                slot.okAt = t;
                slot.failed = false;
                slot.failures = 0;
                slot.nextAt = t + everyMs;
                if (after != null) after.accept(data);
            } catch (Exception e) {
                fail(slot, t, everyMs);
                return;
            } finally {
                slot.inFlight = false;
            }
        });
    }

    private static void fail(Slot<?> slot, long now, long everyMs) {
        slot.failed = true;
        slot.failures = Math.min(slot.failures + 1, 6);
        slot.nextAt = now + Math.min(MAX_BACKOFF_MS, everyMs << slot.failures);
        slot.inFlight = false;
    }
}
