package milk.oculusvisuals.holyworld;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Режим «Авто»: Lite или Prime — по тому, что показывает сервер. Признаки проверяются от самых надёжных к слабым,
 * первый уверенный ответ решает:
 * <ol>
 *   <li>ServerMatcher нашёл в скорборде / табе сервер из списка Lite (/v1/servers) — Lite;</li>
 *   <li>адрес сервера: метка хоста с «prime» (prime.holyworld.ru) — Prime, с «lite» — Lite;</li>
 *   <li>тексты по приоритету (скорборд, шапка / подвал таба, название в списке серверов): слово «Prime» / «Прайм» —
 *       Prime, но только если в том же тексте нет признака Lite («Лайт», «ДуоЛайт», «Lite»…). Так донат-ранг «Prime»
 *       или реклама «Заходи на Prime» в скорборде Lite-сервера, где рядом стоит его имя, режим не переключают.</li>
 * </ol>
 * «Prime» ищется только целым словом: «Primer», «Supreme», «Elite» не считаются. Ничего не нашли — null
 * (модуль держит прошлый ответ, а без него — Lite).
 */
public final class ModeDetector {
    private ModeDetector() {}

    public enum Kind { LITE, PRIME }

    private static final Pattern PRIME = Pattern.compile("(?<![\\p{L}\\p{N}])(?:holy\\s?(?:world\\s?)?)?(?:prime|прайм)(?![\\p{L}\\p{N}])");
    private static final Pattern LITE = Pattern.compile("(?<![\\p{L}\\p{N}])(?:solo|duo|trio|clan|соло|дуо|трио|клан)?(?:lite|лайт)(?![\\p{L}])");

    /** Вердикт по одному тексту: признак Lite важнее (см. описание класса); null — признаков нет. */
    public static Kind verdict(String text) {
        String n = ServerMatcher.normalize(text);
        if (n.isEmpty()) return null;
        if (LITE.matcher(n).find()) return Kind.LITE;
        if (PRIME.matcher(n).find()) return Kind.PRIME;
        return null;
    }

    /** Вердикт по адресу: метки хоста (без порта), «prime» / «lite» внутри метки. */
    public static Kind fromAddress(String address) {
        if (address == null || address.isBlank()) return null;
        String host = address.trim().toLowerCase(Locale.ROOT);
        int colon = host.lastIndexOf(':');
        if (colon > 0 && host.indexOf(':') == colon) host = host.substring(0, colon);
        boolean prime = false, lite = false;
        for (String label : host.split("\\.")) {
            if (label.contains("prime")) prime = true;
            if (label.contains("lite") && !label.contains("elite")) lite = true;
        }
        return prime == lite ? null : prime ? Kind.PRIME : Kind.LITE;
    }

    /**
     * @param address    адрес сервера из списка (ServerData.ip)
     * @param liteServer id Lite-сервера, найденного ServerMatcher (null — не нашёл)
     * @param texts      скорборд, таб, название сервера — по убыванию доверия
     * @return режим или null — признаков нет
     */
    public static Kind detect(String address, String liteServer, List<String> texts) {
        if (liteServer != null) return Kind.LITE;
        Kind k = fromAddress(address);
        if (k != null) return k;
        if (texts != null) for (String t : texts) {
            k = verdict(t);
            if (k != null) return k;
        }
        return null;
    }
}
