package milk.oculusvisuals.core.module;

import milk.oculusvisuals.OculusVisuals;
import milk.oculusvisuals.core.hud.HudModule;
import milk.oculusvisuals.core.render.WorldRenderContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/** Реестр модулей и рассылка событий. */
public final class ModuleRegistry {
    private static final List<Module> MODULES = new ArrayList<>();

    private ModuleRegistry() {}

    public static <M extends Module> M register(M m) {
        for (Module existing : MODULES) if (existing.id().equals(m.id())) throw new IllegalStateException("duplicate module " + m.id());
        MODULES.add(m);
        return m;
    }

    public static List<Module> all() { return Collections.unmodifiableList(MODULES); }

    /** Модули, которые игрок может видеть: без запрещённых сервером (меню, поиск, HUD, бинды). */
    public static List<Module> visible() {
        List<Module> out = new ArrayList<>();
        for (Module m : MODULES) if (!m.isBlocked()) out.add(m);
        return out;
    }

    /**
     * Применить блок-лист сервера к модулям: модуль запрещён, если запрещён его id (в нижнем регистре) или одна из
     * его {@link Module#requiredFeatures()}. @return сколько модулей сейчас запрещено.
     */
    public static int applyBlocklist(java.util.function.Predicate<String> blocked) {
        int n = 0;
        for (Module m : MODULES) {
            boolean b = blocked.test(milk.oculusvisuals.core.net.FeatureControl.normalize(m.id()));
            for (String f : m.requiredFeatures()) b |= blocked.test(f);
            m.setBlocked(b);
            if (b) n++;
        }
        return n;
    }

    public static List<Module> byCategory(ModuleCategory c) {
        List<Module> out = new ArrayList<>();
        for (Module m : MODULES) if (m.category() == c) out.add(m);
        return out;
    }

    public static List<HudModule> hudModules() {
        List<HudModule> out = new ArrayList<>();
        for (Module m : MODULES) if (m instanceof HudModule h) out.add(h);
        return out;
    }

    public static Optional<Module> byId(String id) {
        for (Module m : MODULES) if (m.id().equalsIgnoreCase(id)) return Optional.of(m);
        return Optional.empty();
    }

    @SuppressWarnings("unchecked")
    public static <M extends Module> M get(Class<M> type) {
        for (Module m : MODULES) if (type.isInstance(m)) return (M) m;
        throw new IllegalStateException("module not registered: " + type.getSimpleName());
    }

    public static boolean enabled(Class<? extends Module> type) {
        for (Module m : MODULES) if (type.isInstance(m)) return m.isEnabled();
        return false;
    }

    public static void clear() { MODULES.clear(); }

    // --- рассылка -------------------------------------------------------------------------------------
    private static void each(Consumer<Module> fn, String what) {
        for (Module m : MODULES) {
            if (!m.isEnabled()) continue;
            try {
                fn.accept(m);
            } catch (Exception e) {
                OculusVisuals.LOGGER.error("Модуль {}: ошибка в {}", m.id(), what, e);
            }
        }
    }

    public static void tick() { each(Module::onTick, "onTick"); }
    public static void renderWorld(WorldRenderContext ctx) { each(m -> m.onRenderWorld(ctx), "onRenderWorld"); }
    public static void renderOverlay(GuiGraphicsExtractor g, DeltaTracker d) { each(m -> m.onRenderOverlay(g, d), "onRenderOverlay"); }
    /** Удар по сущности; по скрытым от игрока (невидимые, наблюдатели) визуалы не срабатывают — иначе они их выдают. */
    public static void attack(Entity e) { if (milk.oculusvisuals.core.util.Visibility.hidden(e)) return; each(m -> m.onAttack(e), "onAttack"); }
    public static void totemPop(LivingEntity e) { each(m -> m.onTotemPop(e), "onTotemPop"); }
    public static void damage(LivingEntity e) { each(m -> m.onDamage(e), "onDamage"); }
    public static void entityDeath(LivingEntity e) { if (milk.oculusvisuals.core.util.Visibility.hidden(e)) return; each(m -> m.onEntityDeath(e), "onEntityDeath"); }
    public static void jump(LivingEntity e) { each(m -> m.onJump(e), "onJump"); }
    public static void joinWorld() { each(Module::onJoinWorld, "onJoinWorld"); }
    public static void disconnect() { each(Module::onDisconnect, "onDisconnect"); }

    /** Нажатие клавиши: сначала биндинги модулей, затем обработчики включённых модулей. */
    public static void key(int key) {
        for (Module m : MODULES) if (!m.isBlocked() && m.bind.isBound() && m.bind.get() == key) m.toggle();
        for (Module m : MODULES) {
            if (!m.isEnabled()) continue;
            try { if (m.onKey(key)) return; } catch (Exception e) { OculusVisuals.LOGGER.error("Модуль {}: onKey", m.id(), e); }
        }
    }
}
