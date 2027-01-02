package milk.oculusvisuals.holyworld;

import java.nio.file.Path;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Две локальные истории курса — Lite и Prime — с файлами {@code coins_lite.json} / {@code coins_prime.json} в папке
 * {@code config/oculusvisuals/holyworld/}. Загружается один раз при первом обращении; раз в пару минут старое
 * обрезается, а изменённое сохраняется в фоне; при выходе из игры и выключении модуля — сразу.
 */
public final class CoinArchive {
    private static final long SAVE_EVERY_MS = 2 * 60_000L;

    public final CoinHistory lite = new CoinHistory(), prime = new CoinHistory();
    private final Path dir;
    private volatile boolean loaded;
    private long nextSave;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "OculusVisuals-HolyWorld-history");
        t.setDaemon(true);
        return t;
    });

    public CoinArchive(Path dir) { this.dir = dir; }

    public CoinHistory of(boolean primeMode) { ensureLoaded(); return primeMode ? prime : lite; }

    /** Прочитать файлы (один раз). */
    public synchronized void ensureLoaded() {
        if (loaded || dir == null) return;
        loaded = true;
        lite.load(dir.resolve("coins_lite.json"));
        prime.load(dir.resolve("coins_prime.json"));
        long now = System.currentTimeMillis();
        lite.prune(now, CoinHistory.KEEP_MS);
        prime.prune(now, CoinHistory.KEEP_MS);
    }

    /** С тика: периодическая обрезка и сохранение в фоне. */
    public void tick(long now) {
        if (!loaded || now < nextSave) return;
        nextSave = now + SAVE_EVERY_MS;
        lite.prune(now, CoinHistory.KEEP_MS);
        prime.prune(now, CoinHistory.KEEP_MS);
        if (lite.dirty() || prime.dirty()) io.execute(this::write);
    }

    /** Сохранить сейчас и дождаться (выход из игры). */
    public void saveNow() {
        if (!loaded) return;
        try {
            io.submit(this::write).get(5, TimeUnit.SECONDS);
        } catch (Exception ignored) {}
    }

    private void write() {
        try {
            if (lite.dirty()) lite.save(dir.resolve("coins_lite.json"));
            if (prime.dirty()) prime.save(dir.resolve("coins_prime.json"));
        } catch (Exception e) {
            milk.oculusvisuals.OculusVisuals.LOGGER.warn("HolyWorld: не удалось сохранить историю курса: {}", e.toString());
        }
    }
}
