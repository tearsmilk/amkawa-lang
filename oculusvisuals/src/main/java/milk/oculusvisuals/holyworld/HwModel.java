package milk.oculusvisuals.holyworld;

import java.util.List;
import java.util.Map;

/** Данные публичного API HolyWorld (https://api.holyworld.me), уже разобранные и очищенные от цветовых кодов. */
public final class HwModel {
    private HwModel() {}

    /** Сделка обмена монет: курс и время (мс с эпохи). */
    public record Trade(double rate, long time) {}

    /** Активное событие на сервере. rare — как пришло от API («LEGENDARY», «normal_plains», «Обычный»…). */
    public record Event(String instanceId, String id, String name, String rare) {}

    public record Candidate(String id, String name, long votes, String rare) {}

    public record Voting(String instanceId, String id, String title, List<Candidate> candidates) {
        public long total() { long s = 0; for (Candidate c : candidates) s += Math.max(0, c.votes()); return s; }

        /** Индекс лидера (больше всех голосов, при равенстве — первый) или -1, если голосов ещё нет. */
        public int leader() {
            int best = -1;
            long max = 0;
            for (int i = 0; i < candidates.size(); i++) if (candidates.get(i).votes() > max) { max = candidates.get(i).votes(); best = i; }
            return best;
        }
    }

    /**
     * Событие Prime, идущее сейчас (/v2/prime/events/current). state — «PENDING» (ждёт старта) или «RUNNING»;
     * scheduledAt / startedAt — мс с эпохи, 0 — не пришло.
     */
    public record PrimeEvent(String uuid, String server, String plugin, String template, String state,
                             long scheduledAt, long startedAt) {
        public boolean running() { return "RUNNING".equalsIgnoreCase(state); }
    }

    /** Запуск из расписания Prime (/v2/prime/events/timetable): id события и время старта (мс с эпохи). */
    public record Scheduled(String id, long time) {}

    /** Снимок всех данных: что успели получить (null — ещё не получали или ошибка). */
    public record Snapshot(Map<String, String> servers, Map<String, List<Event>> events,
                           Map<String, List<Voting>> votings, List<Trade> trades) {}
}
