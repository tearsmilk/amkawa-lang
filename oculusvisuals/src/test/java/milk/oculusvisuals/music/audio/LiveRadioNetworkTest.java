package milk.oculusvisuals.music.audio;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.BufferedInputStream;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Проверка на живых станциях (нужна сеть, по умолчанию выключена):
 * {@code ./gradlew test --tests '*LiveRadioNetworkTest' -Dov.net=true}
 */
@EnabledIfSystemProperty(named = "ov.net", matches = "true")
class LiveRadioNetworkTest {
    private record Result(int rate, int channels, long samples, double rms, String title, String contentType) {}

    private static Result run(String url, Boolean aac, int seconds) throws Exception {
        AtomicReference<String> title = new AtomicReference<>();
        try (LiveStream ls = new LiveStream(url, title::set).connect()) {
            BufferedInputStream in = new BufferedInputStream(ls, 1 << 16);
            Decoders.Format f = ls.format();
            if (f == Decoders.Format.UNKNOWN) f = Decoders.sniff(in);
            if (aac != null) assertEquals(aac ? Decoders.Format.AAC : Decoders.Format.MP3, f, "формат по " + ls.contentType());
            Decoders.PcmDecoder dec = f == Decoders.Format.AAC ? new Decoders.Aac(in) : new Decoders.Mp3(in);
            short[] buf = new short[4608];
            long samples = 0;
            double sum = 0;
            long need = (long) seconds * 44100 * 2;
            long deadline = System.currentTimeMillis() + 60_000;
            while (samples < need && System.currentTimeMillis() < deadline) {
                int n = dec.read(buf);
                if (n < 0) break;
                for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
                samples += n;
            }
            // название обычно приходит в первом же блоке, но подождём ещё немного
            while (title.get() == null && System.currentTimeMillis() < deadline) dec.read(buf);
            Result r = new Result(dec.sampleRate(), dec.channels(), samples, Math.sqrt(sum / Math.max(1, samples)), title.get(), ls.contentType());
            System.out.println(url + " → " + r);
            return r;
        }
    }

    @Test
    void mp3WithIcyTitles() throws Exception {
        Result r = run("http://strm112.1.fm/fullthrottlephonk_mobile_mp3", false, 8);
        assertTrue(r.rate >= 22050, "частота " + r.rate);
        assertTrue(r.samples > 0);
        assertTrue(r.rms > 50, "тишина вместо музыки: " + r.rms);
        assertNotNull(r.title, "ICY-название не пришло");
    }

    @Test
    void aacPlusRadioRecord() throws Exception {
        Result r = run("http://radiorecord.hostingradio.ru/phonk96.aacp", true, 8);
        assertTrue(r.rate >= 22050, "частота " + r.rate);
        assertTrue(r.rms > 50, "тишина вместо музыки: " + r.rms);
    }

    @Test
    void httpsPlaylistSomaFm() throws Exception {
        // .pls по https → внутри http(s)-потоки MP3 с ICY
        Result r = run("https://somafm.com/groovesalad.pls", null, 4);
        assertTrue(r.rms > 50, "тишина вместо музыки: " + r.rms);
        assertNotNull(r.title);
    }

    @Test
    void engineReportsHlsAndDeadStations() throws Exception {
        AudioEngine e = new AudioEngine();
        e.playLive("http://hls-02-europaplus.emgsound.ru/11/playlist.m3u8", t -> {});
        long end = System.currentTimeMillis() + 30_000;
        while (e.state() != AudioEngine.State.ERROR && System.currentTimeMillis() < end) Thread.sleep(50);
        assertEquals(milk.oculusvisuals.music.model.MusicError.RADIO_FORMAT, e.error(), "HLS — «формат не поддерживается»");
        e.playLive("http://nonexistent-station.invalid/stream", t -> {});
        end = System.currentTimeMillis() + 30_000;
        while (e.state() != AudioEngine.State.ERROR && System.currentTimeMillis() < end) Thread.sleep(50);
        assertEquals(milk.oculusvisuals.music.model.MusicError.RADIO_UNAVAILABLE, e.error());
        e.stop();
    }

    @Test
    void catalogSearchAndAds() throws Exception {
        var rb = milk.oculusvisuals.music.radio.RadioBrowser.get();
        var page = rb.search(new milk.oculusvisuals.music.radio.RadioBrowser.Query("", "phonk", null, null), 0).get(30, java.util.concurrent.TimeUnit.SECONDS);
        assertFalse(page.isEmpty(), "каталог пуст");
        var rules = milk.oculusvisuals.music.radio.AdRules.builtin();
        for (var st : page.subList(0, Math.min(10, page.size())))
            System.out.println("  " + st.name() + " | " + st.formatLabel() + " | " + st.subtitle(2) + " | " + rules.classify(st));
        var ru = rb.search(new milk.oculusvisuals.music.radio.RadioBrowser.Query("", "rap", true, "RU", null), 0).get(30, java.util.concurrent.TimeUnit.SECONDS);
        assertFalse(ru.isEmpty());
    }
}
