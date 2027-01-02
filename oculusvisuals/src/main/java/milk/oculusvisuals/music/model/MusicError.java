package milk.oculusvisuals.music.model;

/** Ошибки и состояния, которые показывает виджет (никаких сообщений в чат). */
public enum MusicError {
    INVALID_LINK("Некорректная ссылка", "Вставьте ссылку на трек, альбом или плейлист"),
    UNSUPPORTED_PLATFORM("Платформа не поддерживается", "Spotify, SoundCloud, YouTube, YouTube Music, Audius"),
    UNAVAILABLE("Композиция недоступна", "Удалена, скрыта или закрыта для вашего региона"),
    API_ERROR("Ошибка Music Bridge API", "Сервер ответил ошибкой — попробуйте позже"),
    AUTH_REQUIRED("Нужна авторизация", "Источник требует вход — подключите его на сервере Music Bridge"),
    OFFLINE("Нет подключения к интернету", "Проверьте соединение"),
    RESTRICTED("Ограничение платформы", "Платформа не разрешает играть этот трек вне своего плеера"),
    FORMAT("Формат не поддерживается", "Поддерживаются MP3, OGG и WAV"),
    PLAYBACK("Ошибка воспроизведения", "Поток оборвался — пробуем переподключиться"),
    SPOTIFY_PREMIUM("Нужен Spotify Premium", "Spotify разрешает управлять воспроизведением только с Premium"),
    SPOTIFY_NO_DEVICE("Нет устройства Spotify", "Открой open.spotify.com в браузере и нажми там «Играть» один раз"),
    SPOTIFY_LOGIN("Войди в Spotify", "Меню «•••» → «Spotify» → «Войти в Spotify»"),
    SPOTIFY_RATE_LIMIT("Spotify просит подождать", "Слишком много запросов — повторю через несколько секунд"),
    RADIO_UNAVAILABLE("Станция недоступна", "Сервер станции не отвечает — попробуй другую"),
    RADIO_FORMAT("Формат не поддерживается", "Станция вещает в OGG / FLAC / HLS — мод играет MP3 и AAC"),
    RADIO_CATALOG("Каталог радио недоступен", "Radio Browser не отвечает — попробуй позже");

    public final String title;
    public final String hint;

    MusicError(String title, String hint) {
        this.title = title;
        this.hint = hint;
    }

    /** Исключение с кодом ошибки — для CompletableFuture. */
    public static final class Failure extends RuntimeException {
        public final MusicError error;
        public final String detail;

        public Failure(MusicError error, String detail) {
            super(error.name() + (detail == null ? "" : ": " + detail));
            this.error = error;
            this.detail = detail;
        }
    }

    public Failure fail(String detail) { return new Failure(this, detail); }

    public static MusicError of(Throwable t) {
        while (t != null && !(t instanceof Failure) && t.getCause() != null && t.getCause() != t) t = t.getCause();
        if (t instanceof Failure f) return f.error;
        if (t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException
                || t instanceof java.net.http.HttpConnectTimeoutException || t instanceof java.nio.channels.UnresolvedAddressException) return OFFLINE;
        return API_ERROR;
    }
}
