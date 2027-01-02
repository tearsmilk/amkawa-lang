package milk.oculusvisuals.music;

import milk.oculusvisuals.music.api.LinkParser;
import milk.oculusvisuals.music.api.MockMusicApi;
import milk.oculusvisuals.music.model.Source;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LinkParserTest {
    private static LinkParser.Link p(String s) { return LinkParser.parse(s, "music.example.org"); }

    @Test
    void detectsPlatforms() {
        assertEquals(Source.SPOTIFY, p("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=x").source());
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", p("https://open.spotify.com/intl-ru/track/4uLU6hMCjMI75M1A2tKUQC").id());
        assertEquals(LinkParser.Kind.PLAYLIST, p("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M").kind());
        assertEquals(LinkParser.Kind.ALBUM, p("spotify:album:1DFixLWuPkv3KT3TnV35m3").kind());
        assertEquals(Source.YOUTUBE, p("https://youtu.be/dQw4w9WgXcQ").source());
        assertEquals("dQw4w9WgXcQ", p("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=10").id());
        assertEquals(LinkParser.Kind.PLAYLIST, p("https://www.youtube.com/playlist?list=PL123").kind());
        assertEquals(Source.YOUTUBE_MUSIC, p("https://music.youtube.com/watch?v=abc").source());
        assertEquals(LinkParser.Kind.PLAYLIST, p("https://soundcloud.com/user/sets/my-set").kind());
        assertEquals(LinkParser.Kind.TRACK, p("https://soundcloud.com/user/track-name").kind());
        assertEquals(LinkParser.Kind.PLAYLIST, p("https://audius.co/artist/playlist/chill-123").kind());
        assertEquals(LinkParser.Kind.TRACK, p("https://audius.co/artist/song-456").kind());
        assertEquals(Source.CUSTOM, p("https://music.example.org/track/42").source());
        assertEquals(Source.DIRECT, p("https://cdn.example.com/a/song.mp3").source());
        assertEquals(Source.CUSTOM, p("https://example.com/page").source());
        assertEquals(LinkParser.Kind.UNKNOWN, p("https://example.com/page").kind());
        assertNull(p("просто текст"));
        assertEquals(Source.SPOTIFY, p("open.spotify.com/track/abc").source());
    }

    @Test
    void mockApiPages() throws Exception {
        MockMusicApi api = new MockMusicApi();
        var res = api.resolve("anything").get();
        assertTrue(res.isCollection());
        assertEquals(50, res.firstPage().size());
        var page = api.playlistTracks(res.collection(), 100, 50).get();
        assertEquals(20, page.items().size());
        assertEquals(-1, page.nextOffset());
    }
}
