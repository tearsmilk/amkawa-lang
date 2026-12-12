package milk.oculusvisuals.music;

import milk.oculusvisuals.music.api.Matcher;
import milk.oculusvisuals.music.model.MusicTrack;
import milk.oculusvisuals.music.model.PlaybackType;
import milk.oculusvisuals.music.model.Source;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MatcherTest {
    private static MusicTrack t(String title, String artist, long sec) {
        return new MusicTrack("x:" + title, Source.AUDIUS, title, artist, null, null, sec * 1000, PlaybackType.STREAM, null, null, true, null);
    }

    @Test
    void picksOriginalNotRemix() {
        List<MusicTrack> c = List.of(
                t("Daft Punk - One More Time (Sury Have Dubz Remix)", "Sury Have Dubz", 240),
                t("One More Time", "Daft Punk", 320),
                t("One More Time cover", "Someone", 300));
        assertEquals("One More Time", Matcher.best("One More Time", "Daft Punk", 320_000, c, false).title());
    }

    @Test
    void artistInTitle() {
        List<MusicTrack> c = List.of(t("Shadowraze - Astral step", "Bang", 150));
        assertNotNull(Matcher.best("Astral Step", "SHADOWRAZE", 0, c, false));
        assertNull(Matcher.best("Juggernaut", "SHADOWRAZE", 0, c, false));
    }

    @Test
    void normalizes() {
        assertEquals("нет тебя", Matcher.norm("Нет тебя (feat. Дора) [Official Video]"));
    }
}
