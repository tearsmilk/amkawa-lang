package milk.oculusvisuals.core.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.util.Visibility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** HolyWorld Feature Control без сети и без игры: формат пакетов, лимит, таймаут, применение блок-листа. */
class FeatureControlTest {
    /** Канал «сервера» в тесте: копит отправленные JSON. */
    static final class FakeTransport implements FeatureControl.Transport {
        boolean available = true;
        final List<String> sent = new ArrayList<>();
        @Override public boolean available() { return available; }
        @Override public void send(String json) { sent.add(json); }
        JsonObject last() { return JsonParser.parseString(sent.getLast()).getAsJsonObject(); }
        String lastId() { return last().get("id").getAsString(); }
        List<String> lastFeatures() {
            List<String> out = new ArrayList<>();
            last().getAsJsonObject("payload").getAsJsonArray("features").forEach(e -> out.add(e.getAsString()));
            return out;
        }
    }

    long now = 1_000_000;
    final FakeTransport net = new FakeTransport();

    FeatureControl control(List<String> catalog) {
        FeatureControl fc = new FeatureControl(() -> now);
        fc.setTransport(net);
        fc.setCatalog(() -> catalog);
        return fc;
    }

    static String ok(String id, String... blocked) {
        StringBuilder sb = new StringBuilder("{\"id\":\"" + id + "\",\"ok\":true,\"payload\":{\"blocklist\":[");
        for (int i = 0; i < blocked.length; i++) sb.append(i > 0 ? "," : "").append('"').append(blocked[i]).append('"');
        return sb.append("]}}").toString();
    }

    @AfterEach
    void cleanup() {
        ModuleRegistry.clear();
        FeatureControl.get().reset();
        FeatureControl.get().setTransport(null);
        FeatureControl.get().setCatalog(List::of);
        FeatureControl.get().setOnChange(null);
        Visibility.SHOW_INVISIBLE.reset();
    }

    // --- формат ----------------------------------------------------------------------------------
    @Test
    void requestMatchesProtocol() {
        JsonObject o = JsonParser.parseString(FeatureControl.requestJson("abc", List.of("hitboxes", "show_invisible"))).getAsJsonObject();
        assertEquals("abc", o.get("id").getAsString());
        assertEquals("checkFeatures", o.get("method").getAsString());
        JsonObject p = o.getAsJsonObject("payload");
        assertEquals("oculusvisuals", p.get("client").getAsString());
        assertEquals(2, p.getAsJsonArray("features").size());
        assertEquals("show_invisible", p.getAsJsonArray("features").get(1).getAsString());
    }

    @Test
    void parsesSuccessErrorPushAndGarbage() {
        var r = assertInstanceOf(FeatureControl.Response.class, FeatureControl.parse(ok("1", "hitboxes", "SSAO")));
        assertTrue(r.ok());
        assertEquals(List.of("hitboxes", "SSAO"), r.blocklist());

        var e = assertInstanceOf(FeatureControl.Response.class,
                FeatureControl.parse("{\"id\":\"2\",\"ok\":false,\"error\":\"RATE_LIMITED\",\"message\":\"slow down\"}"));
        assertFalse(e.ok());
        assertEquals("RATE_LIMITED", e.error());
        assertEquals("slow down", e.message());
        var noMsg = assertInstanceOf(FeatureControl.Response.class, FeatureControl.parse("{\"id\":\"3\",\"ok\":false,\"error\":\"INTERNAL_ERROR\"}"));
        assertNull(noMsg.message());

        var push = assertInstanceOf(FeatureControl.Push.class, FeatureControl.parse("{\"event\":\"blocklistChanged\",\"payload\":{\"x\":1}}"));
        assertEquals("blocklistChanged", push.event());
        assertEquals(1, push.payload().get("x").getAsInt());

        assertInstanceOf(FeatureControl.Invalid.class, FeatureControl.parse("не json"));
        assertInstanceOf(FeatureControl.Invalid.class, FeatureControl.parse("[1,2]"));
        assertInstanceOf(FeatureControl.Invalid.class, FeatureControl.parse("{\"ok\":true}"));
        assertInstanceOf(FeatureControl.Invalid.class, FeatureControl.parse("{\"id\":\"4\"}"));
    }

    // --- лимит и очередь --------------------------------------------------------------------------
    @Test
    void sendsFullListOnJoinOnlyWhenChannelIsAvailable() {
        FeatureControl fc = control(List.of("Hitboxes", "ssao", "show_invisible"));
        net.available = false;
        fc.onJoin();
        fc.tick();
        assertTrue(net.sent.isEmpty(), "сервер без канала — ничего не шлём");
        net.available = true;
        fc.tick();
        assertEquals(1, net.sent.size());
        assertEquals(List.of("hitboxes", "ssao", "show_invisible"), net.lastFeatures());
    }

    @Test
    void respectsRateLimitAndBatchesNewFeatures() {
        FeatureControl fc = control(List.of("hitboxes"));
        fc.onJoin();
        fc.tick();
        fc.onPacket(ok(net.lastId()));
        assertEquals(1, net.sent.size());

        fc.noteUsed("trails");
        fc.noteUsed("ssao");
        fc.noteUsed("hitboxes"); // уже проверена — повторно не спрашиваем
        now += 3_000;
        fc.tick();
        assertEquals(1, net.sent.size(), "не чаще раза в 10 с");
        now += 6_999;
        fc.tick();
        assertEquals(1, net.sent.size());
        now += 1;
        fc.tick();
        assertEquals(2, net.sent.size());
        assertEquals(List.of("trails", "ssao"), net.lastFeatures(), "накопленное уходит одним запросом");
        fc.onPacket(ok(net.lastId()));
        for (int i = 0; i < 50; i++) { now += 1_000; fc.tick(); }
        assertEquals(2, net.sent.size(), "без новых функций не опрашиваем");
    }

    @Test
    void blocklistIsAppliedAndResetOnDisconnect() {
        FeatureControl fc = control(List.of("hitboxes", "ssao", "show_invisible"));
        int[] changes = {0};
        fc.setOnChange(() -> changes[0]++);
        fc.onJoin();
        fc.tick();
        fc.onPacket(ok("чужой-id", "ssao"));
        assertFalse(fc.isBlocked("ssao"), "ответ не на наш запрос игнорируем");
        fc.onPacket(ok(net.lastId(), "SSAO", "show_invisible", "не-наша"));
        assertTrue(fc.isBlocked("ssao"));
        assertTrue(fc.isBlocked("Show_Invisible"));
        assertFalse(fc.isBlocked("hitboxes"));
        assertFalse(fc.isBlocked("не-наша"), "блокируем только то, что спрашивали");
        assertEquals(1, changes[0]);
        fc.reset();
        assertFalse(fc.isBlocked("ssao"));
        assertEquals(2, changes[0]);
        fc.noteUsed("ssao");
        assertTrue(fc.queued().isEmpty(), "вне сервера не копим");
    }

    @Test
    void timeoutAndRateLimitedRetryWithinLimit() {
        FeatureControl fc = control(List.of("hitboxes"));
        fc.onJoin();
        fc.tick();
        assertTrue(fc.waiting());
        now += FeatureControl.TIMEOUT_MS;
        fc.tick();
        assertFalse(fc.waiting(), "через 5 с запрос считается потерянным");
        assertEquals(List.of("hitboxes"), List.copyOf(fc.queued()));
        assertEquals(1, net.sent.size(), "повтор — только после лимита");
        now += FeatureControl.RATE_LIMIT_MS;
        fc.tick();
        assertEquals(2, net.sent.size());
        fc.onPacket("{\"id\":\"" + net.lastId() + "\",\"ok\":false,\"error\":\"RATE_LIMITED\"}");
        assertEquals(List.of("hitboxes"), List.copyOf(fc.queued()));
        now += FeatureControl.RATE_LIMIT_MS;
        fc.tick();
        assertEquals(3, net.sent.size());
        now += FeatureControl.TIMEOUT_MS;
        fc.tick(); // третья неудача — дальше не спрашиваем
        for (int i = 0; i < 10; i++) { now += FeatureControl.RATE_LIMIT_MS; fc.tick(); }
        assertEquals(3, net.sent.size());
    }

    @Test
    void otherErrorsAreNotRetried() {
        FeatureControl fc = control(List.of("hitboxes"));
        fc.onJoin();
        fc.tick();
        fc.onPacket("{\"id\":\"" + net.lastId() + "\",\"ok\":false,\"error\":\"NOT_FOUND\",\"message\":\"no method\"}");
        assertTrue(fc.queued().isEmpty());
        fc.noteUsed("hitboxes");
        assertTrue(fc.queued().isEmpty());
        assertFalse(fc.isBlocked("hitboxes"));
    }

    @Test
    void longListIsSplitIntoPackets() {
        List<String> many = IntStream.range(0, 3000).mapToObj(i -> "feature_number_" + i).toList();
        FeatureControl fc = control(many);
        fc.onJoin();
        fc.tick();
        List<String> got = new ArrayList<>(net.lastFeatures());
        assertTrue(got.size() < many.size());
        for (int i = 0; i < 10 && got.size() < many.size(); i++) {
            assertTrue(net.sent.getLast().getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= FeatureControl.MAX_PACKET_BYTES);
            fc.onPacket(ok(net.lastId()));
            int before = net.sent.size();
            now += FeatureControl.RATE_LIMIT_MS - 1;
            fc.tick();
            assertEquals(before, net.sent.size(), "остаток — только по лимиту");
            now += 1;
            fc.tick();
            got.addAll(net.lastFeatures());
        }
        assertEquals(many, got, "весь список по частям, без потерь и повторов");
    }

    // --- применение к модулям ---------------------------------------------------------------------
    static final class Stub extends Module {
        int enables, disables;
        final List<String> required;
        Stub(String id, String... required) { super(id, id, "", ModuleCategory.VISUALS); this.required = List.of(required); }
        @Override public void onEnable() { enables++; }
        @Override public void onDisable() { disables++; }
        @Override public List<String> requiredFeatures() { return required; }
    }

    @Test
    void blockedModuleIsOffHiddenAndRestored() {
        Stub hit = ModuleRegistry.register(new Stub("Hitboxes"));
        Stub ssao = ModuleRegistry.register(new Stub("SSAO"));
        Stub vis = ModuleRegistry.register(new Stub("Visibility", Features.SHOW_INVISIBLE));
        hit.setEnabled(true);
        vis.setEnabled(true);
        assertEquals(List.of("hitboxes", "ssao", "visibility", "show_invisible"), Features.all());

        int n = ModuleRegistry.applyBlocklist(f -> f.equals("hitboxes") || f.equals("ssao") || f.equals(Features.SHOW_INVISIBLE));
        assertEquals(3, n);
        assertFalse(hit.isEnabled());
        assertEquals(1, hit.disables);
        assertEquals(0, ssao.disables, "выключенный модуль не дёргаем");
        assertTrue(vis.isBlocked(), "модуль прячется вместе со своей функцией");
        assertTrue(ModuleRegistry.visible().isEmpty());
        assertTrue(hit.save().get("enabled").getAsBoolean(), "в профиль уходит выбор игрока, а не запрет");

        hit.toggle();
        assertFalse(hit.isEnabled(), "запрещённый модуль не включается ни биндом, ни меню");
        ssao.setEnabled(true); // профиль загрузили во время запрета
        assertFalse(ssao.isEnabled());
        assertEquals(0, ssao.enables);

        ModuleRegistry.applyBlocklist(f -> false);
        assertTrue(hit.isEnabled());
        assertEquals(2, hit.enables);
        assertTrue(ssao.isEnabled(), "после выхода с сервера — прежнее состояние");
        assertEquals(3, ModuleRegistry.visible().size());
    }

    @Test
    void showInvisibleBlockedHidesSettingAndActsAsOff() {
        FeatureControl fc = FeatureControl.get();
        fc.setTransport(net);
        fc.setCatalog(() -> List.of(Features.SHOW_INVISIBLE));
        Visibility.SHOW_INVISIBLE.set(true);
        assertTrue(Visibility.showInvisible());
        assertTrue(Visibility.SHOW_INVISIBLE.isVisible());
        fc.reset();
        fc.onJoin();
        fc.tick();
        fc.onPacket(ok(net.lastId(), Features.SHOW_INVISIBLE));
        assertFalse(Visibility.showInvisible());
        assertFalse(Visibility.SHOW_INVISIBLE.isVisible());
        assertTrue(Visibility.SHOW_INVISIBLE.get(), "значение игрока не трогаем");
        fc.reset();
        assertTrue(Visibility.showInvisible());
        assertTrue(Visibility.SHOW_INVISIBLE.isVisible());
    }
}
