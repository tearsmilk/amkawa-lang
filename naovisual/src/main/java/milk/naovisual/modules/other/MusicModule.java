package milk.naovisual.modules.other;

import milk.naovisual.core.media.NowPlaying;
import milk.naovisual.core.module.Module;
import milk.naovisual.core.module.ModuleCategory;
import milk.naovisual.core.setting.BooleanSetting;
import milk.naovisual.core.setting.NumberSetting;

/** Музыка в острове: что играет на компьютере, бегущая строка и эквалайзер. */
public class MusicModule extends Module {
    public final BooleanSetting artist = add(new BooleanSetting("Исполнитель", "Показывать исполнителя после названия", true));
    public final BooleanSetting showPaused = add(new BooleanSetting("Пауза", "Показывать трек и на паузе (эквалайзер замрёт)", true));
    public final NumberSetting scrollSpeed = add(new NumberSetting("Скорость строки", "Скорость бегущей строки", 26, 8, 80, 1, " px/с"));
    public final NumberSetting bars = add(new NumberSetting("Полосы", "Сколько полос в эквалайзере", 5, 3, 8, 1));

    public MusicModule() {
        super("Music", "Музыка", "Трек из Spotify / «Музыки» (Windows — любой плеер) в острове: бегущая строка и эквалайзер", ModuleCategory.OTHER);
    }

    @Override public boolean defaultEnabled() { return true; }
    @Override public void onEnable() { NowPlaying.start(); }
    @Override public void onDisable() { NowPlaying.stop(); }

    /** Трек для острова или null. */
    public NowPlaying.Track track() {
        if (!isEnabled()) return null;
        // своё воспроизведение из раздела «Музыка» — приоритетнее системного плеера
        milk.naovisual.music.MusicPlayer p = milk.naovisual.music.MusicPlayer.get();
        milk.naovisual.music.model.MusicTrack mt = p.display();
        if (mt != null && (p.isPlaying() || p.status() == milk.naovisual.music.MusicPlayer.Status.PAUSED)) {
            return new NowPlaying.Track(mt.title(), mt.artist() == null ? "" : mt.artist(), mt.source().title, p.isPlaying());
        }
        NowPlaying.Track t = NowPlaying.current();
        if (t == null || (!t.playing() && !showPaused.on())) return null;
        return t;
    }
}
