package milk.oculusvisuals.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import milk.oculusvisuals.music.api.SpotifyConnect;
import milk.oculusvisuals.music.api.SpotifyProtocol;
import milk.oculusvisuals.music.model.MusicCollection;
import milk.oculusvisuals.music.model.MusicError;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SpotifyProtocolTest {
    private static JsonObject json(String s) { return JsonParser.parseString(s).getAsJsonObject(); }

    @Test
    void pkceVerifierAndChallenge() {
        String v = SpotifyProtocol.verifier();
        assertEquals(64, v.length());
        assertTrue(v.matches("[A-Za-z0-9._~-]+"));
        assertEquals(43, SpotifyProtocol.verifier(10).length());
        assertEquals(128, SpotifyProtocol.verifier(500).length());
        assertNotEquals(v, SpotifyProtocol.verifier());
        // пример из RFC 7636, приложение B
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", SpotifyProtocol.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
        assertFalse(SpotifyProtocol.challenge(v).contains("="));
    }

    @Test
    void authorizeUrlAndTokenBodies() {
        String url = SpotifyProtocol.authorizeUrl("abc123", "CH", "ST");
        assertTrue(url.startsWith("https://accounts.spotify.com/authorize?client_id=abc123&response_type=code&"));
        assertTrue(url.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A43821%2Fcallback"));
        assertTrue(url.contains("code_challenge_method=S256&code_challenge=CH&state=ST"));
        assertTrue(url.contains("scope=user-read-playback-state+user-modify-playback-state"));
        assertTrue(url.contains("playlist-read-private") && url.contains("user-library-read"));
        assertEquals("grant_type=authorization_code&code=C%2F1&redirect_uri=http%3A%2F%2F127.0.0.1%3A43821%2Fcallback&client_id=id&code_verifier=V",
                SpotifyProtocol.tokenBody("id", "C/1", "V"));
        assertEquals("grant_type=refresh_token&refresh_token=R&client_id=id", SpotifyProtocol.refreshBody("id", "R"));
        Map<String, String> q = SpotifyProtocol.query("code=A%2BB&state=x%3Dy");
        assertEquals("A+B", q.get("code"));
        assertEquals("x=y", q.get("state"));
    }

    @Test
    void tokenKeepsOldRefreshWhenNotRotated() {
        SpotifyProtocol.Token t = SpotifyProtocol.parseToken(json("{\"access_token\":\"A\",\"expires_in\":3600}"), "OLD");
        assertEquals("A", t.access());
        assertEquals("OLD", t.refresh());
        assertEquals("NEW", SpotifyProtocol.parseToken(json("{\"access_token\":\"A\",\"refresh_token\":\"NEW\"}"), "OLD").refresh());
    }

    @Test
    void playRequests() {
        JsonObject ctx = SpotifyProtocol.playBody("spotify:playlist:P", null, "spotify:track:T", 0, 0);
        assertEquals("{\"context_uri\":\"spotify:playlist:P\",\"offset\":{\"uri\":\"spotify:track:T\"}}", ctx.toString());
        JsonObject uris = SpotifyProtocol.playBody(null, List.of("spotify:track:a", "spotify:track:b"), null, 1, 1500);
        assertEquals("{\"uris\":[\"spotify:track:a\",\"spotify:track:b\"],\"offset\":{\"position\":1},\"position_ms\":1500}", uris.toString());
        assertEquals("/me/player/play?device_id=d+1", SpotifyProtocol.withDevice("/me/player/play", "d 1"));
        assertEquals("/me/player/seek?position_ms=5&device_id=x", SpotifyProtocol.withDevice("/me/player/seek?position_ms=5", "x"));
        assertEquals("/me/player/pause", SpotifyProtocol.withDevice("/me/player/pause", null));
        assertEquals("track", SpotifyProtocol.repeatState(true, true));
        assertEquals("context", SpotifyProtocol.repeatState(true, false));
        assertEquals("off", SpotifyProtocol.repeatState(false, false));
    }

    @Test
    void itemsPaths() {
        MusicCollection pl = new MusicCollection("spotify:playlist:P1", null, MusicCollection.Kind.PLAYLIST, "x", "", null, 5, null, "spotify:playlist:P1");
        MusicCollection al = new MusicCollection("spotify:album:A1", null, MusicCollection.Kind.ALBUM, "x", "", null, 5, null, "spotify:album:A1");
        assertEquals("/playlists/P1/items?offset=50&limit=50", SpotifyProtocol.itemsPath(pl, 50, 100, false));
        assertEquals("/playlists/P1/tracks?offset=0&limit=50", SpotifyProtocol.itemsPath(pl, 0, 50, true));
        assertEquals("/albums/A1/tracks?offset=0&limit=20", SpotifyProtocol.itemsPath(al, 0, 20, false));
        assertEquals("/me/tracks?offset=0&limit=50", SpotifyProtocol.itemsPath(SpotifyProtocol.liked(10), 0, 50, false));
    }

    @Test
    void parsesPlayerState() {
        String body = """
                {"device":{"id":"dev1","is_active":true,"is_restricted":false,"name":"Web Player (Chrome)","type":"Computer","volume_percent":70},
                 "shuffle_state":true,"repeat_state":"context","timestamp":1,"context":{"uri":"spotify:playlist:P"},
                 "progress_ms":42000,"is_playing":true,
                 "item":{"type":"track","id":"T1","uri":"spotify:track:T1","name":"Песня","duration_ms":180000,
                         "artists":[{"name":"Один"},{"name":"Два"}],
                         "album":{"name":"Альбом","images":[{"url":"https://i.scdn.co/big"},{"url":"https://i.scdn.co/small"}]}}}
                """;
        SpotifyProtocol.State s = SpotifyProtocol.parseState(json(body), 1000);
        assertTrue(s.playing());
        assertTrue(s.shuffle());
        assertEquals("context", s.repeat());
        assertEquals("spotify:playlist:P", s.contextUri());
        assertEquals(180000, s.durationMs());
        assertEquals("Песня", s.track().title());
        assertEquals("Один, Два", s.track().artist());
        assertEquals("Альбом", s.track().album());
        assertEquals("https://i.scdn.co/big", s.track().coverUrl());
        assertEquals("spotify:track:T1", s.track().uri());
        assertEquals(PlaybackType.CONNECT, s.track().playback());
        assertTrue(s.device().webPlayer());
        assertEquals(70, s.device().volume());
        assertEquals(44000, s.positionNow(3000));            // идёт — позиция растёт
        assertEquals(180000, s.positionNow(10_000_000));     // но не дальше длительности
        assertNull(SpotifyProtocol.parseState(null, 0));
        SpotifyProtocol.State paused = SpotifyProtocol.parseState(json("{\"is_playing\":false,\"progress_ms\":5}"), 0);
        assertFalse(paused.playing());
        assertNull(paused.track());
        assertEquals(5, paused.positionNow(99999));
    }

    @Test
    void picksBrowserDevice() {
        List<SpotifyProtocol.Device> list = SpotifyProtocol.parseDevices(json("""
                {"devices":[{"id":"phone","name":"iPhone","is_active":true,"type":"Smartphone"},
                            {"id":"web","name":"Web Player (Firefox)","is_active":false,"type":"Computer"},
                            {"id":"tv","name":"TV","is_restricted":true}]}"""));
        assertEquals(3, list.size());
        assertEquals("web", SpotifyProtocol.pickDevice(list, null).id());
        assertEquals("phone", SpotifyProtocol.pickDevice(list, "phone").id());
        assertEquals("web", SpotifyProtocol.pickDevice(list, "gone").id());
        assertEquals("phone", SpotifyProtocol.pickDevice(list.subList(0, 1), null).id());
        assertNull(SpotifyProtocol.pickDevice(List.of(), null));
        assertTrue(SpotifyProtocol.parseDevices(json("{}")).isEmpty());
    }

    @Test
    void parsesPlaylistsAndItems() {
        var page = SpotifyProtocol.parsePlaylists(json("""
                {"items":[{"id":"P1","type":"playlist","name":"Для игры","uri":"spotify:playlist:P1","owner":{"display_name":"me"},
                           "images":[{"url":"https://img/p1"}],"tracks":{"total":12}},
                          {"id":"P2","type":"playlist","name":"Новый формат","items":{"total":3},"images":null},
                          null],
                 "total":60,"next":"https://api.spotify.com/v1/me/playlists?offset=3"}"""), 0);
        assertEquals(2, page.items().size());
        assertEquals(60, page.total());
        assertEquals(2, page.nextOffset());
        MusicCollection p1 = page.items().get(0);
        assertEquals("spotify:playlist:P1", p1.id());
        assertEquals("spotify:playlist:P1", p1.uri());
        assertEquals(12, p1.total());
        assertEquals("me", p1.owner());
        assertEquals("https://img/p1", p1.coverUrl());
        assertEquals(3, page.items().get(1).total());
        assertNull(page.items().get(1).coverUrl());

        // плейлист: новый формат items[].item и старый items[].track; эпизоды подкастов пропускаем
        var items = SpotifyProtocol.parseItems(json("""
                {"items":[{"item":{"type":"track","id":"a","uri":"spotify:track:a","name":"A","duration_ms":1000,"artists":[]}},
                          {"track":{"type":"track","id":"b","uri":"spotify:track:b","name":"B","is_playable":false}},
                          {"item":{"type":"episode","id":"e","name":"E"}},
                          {"track":null}],
                 "total":4,"next":null}"""), p1, 0);
        assertEquals(2, items.items().size());
        assertEquals(-1, items.nextOffset());
        MusicTrack b = items.items().get(1);
        assertFalse(b.available());
        assertNotNull(b.unavailableReason());

        MusicCollection al = SpotifyProtocol.collection(json("""
                {"id":"A1","type":"album","name":"Альбом","artists":[{"name":"X"}],"total_tracks":9,"images":[{"url":"https://img/a"}]}"""));
        assertEquals(MusicCollection.Kind.ALBUM, al.kind());
        assertEquals("X", al.owner());
        assertEquals(9, al.total());
        var at = SpotifyProtocol.parseItems(json("""
                {"items":[{"type":"track","id":"t","uri":"spotify:track:t","name":"T"}],"total":20,"next":"x"}"""), al, 0);
        assertEquals("Альбом", at.items().get(0).album());
        assertEquals("https://img/a", at.items().get(0).coverUrl());
        assertEquals(1, at.nextOffset());
    }

    @Test
    void playerErrors() {
        assertEquals("PREMIUM_REQUIRED", SpotifyProtocol.reason("{\"error\":{\"status\":403,\"message\":\"Player command failed: Premium required\",\"reason\":\"PREMIUM_REQUIRED\"}}"));
        assertEquals("Not found", SpotifyProtocol.reason("{\"error\":{\"status\":404,\"message\":\"Not found\"}}"));
        assertNull(SpotifyProtocol.reason("<html>"));
        assertEquals(MusicError.SPOTIFY_PREMIUM, SpotifyConnect.errorFor(403, "PREMIUM_REQUIRED").error);
        assertEquals(MusicError.SPOTIFY_NO_DEVICE, SpotifyConnect.errorFor(404, "NO_ACTIVE_DEVICE").error);
        assertEquals(MusicError.SPOTIFY_NO_DEVICE, SpotifyConnect.errorFor(404, "Player command failed: No active device found").error);
        assertEquals(MusicError.SPOTIFY_RATE_LIMIT, SpotifyConnect.errorFor(429, null).error);
        assertEquals(MusicError.SPOTIFY_LOGIN, SpotifyConnect.errorFor(401, "The access token expired").error);
        assertEquals(MusicError.RESTRICTED, SpotifyConnect.errorFor(403, "User not registered in the Developer Dashboard").error);
        assertEquals(MusicError.API_ERROR, SpotifyConnect.errorFor(502, null).error);
    }

    @Test
    void noBuiltinClientIdInRepository() {
        // встроенного ключа в репозитории нет: константа пустая, ресурса нет
        assertEquals("", SpotifyConnect.DEFAULT_CLIENT_ID);
        assertEquals("", SpotifyConnect.builtinClientId());
    }
}
