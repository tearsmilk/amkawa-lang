package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.BodyContext;
import milk.oculusvisuals.core.render.BodyCosmetic;
import milk.oculusvisuals.core.render.Mesh;
import milk.oculusvisuals.core.setting.BooleanSetting;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.BodyMotion;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.util.Spring;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import milk.oculusvisuals.core.render.CosmeticTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.Map;

/**
 * Свой плащ без текстур: сетка квадов с процедурным узором. Отклонение назад и вбок — две пружины (от бега,
 * падения, поворота корпуса), по ткани бежит волна от ветра. Изнанка темнее. Ванильный плащ можно скрыть.
 */
public class CapeModule extends Module implements BodyCosmetic {
    private static final int COLS = 8, ROWS = 12;

    private final SelectSetting pattern = add(new SelectSetting("Узор", "", "Градиент",
            "Однотонный", "Градиент", "Полосы", "Клетка", "Звёзды", "Радуга"));
    private final ColorSetting color = add(new ColorSetting("Цвет", "", 0xFFD97757, false));
    private final ColorSetting color2 = add(new ColorSetting("Второй цвет", "Для градиента, полос, клетки, звёзд и каймы", 0xFF2B2622, false));
    private final BooleanSetting trim = add(new BooleanSetting("Кайма", "Полоса вторым цветом по краю", true));
    private final NumberSetting width = add(new NumberSetting("Ширина", "", 0.6, 0.4, 0.9, 0.01));
    private final NumberSetting length = add(new NumberSetting("Длина", "", 1.0, 0.5, 1.4, 0.05));
    private final NumberSetting wind = add(new NumberSetting("Ветер", "Колыхание ткани", 1.0, 0, 3, 0.05));
    private final NumberSetting springiness = add(new NumberSetting("Упругость", "Насколько плащ раскачивается", 1.0, 0, 2, 0.05));
    private final BooleanSetting hideVanilla = add(new BooleanSetting("Скрыть обычный плащ", "Не рисовать плащ из скина / Mojang", true));
    private final Wearers who = new Wearers(true).addTo(this::add);

    private final Map<Integer, CapeState> states = new HashMap<>();
    private final Mesh mesh = new Mesh();
    private final long start = System.nanoTime();

    public CapeModule() {
        super("Cape", "Плащ", "Свой цветной плащ с узором и физикой ткани", ModuleCategory.VISUALS);
        color.setMode(ColorSetting.Mode.THEME);
    }

    @Override public boolean wears(Player p) { return who.wears(p); }
    @Override public void onDisable() { states.clear(); }
    @Override public void onDisconnect() { states.clear(); }

    /** Для события Fabric ALLOW_CAPE_RENDER: прячем ванильный плащ там, где рисуем свой. */
    public boolean replacesVanilla(AvatarRenderState state) {
        if (!isEnabled() || !hideVanilla.on()) return false;
        var level = Minecraft.getInstance().level;
        if (level == null) return false;
        Entity e = level.getEntity(state.id);
        return e instanceof Player p && who.wears(p);
    }

    @Override
    public void submitBody(BodyContext ctx) {
        if (ctx.elytra()) return; // как у ванильного плаща
        if (states.size() > 64) states.clear();
        CapeState st = states.computeIfAbsent(ctx.player().getId(), id -> new CapeState());
        float dt = st.motion.update(ctx.player(), ctx.partial());
        float time = (System.nanoTime() - start) / 1.0e9f;
        boolean flying = ctx.state().isFallFlying || ctx.state().isVisuallySwimming;

        float bodyTilt = (float) Math.toDegrees(ctx.model().body.xRot) * 0.6f; // присел — корпус наклонён, плащ отходит от спины
        float speedF = Math.max(0f, Math.min(8f, st.motion.forward));
        float fall = Math.max(0f, Math.min(20f, -st.motion.vertical));
        float gust = (float) (Math.sin(time * 1.1) * 0.6 + Math.sin(time * 2.7 + 1.3) * 0.4) * 4f * wind.getFloat();
        float target = flying ? 78f : 5f + speedF * 8.5f + fall * 1.8f + gust + bodyTilt;
        target = Math.max(2f, Math.min(95f, target));
        float lateralTarget = Math.max(-28f, Math.min(28f, st.motion.side * 3.5f + st.motion.yawRate * 0.045f));
        float k = 38f, d = Spring.criticalDamping(k) * (1f - 0.35f * springiness.getFloat());
        if (dt == 0f && st.swing.value == 0f) st.swing.snap(target);
        else st.swing.step(target, k, Math.max(0.5f, d), dt);
        st.lateral.step(lateralTarget, k * 0.8f, Math.max(0.5f, d), dt);
        float moving = Math.min(1f, (speedF + fall * 0.5f) / 5f);

        ctx.toBody();
        float zBack = ctx.chestArmor() ? 0.19f : 0.135f;
        float w = width.getFloat(), len = length.getFloat();
        float segLen = len / ROWS;
        // хребет плаща по рядам: каждый следующий ряд отклоняется сильнее (ткань «догоняет»)
        float[] cy = new float[ROWS + 1], cz = new float[ROWS + 1], cx = new float[ROWS + 1];
        cy[0] = 0f; cz[0] = zBack; cx[0] = 0f;
        float swing = Math.max(1f, st.swing.value);
        for (int j = 0; j < ROWS; j++) {
            float t = j / (float) ROWS;
            float a = (float) Math.toRadians(swing * (0.5f + 0.5f * t));
            float lat = (float) Math.toRadians(st.lateral.value) * t;
            cy[j + 1] = cy[j] - segLen * (float) Math.cos(a);
            cz[j + 1] = cz[j] + segLen * (float) Math.sin(a);
            cx[j + 1] = cx[j] + segLen * (float) Math.sin(lat);
        }
        Vector3f[][] outer = new Vector3f[ROWS + 1][COLS + 1], inner = new Vector3f[ROWS + 1][COLS + 1];
        float waveAmp = 0.03f * wind.getFloat() * (0.35f + 0.65f * moving) + 0.01f;
        for (int j = 0; j <= ROWS; j++) {
            float t = j / (float) ROWS;
            float half = w * 0.5f * (1f + 0.12f * t);
            for (int i = 0; i <= COLS; i++) {
                float u = i / (float) COLS * 2f - 1f;
                float wave = (float) Math.sin(time * (2.4f + 2.5f * moving) - t * 7f + u * 2.2f) * waveAmp * t;
                float x = cx[j] + u * half;
                float z = Math.max(zBack, cz[j] + wave + Math.abs(u) * 0.015f * t);
                outer[j][i] = new Vector3f(x, cy[j], z);
                inner[j][i] = new Vector3f(x, cy[j], z - 0.006f);
            }
        }
        int c1 = color.color() | 0xFF000000, c2 = color2.color() | 0xFF000000;
        mesh.reset();
        for (int j = 0; j < ROWS; j++) {
            for (int i = 0; i < COLS; i++) {
                int c = cell(i, j, c1, c2, time);
                // лёгкое затенение складок: чем сильнее волна наклоняет ячейку, тем темнее
                float slope = outer[j + 1][i].z - outer[j][i].z - (outer[j + 1][i + 1].z - outer[j][i + 1].z);
                float shade = 0.9f + Math.max(-0.15f, Math.min(0.1f, slope * 6f));
                int lit = ctx.lit(c, shade);
                mesh.quad(outer[j][i], outer[j][i + 1], outer[j + 1][i + 1], outer[j + 1][i], lit);
                int back = ctx.lit(c, 0.62f);
                mesh.quad(inner[j][i], inner[j + 1][i], inner[j + 1][i + 1], inner[j][i + 1], back);
            }
        }
        mesh.submit(ctx.collector(), ctx.ps(), CosmeticTypes.solid());
    }

    private int cell(int i, int j, int c1, int c2, float time) {
        if (trim.on() && (i == 0 || i == COLS - 1 || j == ROWS - 1)) return pattern.is("Звёзды") ? c1 : c2;
        float t = j / (float) (ROWS - 1);
        return switch (pattern.get()) {
            case "Однотонный" -> c1;
            case "Полосы" -> (i % 2 == 0) ? c1 : ColorUtil.lerp(c1, c2, 0.55f);
            case "Клетка" -> ((i + j) % 2 == 0) ? c1 : ColorUtil.lerp(c1, c2, 0.6f);
            case "Звёзды" -> {
                int h = (i * 73856093) ^ (j * 19349663);
                boolean star = (h & 7) == 0;
                float tw = 0.5f + 0.5f * (float) Math.sin(time * 3f + (h & 255));
                yield star ? ColorUtil.lerp(c2, 0xFFFFFFFF, 0.5f + 0.5f * tw) : c2;
            }
            case "Радуга" -> ColorUtil.hsv(t * 0.8f + time * 0.08f, 0.6f, 1f);
            default -> ColorUtil.lerp(c1, c2, t);
        };
    }

    private static final class CapeState {
        final BodyMotion motion = new BodyMotion();
        final Spring swing = new Spring(), lateral = new Spring();
    }
}
