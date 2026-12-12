package milk.oculusvisuals.music;

import milk.oculusvisuals.music.audio.IcyReader;
import milk.oculusvisuals.music.audio.Playlists;
import milk.oculusvisuals.music.radio.AdRules;
import milk.oculusvisuals.music.radio.AdRules.Ads;
import milk.oculusvisuals.music.radio.RadioBrowser;
import milk.oculusvisuals.music.radio.RadioStation;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RadioTest {
    // ------------------------------------------------------------------ ICY
    /** Поток с ICY: audio(metaint) + [len/16][meta] + audio(metaint) + … */
    private static byte[] icyStream(int metaint, byte[] audio, List<byte[]> metas) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int pos = 0, m = 0;
        while (pos < audio.length) {
            int n = Math.min(metaint, audio.length - pos);
            out.write(audio, pos, n);
            pos += n;
            if (n == metaint) {
                byte[] meta = m < metas.size() ? metas.get(m++) : new byte[0];
                int blocks = (meta.length + 15) / 16;
                out.write(blocks);
                byte[] padded = new byte[blocks * 16];
                System.arraycopy(meta, 0, padded, 0, meta.length);
                out.write(padded, 0, padded.length);
            }
        }
        return out.toByteArray();
    }

    @Test
    void icyMetadataIsCutOutOfAudio() throws Exception {
        byte[] audio = new byte[1000];
        for (int i = 0; i < audio.length; i++) audio[i] = (byte) (i * 7 + 3);
        List<byte[]> metas = List.of(
                "StreamTitle='Scythermane - NUNCA MUDA';StreamUrl='';".getBytes(StandardCharsets.UTF_8),
                new byte[0],
                "StreamTitle='Кино - Группа крови';".getBytes(StandardCharsets.UTF_8));
        byte[] stream = icyStream(100, audio, metas);
        List<String> titles = new ArrayList<>();
        IcyReader r = new IcyReader(new ByteArrayInputStream(stream), 100, titles::add);
        ByteArrayOutputStream got = new ByteArrayOutputStream();
        byte[] buf = new byte[37];   // нечётный размер — блоки попадают в середину чтения
        int n;
        while ((n = r.read(buf, 0, buf.length)) > 0) got.write(buf, 0, n);
        assertArrayEquals(audio, got.toByteArray(), "в аудио не должно остаться метаданных");
        assertEquals(List.of("Scythermane - NUNCA MUDA", "Кино - Группа крови"), titles);
    }

    @Test
    void streamTitleParsing() {
        assertEquals("It's My Life - Bon Jovi", IcyReader.streamTitle("StreamTitle='It's My Life - Bon Jovi';StreamUrl='x';".getBytes(StandardCharsets.UTF_8)));
        assertNull(IcyReader.streamTitle("StreamTitle='';".getBytes(StandardCharsets.UTF_8)));
        assertNull(IcyReader.streamTitle("StreamTitle=' - ';".getBytes(StandardCharsets.UTF_8)));
        assertNull(IcyReader.streamTitle("StreamUrl='http://x';".getBytes(StandardCharsets.UTF_8)));
        assertArrayEquals(new String[]{"Кино", "Группа крови"}, IcyReader.split("Кино - Группа крови"));
        assertArrayEquals(new String[]{null, "Реклама"}, IcyReader.split("Реклама"));
    }

    @Test
    void icyCharsets() {
        Charset cp1251 = Charset.forName("windows-1251");
        String ru = "Руки Вверх - Крошка моя";
        // windows-1251
        assertEquals(ru, IcyReader.streamTitle(("StreamTitle='" + ru + "';").getBytes(cp1251)));
        // latin-1 (не UTF-8, не кириллица)
        byte[] fr = ("StreamTitle='Stromae - Alors on danse é';").getBytes(StandardCharsets.ISO_8859_1);
        assertEquals("Stromae - Alors on danse é", IcyReader.streamTitle(fr));
        // UTF-8, прочитанный как latin-1 и снова записанный в UTF-8 («Ð ÑƒÐºÐ¸»)
        String moji = new String(ru.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        assertEquals(ru, IcyReader.decode(moji.getBytes(StandardCharsets.UTF_8)));
        // UTF-8, прочитанный как cp1251 («РУРєРё»)
        String moji2 = new String(ru.getBytes(StandardCharsets.UTF_8), cp1251);
        assertEquals(ru, IcyReader.decode(moji2.getBytes(StandardCharsets.UTF_8)));
        // обычный русский UTF-8 не трогаем
        assertEquals("Сплин - Романс", IcyReader.decode("Сплин - Романс".getBytes(StandardCharsets.UTF_8)));
    }

    // ------------------------------------------------------------------ плейлисты
    @Test
    void plsAndM3u() {
        String pls = "[playlist]\nNumberOfEntries=2\nFile1=http://ice1.somafm.com/groovesalad-128-mp3\nTitle1=Groove Salad\n"
                + "File2=http://ice2.somafm.com/groovesalad-128-mp3\nLength1=-1\nVersion=2\n";
        assertEquals(List.of("http://ice1.somafm.com/groovesalad-128-mp3", "http://ice2.somafm.com/groovesalad-128-mp3"), Playlists.parse(pls, null));
        String m3u = "#EXTM3U\r\n#EXTINF:-1,Radio Record\r\nhttp://radiorecord.hostingradio.ru/phonk96.aacp\r\n\r\nrelative.mp3\r\n";
        assertEquals(List.of("http://radiorecord.hostingradio.ru/phonk96.aacp", "http://example.com/live/relative.mp3"),
                Playlists.parse(m3u, "http://example.com/live/list.m3u"));
        assertEquals(List.of("https://a.b/stream"), Playlists.parse("﻿https://a.b/stream\n", null));
        String xspf = "<playlist><trackList><track><location>http://x.y/z.mp3</location></track></trackList></playlist>";
        assertEquals(List.of("http://x.y/z.mp3"), Playlists.parse(xspf, null));
        assertTrue(Playlists.isHls("#EXTM3U\n#EXT-X-TARGETDURATION:10\nseg1.aac\n"));
        assertFalse(Playlists.isHls(m3u));
        assertTrue(Playlists.isPlaylist("audio/x-scpls", "http://x/listen"));
        assertTrue(Playlists.isPlaylist("", "http://x/listen.pls?sid=1"));
        assertTrue(Playlists.isPlaylist("application/octet-stream", "http://x/a.m3u"));
        assertFalse(Playlists.isPlaylist("audio/mpeg", "http://x/stream"));
        assertFalse(Playlists.isPlaylist("audio/aacp", "http://x/phonk96.aacp"));
    }

    // ------------------------------------------------------------------ каталог
    private static RadioStation st(String name, String url, String codec, int bitrate, String tags) {
        return new RadioStation("u-" + name + codec + bitrate, name, url, null, null, tags, "", "RU", codec, bitrate, false, 0, 0);
    }

    @Test
    void parsesRadioBrowserAnswer() {
        String json = "[{\"changeuuid\":\"fc69\",\"stationuuid\":\"0dba26e2-6d76-44a1-b8b6-20b197dfde74\",\"name\":\"Radio Record Phonk\","
                + "\"url\":\"http://radiorecord.hostingradio.ru/phonk96.aacp\",\"url_resolved\":\"http://radiorecord.hostingradio.ru/phonk96.aacp\","
                + "\"homepage\":\"https://www.radiorecord.ru/station/phonk\",\"favicon\":\"\",\"tags\":\"phonk,rap,witch house\","
                + "\"country\":\"The Russian Federation\",\"countrycode\":\"RU\",\"votes\":968,\"codec\":\"AAC\",\"bitrate\":0,\"hls\":0,"
                + "\"lastcheckok\":1,\"clickcount\":22,\"geo_lat\":null},"
                + "{\"stationuuid\":\"s2\",\"name\":\"HLS station\",\"url\":\"x\",\"url_resolved\":\"https://h/playlist.m3u8\",\"codec\":\"AAC\",\"hls\":1},"
                + "{\"name\":\"без uuid\",\"url\":\"http://x\"}]";
        List<RadioStation> l = RadioBrowser.parse(json);
        assertEquals(2, l.size());
        RadioStation s = l.get(0);
        assertEquals("0dba26e2-6d76-44a1-b8b6-20b197dfde74", s.uuid());
        assertEquals("Radio Record Phonk", s.name());
        assertEquals("http://radiorecord.hostingradio.ru/phonk96.aacp", s.url());
        assertEquals(List.of("phonk", "rap", "witch house"), s.tagList());
        assertEquals("RU", s.countryCode());
        assertEquals(968, s.votes());
        assertEquals(22, s.clicks());
        assertTrue(s.supported());
        assertEquals("phonk, rap · RU", s.subtitle(2));
        assertEquals("radio:0dba26e2-6d76-44a1-b8b6-20b197dfde74", s.toTrack().id());
        assertFalse(l.get(1).supported());
        assertEquals("HLS", l.get(1).unsupportedReason());
        assertTrue(RadioBrowser.parse("{\"error\":1}").isEmpty());
        assertTrue(RadioBrowser.parse("not json").isEmpty());
    }

    @Test
    void picksMp3StreamAmongVariants() {
        RadioStation aac = st("Европа Плюс", "https://hls/playlist.m3u8", "AAC", 116, "pop");
        RadioStation ogg = st("Европа Плюс", "http://x/ep.ogg", "OGG", 192, "pop");
        RadioStation mp3lo = st("Европа плюс", "http://x/ep64.mp3", "MP3", 64, "pop");
        RadioStation mp3hi = st("ЕВРОПА ПЛЮС!", "http://x/ep256.mp3", "MP3", 256, "pop");
        RadioStation aacp = st("Европа Плюс", "http://x/ep96.aacp", "AAC+", 96, "pop");
        assertSame(mp3hi, RadioBrowser.pick(List.of(aac, ogg, mp3lo, aacp, mp3hi)));
        assertSame(aacp, RadioBrowser.pick(List.of(ogg, aacp)), "без MP3 — AAC+");
        assertSame(aacp, RadioBrowser.pick(List.of(aac, aacp)), "HLS не играем");
        RadioStation other = st("Record Phonk", "http://r/phonk96.aacp", "AAC", 0, "phonk");
        List<RadioStation> d = RadioBrowser.dedupe(List.of(aac, other, ogg, mp3lo, mp3hi));
        assertEquals(2, d.size(), "одна станция — одна строка");
        assertSame(mp3hi, d.get(0));
        assertSame(other, d.get(1));
        assertFalse(ogg.supported());
        assertEquals("MP3 256", mp3hi.formatLabel());
    }

    @Test
    void searchPathIsStable() throws Exception {
        var m = RadioBrowser.class.getDeclaredMethod("searchPath", RadioBrowser.Query.class, int.class, int.class);
        m.setAccessible(true);
        String p = (String) m.invoke(null, new RadioBrowser.Query("Русский рэп", "rap", "ru", RadioBrowser.Order.VOTES), 40, 40);
        assertEquals("/json/stations/search?hidebroken=true&name=%D0%A0%D1%83%D1%81%D1%81%D0%BA%D0%B8%D0%B9+%D1%80%D1%8D%D0%BF&tag=rap"
                + "&countrycode=RU&order=votes&reverse=true&limit=40&offset=40", p);
    }

    // ------------------------------------------------------------------ реклама
    private static RadioStation ad(String name, String url, String tags) {
        return new RadioStation("id-" + name, name, url, null, null, tags, "", "", "MP3", 128, false, 0, 0);
    }

    @Test
    void adRules() {
        AdRules r = AdRules.builtin();
        assertTrue(r.size() > 10, "встроенный ads.json не прочитан");
        assertEquals(Ads.NONE, r.classify(ad("Radio Record Phonk", "http://radiorecord.hostingradio.ru/phonk96.aacp", "phonk")));
        assertEquals(Ads.NONE, r.classify(ad("Record Chill House", "https://radiorecord.hostingradio.ru/chillhouse96.aacp", "")));
        assertEquals(Ads.SOME, r.classify(ad("Радио Рекорд", "https://radiorecord.hostingradio.ru/rr_main96.aacp", "")),
                "FM-эфир Рекорда — с рекламой");
        assertEquals(Ads.NONE, r.classify(ad("SomaFM Groove Salad (128k MP3)", "https://ice4.somafm.com/groovesalad-128-mp3", "ambient")));
        assertEquals(Ads.SOME, r.classify(ad("1.FM - Full Throttle Phonk", "http://strm112.1.fm/fullthrottlephonk_mobile_mp3", "phonk")));
        assertEquals(Ads.SOME, r.classify(ad("Европа Плюс", "http://ep128server.streamr.ru:8030/ep128", "")));
        assertEquals(Ads.SOME, r.classify(ad("Europa Plus", "http://ep256.hostingradio.ru:8052/europaplus256.mp3", "")));
        assertEquals(Ads.SOME, r.classify(ad("Русское Радио", "https://rusradio.hostingradio.ru/rusradio96.aacp", "")));
        assertEquals(Ads.SOME, r.classify(ad("DFM", "https://dfm.hostingradio.ru/dfm96.aacp", "")));
        assertEquals(Ads.SOME, r.classify(ad("Авторадио", "http://ic7.101.ru:8000/v3_1", "")));
        assertEquals(Ads.SOME, r.classify(ad("Radio Nova", "https://stream.bauermedia.fi/radionova/radionova_64.aac", "")));
        assertEquals(Ads.SOME, r.classify(ad("Radio Suomipop", "https://aud-stream-suomipop.nm-elemental.nelonenmedia.fi/x.aac", "")));
        assertEquals(Ads.SOME, r.classify(ad("NRJ Finland", "https://stream.bauermedia.fi/nrj/nrj_64.aac", "")));
        assertEquals(Ads.NONE, r.classify(ad("Deutschlandfunk Nova", "https://st03.sslstream.dlf.de/dlf/03/128/mp3/stream.mp3", "")),
                "«Nova» в названии — не Radio Nova");
        assertEquals(Ads.UNKNOWN, r.classify(ad("Phonk Station", "https://stream.zeno.fm/abcd", "phonk")));
        assertEquals(Ads.UNKNOWN, r.classify(ad("Lofi Beats", "https://radio.example.org/listen/lofi/radio.mp3", "lofi,azuracast")));
    }

    @Test
    void userMarkBeatsRules() {
        AdRules r = AdRules.builtin();
        RadioStation ep = ad("Европа Плюс", "http://ep128.streamr.ru/", "");
        RadioStation zeno = ad("Phonk 24/7", "https://stream.zeno.fm/x", "");
        assertEquals(Ads.NONE, r.effective(ep, Map.of(ep.uuid(), "none")));
        assertEquals(Ads.SOME, r.effective(zeno, Map.of(zeno.uuid(), "some")));
        assertEquals(Ads.SOME, r.effective(ep, Map.of()));
        assertEquals(Ads.SOME, r.effective(ep, null));
        AdRules custom = AdRules.parse("{\"rules\":[{\"match\":\"(broken\",\"ads\":\"none\"},{\"match\":\"zeno\",\"ads\":\"none\"},{\"match\":\"x\",\"ads\":\"??\"}]}");
        assertEquals(1, custom.size(), "ошибочные правила пропускаются");
        assertEquals(Ads.NONE, custom.classify(zeno));
    }
}
