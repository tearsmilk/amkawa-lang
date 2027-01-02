package milk.oculusvisuals.music;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.config.ConfigManager;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/** Настройки музыки и последняя сессия: config/oculusvisuals/music.json (отдельно от профилей модулей). */
public final class MusicSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    // --- настройки виджета
    public float volume = 0.6f;
    public boolean muted = false;
    public boolean autoplay = true;
    public boolean autoAdvance = true;
    public boolean rememberPlaylist = true;
    public boolean resumeOnStart = false;
    public boolean playWhenMinimized = true;
    public boolean backgroundAnimations = true;
    public float animationIntensity = 0.7f;
    public boolean visualizer = true;
    public String quality = "auto";
    public boolean smoothVolume = true;
    public boolean shuffle = false;
    public String repeat = "OFF";            // OFF / ALL / ONE

    // --- Music Bridge API
    /** local — встроенный (открытые API платформ), remote — свой сервер apiUrl, mock — демо без сети. */
    public String apiMode = "local";
    public String apiUrl = "";
    public String customHost = "";
    public String deviceId = UUID.randomUUID().toString();
    /** Ключ Jamendo (бесплатно на devportal.jamendo.com) — второй открытый источник полных треков. */
    public String jamendoClientId = "";
    /** Свои ключи Spotify API (developer.spotify.com) — только чтобы читать списки треков плейлистов. */
    public String spotifyClientId = "";
    public String spotifyClientSecret = "";
    /**
     * Spotify Connect (вход через браузер, PKCE, без секрета): refresh token хранится только здесь, у пользователя.
     * Client ID берётся из spotifyClientId, а если он пуст — встроенный (если есть в сборке).
     */
    public String spotifyRefreshToken = "";
    public String spotifyUser = "";
    /** Выбранное устройство Spotify; пусто — браузерный Web Player, иначе активное. */
    public String spotifyDeviceId = "";
    /** Если песни нет в открытых источниках: skip — пропустить, app — открыть в Spotify / браузере. */
    public String fallback = "skip";
    public boolean allowVersions = false;
    /** Папка своих треков; пусто — config/oculusvisuals/music. */
    public String localFolder = "";

    /** Избранное (сердечки) — свой плейлист. */
    public java.util.List<milk.oculusvisuals.music.model.MusicTrack> favorites = new java.util.ArrayList<>();

    // --- радио (вкладка «Радио»)
    /** Избранные станции (сердечко в каталоге). */
    public java.util.List<milk.oculusvisuals.music.radio.RadioStation> favoriteStations = new java.util.ArrayList<>();
    /** Свои отметки рекламы: uuid станции → none / some. Важнее встроенных правил ads.json. */
    public java.util.Map<String, String> stationAds = new java.util.HashMap<>();
    /** Последняя станция (чтобы восстановить без сети). */
    public milk.oculusvisuals.music.radio.RadioStation lastStation;
    /** Фильтр каталога «Только без рекламы». */
    public boolean radioNoAdsOnly = false;
    /** Обложка трека по названию из эфира (iTunes Search), иначе — логотип станции. */
    public boolean radioTrackCovers = true;

    // --- последняя сессия
    public String lastUrl = "";
    public int lastIndex = 0;
    public double lastPosition = 0;

    private static MusicSettings instance;

    public static MusicSettings get() {
        if (instance == null) instance = load();
        return instance;
    }

    private static Path file() {
        Path root = ConfigManager.root();
        return (root != null ? root : Path.of("config", OculusVisuals.MOD_ID)).resolve("music.json");
    }

    private static MusicSettings load() {
        Path f = file();
        try {
            if (Files.exists(f)) {
                MusicSettings s = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), MusicSettings.class);
                if (s != null) {
                    if (s.favorites == null) s.favorites = new java.util.ArrayList<>();
                    if (s.favoriteStations == null) s.favoriteStations = new java.util.ArrayList<>();
                    if (s.stationAds == null) s.stationAds = new java.util.HashMap<>();
                    s.favoriteStations.removeIf(st -> st == null || st.uuid() == null || st.url() == null);
                    return s;
                }
            }
        } catch (Exception e) {
            OculusVisuals.LOGGER.warn("music.json не прочитан: {}", e.toString());
        }
        MusicSettings s = new MusicSettings();
        s.save();
        return s;
    }

    public void save() {
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            Files.writeString(f, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (Exception e) {
            OculusVisuals.LOGGER.warn("music.json не сохранён: {}", e.toString());
        }
    }

    public JsonObject stateJson() {
        JsonObject o = new JsonObject();
        o.addProperty("url", lastUrl);
        o.addProperty("index", lastIndex);
        o.addProperty("position_ms", Math.round(lastPosition * 1000));
        return o;
    }
}
