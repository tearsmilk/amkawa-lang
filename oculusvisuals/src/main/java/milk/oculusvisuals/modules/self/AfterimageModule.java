package milk.oculusvisuals.modules.self;

import milk.oculusvisuals.core.module.Module;
import milk.oculusvisuals.core.module.ModuleCategory;
import milk.oculusvisuals.core.render.Mesh;
import milk.oculusvisuals.core.render.Render3D;
import milk.oculusvisuals.core.setting.ColorSetting;
import milk.oculusvisuals.core.setting.NumberSetting;
import milk.oculusvisuals.core.setting.SelectSetting;
import milk.oculusvisuals.core.util.ColorUtil;
import milk.oculusvisuals.core.render.WorldRenderContext;
import milk.oculusvisuals.core.render.CosmeticTypes;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Послеобразы: при быстром движении за игроком остаются полупрозрачные копии-силуэты (голова, корпус, руки, ноги
 * в позе шага), которые гаснут и меняют цвет. Снимок позы — раз в тик, рисуются простыми боксами.
 */
public class AfterimageModule extends Module {
    private final SelectSetting mode = add(new SelectSetting("Вид", "", "Свечение", "Свечение", "Полупрозрачный"));
    private final ColorSetting first = add(new ColorSetting("Цвет", "Цвет свежей копии", 0xFFD97757));
    private final ColorSetting second = add(new ColorSetting("Цвет угасания", "Цвет старой копии", 0xFF7A8CFF));
    private final NumberSetting copies = add(new NumberSetting("Копий", "Сколько копий тянется следом", 6, 2, 14, 1));
    private final NumberSetting minSpeed = add(new NumberSetting("Мин. скорость", "С какой скорости появляются копии", 7, 0, 30, 0.5, " б/с"));
    private final NumberSetting lifetime = add(new NumberSetting("Время жизни", "", 0.45, 0.1, 1.5, 0.05, " с"));
    private final NumberSetting opacity = add(new NumberSetting("Непрозрачность", "", 0.5, 0.1, 1, 0.05));
    private final NumberSetting interval = add(new NumberSetting("Интервал", "Тиков между копиями", 2, 1, 6, 1));
    private final Wearers who = new Wearers(false).addTo(this::add);

    private final Map<UUID, ArrayDeque<Ghost>> ghosts = new HashMap<>();
    private final Mesh mesh = new Mesh();
    private int tickCounter;

    public AfterimageModule() {
        super("Afterimage", "Послеобразы", "Светящиеся копии тела остаются позади при быстром движении", ModuleCategory.VISUALS);
        first.setMode(ColorSetting.Mode.THEME);
    }

    @Override
    public void onTick() {
        if (mc().level == null) return;
        tickCounter++;
        long now = System.currentTimeMillis();
        long life = Math.round(lifetime.get() * 1000);
        List<UUID> seen = new ArrayList<>();
        for (Player p : mc().level.players()) {
            if (!who.wears(p) || milk.oculusvisuals.core.util.Visibility.bodyHidden(p) || !p.isAlive()) continue;
            seen.add(p.getUUID());
            ArrayDeque<Ghost> q = ghosts.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>());
            double speed = Math.hypot(p.getX() - p.xo, p.getZ() - p.zo) * 20.0;
            if (speed >= minSpeed.get() && tickCounter % interval.getInt() == 0) {
                q.addLast(new Ghost(p.getX(), p.getY(), p.getZ(), p.yBodyRot, p.getYHeadRot(), p.getXRot(),
                        p.walkAnimation.position(), Math.min(1f, p.walkAnimation.speed()), p.isCrouching(), now));
            }
            while (q.size() > copies.getInt()) q.pollFirst();
            q.removeIf(g -> now - g.born > life);
        }
        ghosts.keySet().retainAll(seen);
    }

    @Override
    public void onRenderWorld(WorldRenderContext ctx) {
        if (ghosts.isEmpty()) return;
        long now = System.currentTimeMillis();
        float life = (float) (lifetime.get() * 1000);
        boolean glow = mode.is("Свечение");
        boolean firstPerson = mc().options.getCameraType().isFirstPerson();
        mesh.reset();
        for (Map.Entry<UUID, ArrayDeque<Ghost>> e : ghosts.entrySet()) {
            // свои копии от первого лица оказались бы прямо в камере
            if (firstPerson && mc().player != null && e.getKey().equals(mc().player.getUUID())) continue;
            ArrayDeque<Ghost> q = e.getValue();
            int i = 0, n = q.size();
            for (Iterator<Ghost> it = q.iterator(); it.hasNext(); i++) {
                Ghost g = it.next();
                float age = Math.min(1f, (now - g.born) / life);
                float a = opacity.getFloat() * (float) Math.pow(1f - age, 1.5) * (0.4f + 0.6f * (i + 1) / n);
                if (a <= 0.01f) continue;
                int c = ColorUtil.lerp(first.color(), second.color(), age);
                figure(g, ColorUtil.withAlpha(c, Math.round(255 * a * (glow ? 0.55f : 1f))), glow);
            }
        }
        if (mesh.isEmpty()) return;
        Render3D.begin(ctx);
        mesh.emit(ctx.matrices().last(), ctx.consumers().getBuffer(glow ? CosmeticTypes.glow() : net.minecraft.client.renderer.rendertype.RenderTypes.debugQuads()));
        Render3D.end(ctx);
    }

    /** Силуэт игрока из шести боксов, единицы — пиксели модели (1/16 блока), ноги на y = 0. */
    private void figure(Ghost g, int color, boolean two) {
        Matrix4f base = new Matrix4f().translation((float) g.x, (float) g.y, (float) g.z)
                .rotateY((float) Math.toRadians(-g.bodyYaw)).scale(1f / 16f);
        if (g.crouch) base.translate(0, -2.5f, 0);
        float swing = (float) Math.cos(g.walkPos * 0.6662f) * 1.2f * g.walkSpeed;
        float tilt = g.crouch ? 0.45f : 0f;
        // ноги
        mesh.box(new Matrix4f(base).translate(2, 12, 0).rotateX(-swing), -2, -12, -2, 2, 0, 2, color, two);
        mesh.box(new Matrix4f(base).translate(-2, 12, 0).rotateX(swing), -2, -12, -2, 2, 0, 2, color, two);
        // корпус (при приседании наклонён вперёд)
        Matrix4f body = new Matrix4f(base).translate(0, 12, 0).rotateX(tilt);
        mesh.box(body, -4, 0, -2, 4, 12, 2, color, two);
        // руки и голова крепятся к корпусу
        mesh.box(new Matrix4f(body).translate(6, 10, 0).rotateX(swing), -2, -10, -2, 2, 2, 2, color, two);
        mesh.box(new Matrix4f(body).translate(-6, 10, 0).rotateX(-swing), -2, -10, -2, 2, 2, 2, color, two);
        Matrix4f head = new Matrix4f(body).translate(0, 12, 0).rotateX(-tilt)
                .rotateY((float) Math.toRadians(-(g.headYaw - g.bodyYaw))).rotateX((float) Math.toRadians(g.pitch));
        mesh.box(head, -4, 0, -4, 4, 8, 4, color, two);
    }

    @Override public void onDisable() { ghosts.clear(); }
    @Override public void onDisconnect() { ghosts.clear(); }

    private record Ghost(double x, double y, double z, float bodyYaw, float headYaw, float pitch,
                         float walkPos, float walkSpeed, boolean crouch, long born) {}
}
