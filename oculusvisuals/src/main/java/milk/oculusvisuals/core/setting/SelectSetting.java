package milk.oculusvisuals.core.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

import java.util.ArrayList;
import java.util.List;

/**
 * Выбор одного варианта из списка. Обычно список постоянный; {@link #dynamic()} разрешает менять его на ходу
 * (например, серверы из сетевого API): тогда сохранённое значение принимается и до того, как список загрузится.
 */
public class SelectSetting extends Setting<String> {
    private volatile List<String> options;
    private boolean dynamic;

    public SelectSetting(String name, String description, String defaultValue, String... options) {
        super(name, description, defaultValue);
        this.options = List.of(options);
        if (!this.options.contains(defaultValue)) throw new IllegalArgumentException("default not in options: " + defaultValue);
    }

    /** Список вариантов можно менять через {@link #setOptions}; любое непустое значение допустимо. */
    public SelectSetting dynamic() { dynamic = true; return this; }
    public boolean isDynamic() { return dynamic; }

    /** Новый список (только для dynamic). Вариант по умолчанию всегда остаётся первым. */
    public void setOptions(List<String> newOptions) {
        if (!dynamic) throw new IllegalStateException("static select: " + name());
        List<String> list = new ArrayList<>();
        list.add(defaultValue);
        for (String o : newOptions) if (o != null && !o.isBlank() && !list.contains(o)) list.add(o);
        options = List.copyOf(list);
    }

    /** Варианты; у dynamic текущее значение, которого нет в списке (ещё не загрузился), добавлено в конец. */
    public List<String> options() {
        List<String> o = options;
        if (dynamic && !o.contains(value)) {
            List<String> l = new ArrayList<>(o);
            l.add(value);
            return l;
        }
        return o;
    }

    public boolean is(String option) { return value.equals(option); }
    public int index() { return options().indexOf(value); }

    public void next() { List<String> o = options(); set(o.get((index() + 1) % o.size())); }
    public void previous() { List<String> o = options(); set(o.get((index() - 1 + o.size()) % o.size())); }

    @Override public void set(String v) {
        if (v == null) return;
        if (dynamic ? !v.isBlank() : options.contains(v)) super.set(v);
    }

    @Override public JsonElement save() { return new JsonPrimitive(value); }

    @Override public void load(JsonElement json) {
        if (json != null && json.isJsonPrimitive()) set(json.getAsString());
    }
}
