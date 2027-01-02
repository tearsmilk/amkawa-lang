package milk.oculusvisuals.core.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.OculusVisuals;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * HolyWorld In-Game API, модуль «Feature Control» (канал {@code liteapi:feature-control}): сервер говорит, какие функции
 * мода на нём запрещены, а мод их прячет. Здесь только логика без игры и сети — очередь функций, лимит запросов,
 * разбор ответов и блок-лист текущего подключения; пакеты шлёт и принимает {@link FeatureNet}.
 *
 * <p>Как работает: при входе на сервер в очередь попадает полный список функций ({@link Features#all()}); раз в тик
 * {@link #tick()} отправляет очередь одним запросом, если сервер поддерживает канал, нет запроса в полёте и с прошлого
 * запроса прошло не меньше {@link #RATE_LIMIT_MS} (лимит сервера — 1 запрос в 10 с на игрока). Функция, включённая
 * позже и ещё не проверенная, тоже встаёт в очередь ({@link #noteUsed}). Ответ ждём {@link #TIMEOUT_MS}; без ответа
 * или при RATE_LIMITED функции возвращаются в очередь (не больше {@link #MAX_FAILURES} неудач за подключение —
 * дальше перестаём спрашивать, опроса в цикле нет). Блок-лист живёт до выхода с сервера ({@link #reset()}).
 */
public final class FeatureControl {
    public static final String CHANNEL_NAMESPACE = "liteapi";
    public static final String CHANNEL_PATH = "feature-control";
    /** Имя клиента для сервера; не меняется между версиями мода. */
    public static final String CLIENT = "oculusvisuals";
    public static final String METHOD = "checkFeatures";
    public static final long RATE_LIMIT_MS = 10_000;
    public static final long TIMEOUT_MS = 5_000;
    public static final int MAX_FAILURES = 3;
    /** Сколько байт JSON кладём в один пакет (у клиентского custom payload предел 32767). */
    public static final int MAX_PACKET_BYTES = 30_000;

    /** Куда уходят запросы: в игре — plugin message на канал, в тестах — список. */
    public interface Transport {
        /** Поддерживает ли текущий сервер канал (зарегистрировал его). */
        boolean available();
        void send(String json);
    }

    // --- разобранные сообщения сервера -----------------------------------------------------------
    public sealed interface Message permits Response, Push, Invalid {}
    /** Ответ на запрос: ok + blocklist или ошибка (error — код, message может отсутствовать). */
    public record Response(String id, boolean ok, List<String> blocklist, String error, String message) implements Message {}
    /** Push-событие сервера без запроса (пока только логируем). */
    public record Push(String event, JsonObject payload) implements Message {}
    public record Invalid(String reason) implements Message {}

    private static final FeatureControl INSTANCE = new FeatureControl(System::currentTimeMillis);
    public static FeatureControl get() { return INSTANCE; }

    /** Заблокирована ли функция на текущем сервере (короткий путь для UI и модулей). */
    public static boolean blocked(String feature) { return INSTANCE.isBlocked(feature); }

    private final LongSupplier clock;
    private Transport transport;
    private Supplier<Collection<String>> catalog = List::of;
    private Runnable onChange = () -> {};

    private final Set<String> blocked = new LinkedHashSet<>();
    private final Set<String> checked = new LinkedHashSet<>();
    private final Set<String> queue = new LinkedHashSet<>();
    private boolean connected;
    private String inflightId;
    private List<String> inflight = List.of();
    private long inflightAt;
    private long lastSent = Long.MIN_VALUE / 2;
    private int failures;
    private volatile Set<String> blockedView = Set.of();

    public FeatureControl(LongSupplier clock) { this.clock = clock; }

    public synchronized void setTransport(Transport t) { this.transport = t; }
    /** Полный список функций мода, который уходит серверу при входе. */
    public synchronized void setCatalog(Supplier<Collection<String>> c) { this.catalog = c; }
    /** Вызывается при изменении блок-листа (на том же потоке, что и разбор ответа). */
    public synchronized void setOnChange(Runnable r) { this.onChange = r == null ? () -> {} : r; }

    public static String normalize(String feature) { return feature == null ? "" : feature.trim().toLowerCase(Locale.ROOT); }

    // --- жизненный цикл подключения --------------------------------------------------------------
    /** Вошли на сервер: ставим в очередь весь список функций. Запрос уйдёт в {@link #tick()}, когда канал доступен. */
    public synchronized void onJoin() {
        connected = true;
        for (String f : catalog.get()) enqueue(f);
    }

    /** Вышли с сервера: блок-лист и всё остальное сбрасываются, модули возвращаются в прежнее состояние. */
    public void reset() {
        boolean changed;
        synchronized (this) {
            changed = !blocked.isEmpty();
            blocked.clear();
            checked.clear();
            queue.clear();
            inflight = List.of();
            inflightId = null;
            failures = 0;
            connected = false;
            blockedView = Set.of();
            // lastSent не сбрасываем: лимит сервера считается по игроку, а не по подключению
        }
        if (changed) fireChange();
    }

    /** Функцию включили: если на этом подключении её ещё не проверяли — проверим со следующим запросом. */
    public synchronized void noteUsed(String feature) {
        if (connected) enqueue(feature);
    }

    private void enqueue(String feature) {
        String f = normalize(feature);
        if (f.isEmpty() || checked.contains(f) || inflight.contains(f)) return;
        queue.add(f);
    }

    /** Раз в тик: таймаут запроса в полёте и отправка очереди с учётом лимита. */
    public void tick() {
        String json;
        synchronized (this) {
            long now = clock.getAsLong();
            if (inflightId != null && now - inflightAt >= TIMEOUT_MS) {
                OculusVisuals.LOGGER.warn("Feature Control: сервер не ответил за {} с", TIMEOUT_MS / 1000);
                fail();
            }
            if (!connected || queue.isEmpty() || inflightId != null || failures >= MAX_FAILURES) return;
            if (now - lastSent < RATE_LIMIT_MS) return;
            if (transport == null || !transport.available()) return;
            List<String> batch = takeBatch(new ArrayList<>(queue));
            queue.removeAll(batch);
            inflightId = UUID.randomUUID().toString();
            inflight = List.copyOf(batch);
            inflightAt = now;
            lastSent = now;
            json = requestJson(inflightId, inflight);
            try {
                transport.send(json);
            } catch (RuntimeException e) {
                OculusVisuals.LOGGER.warn("Feature Control: не удалось отправить запрос", e);
                fail();
                return;
            }
        }
        OculusVisuals.LOGGER.debug("Feature Control: запрос {}", json);
    }

    /** Запрос не удался (таймаут, RATE_LIMITED, ошибка отправки): функции снова в очередь, следующий — по лимиту. */
    private void fail() {
        failures++;
        if (failures < MAX_FAILURES) queue.addAll(inflight);
        else OculusVisuals.LOGGER.warn("Feature Control: {} неудачных запросов подряд, больше не спрашиваем до переподключения", failures);
        inflight = List.of();
        inflightId = null;
    }

    /** Сколько функций влезает в один пакет: делим длинный список, остаток уйдёт следующим запросом через 10 с. */
    static List<String> takeBatch(List<String> features) {
        List<String> out = new ArrayList<>();
        int size = requestJson(UUID.randomUUID().toString(), List.of()).getBytes(StandardCharsets.UTF_8).length;
        for (String f : features) {
            // строка в кавычках с экранированием + запятая
            int add = new com.google.gson.JsonPrimitive(f).toString().getBytes(StandardCharsets.UTF_8).length + (out.isEmpty() ? 0 : 1);
            if (!out.isEmpty() && size + add > MAX_PACKET_BYTES) break;
            out.add(f);
            size += add;
        }
        return out;
    }

    // --- входящие пакеты ---------------------------------------------------------------------------
    /** Пакет с канала (строка UTF-8 JSON). */
    public void onPacket(String json) {
        Message msg = parse(json);
        switch (msg) {
            case Response r -> onResponse(r);
            case Push p -> OculusVisuals.LOGGER.info("Feature Control: событие сервера «{}» {}", p.event(), p.payload());
            case Invalid i -> OculusVisuals.LOGGER.warn("Feature Control: непонятный пакет ({}): {}", i.reason(), shorten(json));
        }
    }

    void onResponse(Response r) {
        boolean changed = false;
        synchronized (this) {
            if (inflightId == null || !inflightId.equals(r.id())) {
                OculusVisuals.LOGGER.debug("Feature Control: ответ на неизвестный запрос {}", r.id());
                return;
            }
            List<String> sent = inflight;
            inflight = List.of();
            inflightId = null;
            if (!r.ok()) {
                OculusVisuals.LOGGER.warn("Feature Control: ошибка {}{}", r.error(), r.message() == null ? "" : " — " + r.message());
                if ("RATE_LIMITED".equals(r.error())) {
                    inflight = sent;
                    fail();
                } else {
                    // BAD_REQUEST / NOT_FOUND / INTERNAL_ERROR: повтор ничего не даст — считаем проверенными
                    checked.addAll(sent);
                }
                return;
            }
            failures = 0;
            Set<String> deny = new LinkedHashSet<>();
            for (String f : r.blocklist()) deny.add(normalize(f));
            for (String f : sent) {
                checked.add(f);
                changed |= deny.contains(f) ? blocked.add(f) : blocked.remove(f);
            }
            if (changed) blockedView = Set.copyOf(blocked);
            OculusVisuals.LOGGER.info("Feature Control: проверено {} функций, запрещено на сервере: {}", sent.size(), blocked.size());
        }
        if (changed) fireChange();
    }

    private void fireChange() {
        Runnable r;
        synchronized (this) { r = onChange; }
        try {
            r.run();
        } catch (RuntimeException e) {
            OculusVisuals.LOGGER.error("Feature Control: ошибка при применении блок-листа", e);
        }
    }

    // --- состояние ---------------------------------------------------------------------------------
    public boolean isBlocked(String feature) {
        Set<String> b = blockedView;
        return !b.isEmpty() && b.contains(normalize(feature));
    }

    public Set<String> blockedFeatures() { return blockedView; }
    public synchronized Set<String> queued() { return Collections.unmodifiableSet(new LinkedHashSet<>(queue)); }
    public synchronized boolean waiting() { return inflightId != null; }
    public synchronized String inflightId() { return inflightId; }

    // --- формат пакетов ------------------------------------------------------------------------------
    /** {"id":"&lt;UUID&gt;","method":"checkFeatures","payload":{"client":"oculusvisuals","features":[...]}} */
    public static String requestJson(String id, List<String> features) {
        JsonArray arr = new JsonArray();
        for (String f : features) arr.add(f);
        JsonObject payload = new JsonObject();
        payload.addProperty("client", CLIENT);
        payload.add("features", arr);
        JsonObject o = new JsonObject();
        o.addProperty("id", id);
        o.addProperty("method", METHOD);
        o.add("payload", payload);
        return o.toString();
    }

    /** Разбор пакета сервера: ответ (успех / ошибка), push-событие или мусор. Никогда не бросает. */
    public static Message parse(String json) {
        JsonObject o;
        try {
            JsonElement e = JsonParser.parseString(json);
            if (!e.isJsonObject()) return new Invalid("не объект");
            o = e.getAsJsonObject();
        } catch (RuntimeException ex) {
            return new Invalid("не JSON");
        }
        try {
            if (o.has("event") && !o.has("ok")) {
                JsonElement p = o.get("payload");
                return new Push(str(o, "event"), p != null && p.isJsonObject() ? p.getAsJsonObject() : new JsonObject());
            }
            String id = str(o, "id");
            JsonElement ok = o.get("ok");
            if (id == null) return new Invalid("нет id");
            if (ok == null || !ok.isJsonPrimitive() || !ok.getAsJsonPrimitive().isBoolean()) return new Invalid("нет ok");
            if (!ok.getAsBoolean()) {
                String err = str(o, "error");
                return new Response(id, false, List.of(), err == null ? "UNKNOWN" : err, str(o, "message"));
            }
            List<String> list = new ArrayList<>();
            JsonElement p = o.get("payload");
            if (p != null && p.isJsonObject()) {
                JsonElement bl = p.getAsJsonObject().get("blocklist");
                if (bl != null && bl.isJsonArray())
                    for (JsonElement f : bl.getAsJsonArray()) if (f.isJsonPrimitive()) list.add(f.getAsString());
            }
            return new Response(id, true, List.copyOf(list), null, null);
        } catch (RuntimeException ex) {
            return new Invalid("неверные поля");
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() || !e.isJsonPrimitive() ? null : e.getAsString();
    }

    private static String shorten(String s) { return s == null ? "null" : s.length() > 200 ? s.substring(0, 200) + "…" : s; }
}
