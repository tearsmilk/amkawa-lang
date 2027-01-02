package milk.oculusvisuals.music.radio;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TrackCoversTest {
    @Test
    void searchTermOnlyForSongs() {
        assertEquals("Кино Группа крови", TrackCovers.term("Кино - Группа крови (Remastered 2019)"));
        assertEquals("BRINZ Can't lose", TrackCovers.term("BRINZ – Can't lose"));
        assertNull(TrackCovers.term("Radio Record"), "без «исполнитель - трек» не ищем");
        assertNull(TrackCovers.term("Реклама - Европа Плюс"));
        assertNull(TrackCovers.term(null));
    }

    @Test
    void artworkFromItunesAnswer() {
        String json = "{\"resultCount\":1,\"results\":[{\"wrapperType\":\"track\",\"artistName\":\"Kino\","
                + "\"artworkUrl100\":\"https://is1-ssl.mzstatic.com/image/thumb/Music/v4/ab/cd/source/100x100bb.jpg\"}]}";
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/Music/v4/ab/cd/source/600x600bb.jpg", TrackCovers.artwork(json));
        assertNull(TrackCovers.artwork("{\"resultCount\":0,\"results\":[]}"));
        assertNull(TrackCovers.artwork("oops"));
    }
}
