package milk.oculusvisuals.core.net;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleRegistry;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Имена функций мода для Feature Control. Модуль — его id в нижнем регистре ({@code hitboxes}, {@code targethud}…),
 * плюс отдельные функции, которые не модули, — они перечислены здесь константами.
 */
public final class Features {
    private Features() {}

    /** Настройка «Показывать невидимых» (core/util/Visibility): визуалы на игроках в инвизе. */
    public static final String SHOW_INVISIBLE = "show_invisible";

    /** Функции, которые не модули. */
    public static final List<String> EXTRA = List.of(SHOW_INVISIBLE);

    public static String of(Module m) { return FeatureControl.normalize(m.id()); }

    /** Полный список: все модули реестра и отдельные функции, без повторов. */
    public static List<String> all() {
        Set<String> out = new LinkedHashSet<>();
        for (Module m : ModuleRegistry.all()) out.add(of(m));
        out.addAll(EXTRA);
        return new ArrayList<>(out);
    }

    public static boolean blocked(String feature) { return FeatureControl.blocked(feature); }
}
