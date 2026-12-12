package milk.oculusvisuals.music.radio;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Метка рекламы у станции: «Нет рекламы», «Бывает реклама» или неизвестно. Источник — встроенный список правил
 * {@code assets/oculusvisuals/radio/ads.json} ({match: регулярное выражение по названию / адресу потока / сайту / тегам,
 * ads: none | some}; первое совпавшее правило побеждает), а отметка пользователя из music.json важнее правил.
 */
public final class AdRules {
    public enum Ads {
        NONE("Нет рекламы"), SOME("Бывает реклама"), UNKNOWN("");
        public final String label;
        Ads(String label) { this.label = label; }

        public static Ads parse(String s) {
            if (s == null) return UNKNOWN;
            return switch (s.trim().toLowerCase(Locale.ROOT)) {
                case "none", "no", "free" -> NONE;
                case "some", "yes", "maybe" -> SOME;
                default -> UNKNOWN;
            };
        }

        /** Значение для music.json. */
        public String key() { return this == NONE ? "none" : this == SOME ? "some" : ""; }
    }

    record Rule(Pattern pattern, Ads ads) {}

    private final List<Rule> rules;
    private static AdRules builtin;

    private AdRules(List<Rule> rules) { this.rules = rules; }

    public int size() { return rules.size(); }

    /** Правила из JSON ({"rules": [...]} или просто массив). Ошибочные выражения пропускаются. */
    public static AdRules parse(String json) {
        List<Rule> out = new ArrayList<>();
        try {
            JsonElement root = JsonParser.parseString(json);
            Iterable<JsonElement> arr = root.isJsonArray() ? root.getAsJsonArray()
                    : root.getAsJsonObject().getAsJsonArray("rules");
            for (JsonElement e : arr) {
                if (!e.isJsonObject()) continue;
                JsonObject o = e.getAsJsonObject();
                if (!o.has("match") || !o.has("ads")) continue;
                Ads a = Ads.parse(o.get("ads").getAsString());
                if (a == Ads.UNKNOWN) continue;
                try {
                    out.add(new Rule(Pattern.compile(o.get("match").getAsString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS), a));
                } catch (PatternSyntaxException ignored) {}
            }
        } catch (Exception ignored) {}
        return new AdRules(List.copyOf(out));
    }

    /** Встроенный список из ресурсов мода (читается один раз). */
    public static synchronized AdRules builtin() {
        if (builtin == null) {
            String json = "[]";
            try (InputStream in = AdRules.class.getResourceAsStream("/assets/oculusvisuals/radio/ads.json")) {
                if (in != null) json = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
            builtin = parse(json);
        }
        return builtin;
    }

    /** Что говорят правила о станции (без учёта отметок пользователя). */
    public Ads classify(RadioStation s) {
        if (s == null) return Ads.UNKNOWN;
        String hay = haystack(s);
        for (Rule r : rules) if (r.pattern.matcher(hay).find()) return r.ads;
        return Ads.UNKNOWN;
    }

    /** Итоговая метка: отметка пользователя (uuid → none / some), иначе правила. */
    public Ads effective(RadioStation s, Map<String, String> user) {
        if (s == null) return Ads.UNKNOWN;
        if (user != null) {
            Ads u = Ads.parse(user.get(s.uuid()));
            if (u != Ads.UNKNOWN) return u;
        }
        return classify(s);
    }

    /** Строка, по которой ищут правила: «название | адрес потока | сайт | теги» (адреса без схемы). */
    static String haystack(RadioStation s) {
        return nz(s.name()) + " | " + stripScheme(s.url()) + " | " + stripScheme(s.homepage()) + " | " + nz(s.tags());
    }

    private static String stripScheme(String u) {
        if (u == null) return "";
        int i = u.indexOf("://");
        return i >= 0 ? u.substring(i + 3) : u;
    }

    private static String nz(String s) { return s == null ? "" : s; }
}
