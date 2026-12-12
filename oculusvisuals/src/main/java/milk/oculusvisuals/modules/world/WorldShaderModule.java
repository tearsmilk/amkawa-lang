package milk.oculusvisuals.modules.world;

import milk.oculusvisuals.core.fx.PostFx;
import milk.oculusvisuals.core.fx.ShaderPacks;
import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import net.minecraft.resources.Identifier;

/**
 * Общая основа экранных шейдеров мира (SSAO, отражения, лучи, каустика, динамический свет): своя цепочка
 * пост-эффекта, глубина мира и таблица {@link milk.oculusvisuals.core.fx.WorldParams}. Пока включён шейдерпак Iris,
 * эффект молчит — у шейдерпака свои освещение и отражения. Если цепочка не загрузилась, PostFx выключает её до
 * следующего входа в мир (и пишет причину в лог).
 */
public abstract class WorldShaderModule extends Module implements PostFx.Effect {
    protected static final String[] QUALITY = {"Низкое", "Среднее", "Высокое"};

    private final Identifier chain;
    private final int order;

    protected WorldShaderModule(String id, String title, String description, String chain, int order) {
        super(id, title, description, ModuleCategory.WORLD);
        this.chain = PostFx.id(chain);
        this.order = order;
        PostFx.register(this);
    }

    /** Выбор качества (низкое / среднее / высокое) — число отсчётов или шагов марша. */
    protected static SelectSetting quality(String description) {
        return new SelectSetting("Качество", description, "Среднее", QUALITY);
    }

    /** Число по качеству: low / mid / high. */
    protected static int byQuality(SelectSetting q, int low, int mid, int high) {
        return switch (q.index()) {
            case 0 -> low;
            case 2 -> high;
            default -> mid;
        };
    }

    /** Нужен ли эффект прямо сейчас (кроме включённости): например, есть ли источники света. */
    protected boolean wanted() { return true; }

    @Override public boolean postActive() { return postEnabled() && wanted(); }
    @Override public boolean postEnabled() { return isEnabled() && inGame() && !ShaderPacks.active(); }
    @Override public Identifier postChain() { return chain; }
    @Override public int postOrder() { return order; }
    @Override public boolean postNeedsDepth() { return true; }
    @Override public boolean postNeedsWorld() { return true; }

    protected static void putRgb(float[] out, int index, int argb) {
        out[index] = ColorUtil.red(argb) / 255f;
        out[index + 1] = ColorUtil.green(argb) / 255f;
        out[index + 2] = ColorUtil.blue(argb) / 255f;
    }
}
