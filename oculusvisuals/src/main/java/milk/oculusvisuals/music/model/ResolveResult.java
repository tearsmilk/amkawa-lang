package milk.oculusvisuals.music.model;

import java.util.List;

/** Ответ на ссылку: одна композиция или коллекция с первой страницей композиций. */
public record ResolveResult(MusicTrack track, MusicCollection collection, List<MusicTrack> firstPage) {
    public boolean isCollection() { return collection != null; }
}
