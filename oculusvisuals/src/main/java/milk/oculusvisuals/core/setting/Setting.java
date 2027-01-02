package milk.oculusvisuals.core.setting;

import com.google.gson.JsonElement;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Базовая настройка модуля: имя, описание, значение по умолчанию, условие видимости и сериализация в JSON. */
public abstract class Setting<T> {
    private final String name;
    private final String description;
    protected final T defaultValue;
    protected T value;
    private BooleanSupplier visible = () -> true;
    private String feature;           // отдельная функция Feature Control: запрещена сервером — настройка скрыта
    private Consumer<T> onChange = v -> {};
    private String key;               // ключ в JSON, если имя поменяли, а сохранённые значения терять нельзя

    protected Setting(String name, String description, T defaultValue) {
        this.name = name;
        this.description = description;
        this.defaultValue = defaultValue;
        this.value = defaultValue;
    }

    public String name() { return name; }
    public String description() { return description; }
    public T get() { return value; }
    public T defaultValue() { return defaultValue; }

    public void set(T v) {
        if (v == null) return;
        T old = value;
        value = v;
        if (old == null || !old.equals(v)) onChange.accept(v);
    }

    public void reset() { set(defaultValue); }

    /** Показывать настройку только при выполнении условия (например, когда включён родительский флажок). */
    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S visibleWhen(BooleanSupplier condition) {
        this.visible = condition;
        return (S) this;
    }

    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S onChange(Consumer<T> listener) {
        this.onChange = listener;
        return (S) this;
    }

    /** Настройка — отдельная функция для Feature Control (см. core/net/Features): запрещённую сервер прячет из меню. */
    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S feature(String name) {
        this.feature = name;
        return (S) this;
    }

    public String feature() { return feature; }

    /** Запрещена ли настройка сервером (тогда её нет нигде в интерфейсе и она ведёт себя как значение «выкл»). */
    public boolean isBlocked() { return feature != null && milk.oculusvisuals.core.net.FeatureControl.blocked(feature); }

    public boolean isVisible() { return !isBlocked() && visible.getAsBoolean(); }

    public abstract JsonElement save();
    public abstract void load(JsonElement json);

    /** Явный ключ в JSON (например, прежнее имя после переименования настройки — чтобы значения не сбросились). */
    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S key(String key) {
        this.key = key;
        return (S) this;
    }

    /** Короткий ключ для JSON: имя без пробелов, в нижнем регистре (или заданный через {@link #key(String)}). */
    public String key() {
        return key != null ? key : name.toLowerCase().replace(' ', '_');
    }
}
