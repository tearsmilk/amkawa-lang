package milk.oculusvisuals.modules.other;

import milk.oculusvisuals.core.media.NowPlaying;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.NumberSetting;

/** Музыка в острове: что играет на компьютере, бегущая строка и эквалайзер. */
public class MusicModule extends Module {
    public final BooleanSetting artist = add(new BooleanSetting("Исполнитель", "Показывать исполнителя после названия", true));
    public final BooleanSetting showPaused = add(new BooleanSetting("Пауза", "Показывать трек и на паузе (эквалайзер замрёт)", true));
    public final NumberSetting scrollSpeed = add(new NumberSetting("Скорость строки", "Скорость бегущей строки", 26, 8, 80, 1, " px/с"));
    public final NumberSetting bars = add(new NumberSetting("Полосы", "Сколько полос в эквалайзере", 5, 3, 8, 1));

    public MusicModule() {
        super("Music", "Музыка", "Трек из Spotify / «Музыки» / радио (Windows — любой плеер) в острове: бегущая строка и эквалайзер", ModuleCategory.OTHER);
    }

    @Override public boolean defaultEnabled() { return true; }
    @Override public void onEnable() { NowPlaying.start(); }
    @Override public void onDisable() { NowPlaying.stop(); }

    /** Трек для острова или null. */
    public NowPlaying.Track track() {
        if (!isEnabled()) return null;
        // своё воспроизведение из раздела «Музыка» — приоритетнее системного плеера
        milk.oculusvisuals.music.MusicPlayer p = milk.oculusvisuals.music.MusicPlayer.get();
        milk.oculusvisuals.music.model.MusicTrack mt = p.display();
        if (mt != null && (p.isPlaying() || p.status() == milk.oculusvisuals.music.MusicPlayer.Status.PAUSED)) {
            // радио: источник — название станции (трек из эфира — в названии и исполнителе)
            String src = mt.source() == milk.oculusvisuals.music.model.Source.RADIO && mt.album() != null ? mt.album() : mt.source().title;
            return new NowPlaying.Track(mt.title(), mt.artist() == null ? "" : mt.artist(), src, p.isPlaying());
        }
        NowPlaying.Track t = NowPlaying.current();
        if (t == null || (!t.playing() && !showPaused.on())) return null;
        return t;
    }
}
