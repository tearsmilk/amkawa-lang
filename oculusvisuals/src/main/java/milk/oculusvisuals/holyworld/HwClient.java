package milk.oculusvisuals.holyworld;

import com.google.gson.JsonElement;
import milk.oculusvisuals.holyworld.HwModel.Event;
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
 * чтобы не долбить API, пока оно недоступно. Последние удачные данные остаются в кэше и показываются дальше.
 */
public final class HwClient {
    public static final String BASE = "https://api.holyworld.me/v1";
    private static final String UA = "OculusVisuals-HolyWorld/1.0";
    private static final long SERVERS_EVERY_MS = 10 * 60_000L;
    private static final long MAX_BACKOFF_MS = 5 * 60_000L;
    public static final int TRADES_LIMIT = 30;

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

    public Map<String, String> servers() { return servers.data; }
    public Map<String, List<Event>> events() { return events.data; }
    public Map<String, List<Voting>> votings() { return votings.data; }
    public List<Trade> trades() { return trades.data; }

    /** Нет связи: последний запрос хоть одного нужного ресурса упал, и свежих данных нет. */
    public boolean offline() {
        return servers.failed && servers.data == null || events.failed && events.data == null || trades.failed && trades.data == null;
    }

    public boolean anyFailed() { return servers.failed || events.failed || votings.failed || trades.failed; }

    /**
     * Вызывать с тика: запускает просроченные запросы. dataEveryMs — события и голосования, tradesEveryMs — курс.
     * onEvents получает свежие события (в клиентском потоке не гарантируется — только для лёгкой работы).
     */
    public void poll(long now, boolean wantEvents, boolean wantVotings, boolean wantTrades, long dataEveryMs, long tradesEveryMs,
                     Consumer<Map<String, List<Event>>> onEvents) {
        fetch(servers, now, SERVERS_EVERY_MS, BASE + "/servers", HwParse::servers, null);
        if (wantEvents) fetch(events, now, dataEveryMs, BASE + "/events", e -> HwParse.events(e, null), onEvents);
        if (wantVotings) fetch(votings, now, dataEveryMs, BASE + "/votings", e -> HwParse.votings(e, null), null);
        if (wantTrades) fetch(trades, now, tradesEveryMs, BASE + "/coins-trades?limit=" + TRADES_LIMIT, HwParse::trades, null);
    }

    /** Сбросить расписание (например, сменили настройки или зашли на сервер) — следующий poll спросит сразу. */
    public void refreshSoon() {
        for (Slot<?> s : List.of(events, votings, trades)) { s.nextAt = 0; }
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
