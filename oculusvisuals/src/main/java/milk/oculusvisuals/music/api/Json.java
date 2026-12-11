package milk.oculusvisuals.music.api;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Безопасное чтение полей JSON. */
final class Json {
    private Json() {}

    static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return null;
        JsonElement e = o.get(key);
        return e.isJsonPrimitive() ? e.getAsString() : null;
    }

    static String str(JsonObject o, String key, String def) {
        String s = str(o, key);
        return s == null ? def : s;
    }

    static long num(JsonObject o, String key, long def) {
        try { return o != null && o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsLong() : def; } catch (Exception e) { return def; }
    }

    static boolean bool(JsonObject o, String key, boolean def) {
        try { return o != null && o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsBoolean() : def; } catch (Exception e) { return def; }
    }

    static JsonObject obj(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : null;
    }
}
