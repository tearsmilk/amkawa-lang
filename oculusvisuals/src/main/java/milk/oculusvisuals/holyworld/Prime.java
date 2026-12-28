package milk.oculusvisuals.holyworld;

import milk.oculusvisuals.holyworld.HwModel.Scheduled;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Режим Prime: человекочитаемые названия событий, ближайшие запуски из расписания и форматирование времени
 * («через 2 ч 15 мин», «идёт 12 мин»). Без Minecraft — чтобы проверялось тестами.
 */
public final class Prime {
    private Prime() {}

    /** Сколько после времени старта запись расписания ещё показывается («сейчас»), пока API не отдаст следующий запуск. */
    public static final long KEEP_STARTED_MS = 5 * 60_000L;

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry("pandora_box", "Ящик Пандоры"),
            Map.entry("bosses", "Боссы"),
            Map.entry("new_year", "Новый год"),
            Map.entry("test_chamber", "Испытательная камера"),
            Map.entry("golden_bob", "Золотой Боб"),
            Map.entry("ancient_city", "Древний город"));

    /** Ключ события для сравнения: нижний регистр, пробелы и дефисы → «_». */
    public static String key(String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT).replaceAll("[\\s\\-]+", "_");
    }

    /** «pandora_box» → «Ящик Пандоры»; неизвестный id — без подчёркиваний, с заглавной («lava_rise» → «Lava rise»). */
    public static String name(String id) {
        String k = key(id);
        String known = NAMES.get(k);
        if (known != null) return known;
        String s = HwParse.clean(id == null ? "" : id).replace('_', ' ').replaceAll("\\s+", " ").trim();
        if (s.isEmpty()) return "Событие";
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    /**
     * Ближайшие запуски по возрастанию времени. Уже начавшиеся больше {@link #KEEP_STARTED_MS} назад отбрасываются
     * (их следующий запуск придёт со следующим ответом); при равном времени — по названию.
     */
    public static List<Scheduled> upcoming(Map<String, Long> timetable, long now) {
        List<Scheduled> out = new ArrayList<>();
        if (timetable == null) return out;
        for (var e : timetable.entrySet()) {
            Long t = e.getValue();
            if (t != null && t > 0 && t >= now - KEEP_STARTED_MS) out.add(new Scheduled(e.getKey(), t));
        }
        out.sort(Comparator.comparingLong(Scheduled::time).thenComparing(s -> name(s.id())));
        return out;
    }

    /**
     * Обратный отсчёт: «через 45 с», «через 4 мин 30 с» (меньше 10 минут — с секундами), «через 25 мин»,
     * «через 2 ч 15 мин», «через 3 ч», «через 1 д 4 ч»; ноль и меньше — «сейчас».
     */
    public static String countdown(long ms) {
        if (ms <= 0) return "сейчас";
        long s = (ms + 999) / 1000;                      // 0,3 с до старта — ещё «через 1 с», а не «через 0 с»
        return "через " + span(s, true);
    }

    /** Сколько уже идёт: «идёт 34 с», «идёт 12 мин», «идёт 1 ч 5 мин». */
    public static String elapsed(long ms) {
        return "идёт " + span(Math.max(0, ms / 1000), false);
    }

    private static String span(long s, boolean secondsUnder10Min) {
        if (s < 60) return s + " с";
        long d = s / 86400, h = s % 86400 / 3600, m = s % 3600 / 60, sec = s % 60;
        if (d > 0) return d + " д" + (h > 0 ? " " + h + " ч" : "");
        if (h > 0) return h + " ч" + (m > 0 ? " " + m + " мин" : "");
        if (secondsUnder10Min && m < 10 && sec > 0) return m + " мин " + sec + " с";
        return m + " мин";
    }

    /** Подпись статуса события, идущего сейчас. */
    public static String state(HwModel.PrimeEvent e, long now) {
        if (e.running()) return e.startedAt() > 0 ? elapsed(now - e.startedAt()) : "идёт";
        if ("PENDING".equalsIgnoreCase(e.state())) {
            return e.scheduledAt() > now ? "старт " + countdown(e.scheduledAt() - now) : "скоро старт";
        }
        return e.state().isEmpty() ? "" : e.state().toLowerCase(Locale.ROOT);
    }
}
