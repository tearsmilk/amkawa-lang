package milk.oculusvisuals.holyworld;

import milk.oculusvisuals.holyworld.ModeDetector.Kind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Режим «Авто»: Lite или Prime по адресу, скорборду, табу и названию сервера. */
class ModeDetectorTest {
    @Test
    void primeWord() {
        assertEquals(Kind.PRIME, ModeDetector.verdict("§6§lHOLYWORLD PRIME\nОнлайн: 120"));
        assertEquals(Kind.PRIME, ModeDetector.verdict("Режим: §bПрайм"));
        assertEquals(Kind.PRIME, ModeDetector.verdict("HolyWorldPrime"));
        assertEquals(Kind.PRIME, ModeDetector.verdict("Сервер: Prime #2"));
    }

    @Test
    void noFalsePositives() {
        assertNull(ModeDetector.verdict("Supreme · Primer · Primeval"), "только целым словом");
        assertNull(ModeDetector.verdict("Ранг: Elite"), "«Elite» — не Lite");
        assertNull(ModeDetector.verdict("Флайт"), "«лайт» внутри слова — не Lite");
        assertNull(ModeDetector.verdict(""));
        assertNull(ModeDetector.verdict("Добро пожаловать!"));
    }

    @Test
    void liteWinsInSameText() {
        assertEquals(Kind.LITE, ModeDetector.verdict("Сервер: ДуоЛайт #17\nДонат: Prime"), "ранг Prime на Lite-сервере");
        assertEquals(Kind.LITE, ModeDetector.verdict("HolyWorld Lite\nСкоро открытие Prime!"));
        assertEquals(Kind.LITE, ModeDetector.verdict("КланЛайт 1.21 #9"));
    }

    @Test
    void address() {
        assertEquals(Kind.PRIME, ModeDetector.fromAddress("prime.holyworld.ru"));
        assertEquals(Kind.PRIME, ModeDetector.fromAddress("PRIME.holyworld.me:25565"));
        assertEquals(Kind.LITE, ModeDetector.fromAddress("lite.holyworld.ru"));
        assertNull(ModeDetector.fromAddress("mc.holyworld.ru"));
        assertNull(ModeDetector.fromAddress("elite.holyworld.ru"));
        assertNull(ModeDetector.fromAddress(null));
    }

    @Test
    void detectOrder() {
        // Lite-сервер из /v1/servers найден — Lite, что бы ни было в адресе и текстах
        assertEquals(Kind.LITE, ModeDetector.detect("prime.holyworld.ru", "LITE_ANARCHY_17", List.of("Prime")));
        assertEquals(Kind.PRIME, ModeDetector.detect("prime.holyworld.ru", null, List.of("Lite")), "адрес важнее текстов");
        assertEquals(Kind.PRIME, ModeDetector.detect("mc.holyworld.ru", null, List.of("", "HolyWorld Prime", "ДуоЛайт")),
                "первый текст с признаками решает");
        assertEquals(Kind.LITE, ModeDetector.detect("mc.holyworld.ru", null, List.of("ДуоЛайт #9", "Prime")));
        assertNull(ModeDetector.detect("mc.holyworld.ru", null, List.of("", "Добро пожаловать")), "признаков нет");
    }

    @Test
    void withRealServerList() throws Exception {
        var servers = ServerMatcherTest.servers();
        String sb = "§6HOLYWORLD\nСервер: ДуоЛайт #17\nВаш ранг: Prime";
        String lite = ServerMatcher.match(servers, sb);
        assertEquals(Kind.LITE, ModeDetector.detect("mc.holyworld.ru", lite, List.of(sb)));
        String primeSb = "§6HOLYWORLD §ePRIME\nМонеты: 120";
        assertEquals(Kind.PRIME, ModeDetector.detect("mc.holyworld.ru", ServerMatcher.match(servers, primeSb), List.of(primeSb)));
    }
}
