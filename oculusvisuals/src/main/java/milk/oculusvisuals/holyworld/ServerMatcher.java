package milk.oculusvisuals.holyworld;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Определяет текущий сервер HolyWorld по тексту, который сервер сам показывает: скорборд, шапка / подвал таба,
 * название сервера в списке. Сравниваем с отображаемыми именами из /v1/servers без цветовых кодов и регистра.
 * Совпадение должно стоять «словом»: «#1» не находится внутри «#17», «Лайт» — внутри «КланЛайт».
 * Из нескольких совпадений побеждает самое длинное (самое конкретное) имя.
 */
public final class ServerMatcher {
    private ServerMatcher() {}

    /** Нормализация для сравнения: без кодов, нижний регистр, ё → е, № → #, лишние пробелы и рамки убраны. */
    public static String normalize(String s) {
        if (s == null) return "";
        String r = HwParse.clean(s).toLowerCase(Locale.ROOT).replace('ё', 'е').replace('№', '#');
        StringBuilder b = new StringBuilder(r.length());
        for (int i = 0; i < r.length(); i++) {
            char c = r.charAt(i);
            b.append(Character.isLetterOrDigit(c) || c == '#' || c == '.' || c == '_' ? c : ' ');
        }
        return b.toString().replaceAll("\\s+", " ").trim();
    }

    /** Варианты написания имени сервера: целиком, части через «·», без «#», без повтора номера («Остров #1 #1»). */
    static List<String> variants(String id, String display) {
        Set<String> out = new LinkedHashSet<>();
        String full = HwParse.clean(display);
        List<String> forms = new ArrayList<>();
        forms.add(full);
        for (String part : full.split("[·|]")) forms.add(part);
        for (String f : forms) {
            String n = normalize(f);
            n = n.replaceAll("(#\\d+) \\1$", "$1");           // «остров #1 #1» → «остров #1»
            if (!n.isEmpty() && n.chars().anyMatch(Character::isDigit)) {
                out.add(n);
                out.add(n.replace("#", "").replaceAll("\\s+", " ").trim()); // «дуолайт 17»
                out.add(n.replace(" #", "#"));                               // «дуолайт#17»
            }
        }
        if (id != null && !id.isBlank()) out.add(id.toLowerCase(Locale.ROOT));
        out.removeIf(v -> v.length() < 3);
        return new ArrayList<>(out);
    }

    /** Ищет сервер в одном тексте; null — не нашли. */
    public static String match(Map<String, String> servers, String text) {
        String hay = normalize(text);
        if (hay.isEmpty() || servers == null) return null;
        String best = null;
        int bestLen = 0;
        for (var e : servers.entrySet()) {
            for (String v : variants(e.getKey(), e.getValue())) {
                if (v.length() > bestLen && containsWord(hay, v)) { best = e.getKey(); bestLen = v.length(); }
            }
        }
        return best;
    }

    /** Ищет по источникам в порядке приоритета: первый источник, где нашлось, и решает. */
    public static String match(Map<String, String> servers, List<String> textsByPriority) {
        for (String t : textsByPriority) {
            String id = match(servers, t);
            if (id != null) return id;
        }
        return null;
    }

    static boolean containsWord(String hay, String needle) {
        int from = 0;
        while (true) {
            int i = hay.indexOf(needle, from);
            if (i < 0) return false;
            int end = i + needle.length();
            boolean leftOk = i == 0 || !Character.isLetterOrDigit(hay.charAt(i - 1));
            boolean rightOk = end >= hay.length() || !Character.isLetterOrDigit(hay.charAt(end))
                    && !(hay.charAt(end) == '.' && end + 1 < hay.length() && Character.isDigit(hay.charAt(end + 1)));
            if (leftOk && rightOk) return true;
            from = i + 1;
        }
    }
}
