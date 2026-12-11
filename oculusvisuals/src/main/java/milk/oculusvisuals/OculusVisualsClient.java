package milk.oculusvisuals;

import com.mojang.blaze3d.platform.InputConstants;
import milk.oculusvisuals.core.config.ConfigManager;
import milk.oculusvisuals.core.hud.HudManager;
import milk.oculusvisuals.core.module.ModuleRegistry;
import milk.oculusvisuals.core.particle.ParticleSystem;
import milk.oculusvisuals.core.render.Projection;
import milk.oculusvisuals.core.setting.KeybindSetting;
import milk.oculusvisuals.core.util.Targets;
import milk.oculusvisuals.menu.OculusMenuScreen;
import milk.oculusvisuals.modules.client.*;
import milk.oculusvisuals.modules.hit.*;
import milk.oculusvisuals.modules.hud.*;
import milk.oculusvisuals.modules.other.*;
import milk.oculusvisuals.modules.particle.*;
import milk.oculusvisuals.modules.self.*;
import milk.oculusvisuals.modules.visual.*;
import milk.oculusvisuals.modules.world.*;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionResult;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Set;

public final class OculusVisualsClient implements ClientModInitializer {
    public static final KeyMapping.Category KEY_CATEGORY = new KeyMapping.Category(OculusVisuals.id("oculusvisuals"));
    public static KeyMapping menuKey;
    private static final Set<Integer> DOWN = new HashSet<>();

    @Override
    public void onInitializeClient() {
        registerModules();
        ConfigManager.init(FabricLoader.getInstance().getConfigDir());

        menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.oculusvisuals.menu", GLFW.GLFW_KEY_RIGHT_SHIFT, KEY_CATEGORY));

        HudElementRegistry.addLast(OculusVisuals.id("hud"), HudManager::render);
        milk.oculusvisuals.core.hud.HudReplacements.register();
        // косметика на модели игрока (крылья, хвосты, плащ, шапка, предметы за спиной)
        net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof net.minecraft.client.renderer.entity.player.AvatarRenderer<?> avatar) {
                helper.register(new milk.oculusvisuals.core.render.CosmeticsLayer(avatar));
            }
        });
        net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRenderEvents.ALLOW_CAPE_RENDER.register(
                state -> !ModuleRegistry.get(CapeModule.class).replacesVanilla(state));
        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            if (ctx.consumers() == null) return;
            ModuleRegistry.renderWorld(ctx);
            ParticleSystem.render(ctx);
        });
        WorldRenderEvents.END_MAIN.register(ctx -> {
            var mc = Minecraft.getInstance();
            var cam = mc.gameRenderer.getMainCamera();
            float fov = ((milk.oculusvisuals.mixin.GameRendererAccessor) mc.gameRenderer).oculusvisuals$getFov(cam, Projection.partial(), true);
            Projection.capture(cam.position(), new org.joml.Matrix4f().rotation(cam.rotation().conjugate(new org.joml.Quaternionf())), mc.gameRenderer.getProjectionMatrix(fov));
        });
        ClientTickEvents.END_CLIENT_TICK.register(OculusVisualsClient::tick);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() && player == Minecraft.getInstance().player) {
                Targets.onAttack(entity);
                if (milk.oculusvisuals.core.util.Crits.isCrit(player)) milk.oculusvisuals.core.util.Crits.mark(entity);
                ModuleRegistry.attack(entity);
            }
            return InteractionResult.PASS;
        });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            milk.oculusvisuals.core.util.ServerStats.reset();
            milk.oculusvisuals.core.fx.PostFx.resetBroken();
            ModuleRegistry.joinWorld();
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Targets.reset();
            ParticleSystem.clear();
            ModuleRegistry.disconnect();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            ConfigManager.save();
            ModuleRegistry.get(DiscordModule.class).shutdown();
        });
        OculusVisuals.LOGGER.info("OculusVisuals {} загружен: {} модулей", OculusVisuals.version(), ModuleRegistry.all().size());
    }

    public static void registerModules() {
        ModuleRegistry.clear();
        // HUD
        ModuleRegistry.register(new IslandModule());
        ModuleRegistry.register(new WatermarkModule());
        ModuleRegistry.register(new ArmorModule());
        ModuleRegistry.register(new BossBarsModule());
        ModuleRegistry.register(new ConsumableModule());
        ModuleRegistry.register(new CoolDownsModule());
        ModuleRegistry.register(new CrossHairModule());
        ModuleRegistry.register(new HotBarModule());
        ModuleRegistry.register(new HotKeysModule());
        ModuleRegistry.register(new IconsModule());
        ModuleRegistry.register(new InventoryModule());
        ModuleRegistry.register(new ItemOverlayModule());
        ModuleRegistry.register(new ModulesListModule());
        ModuleRegistry.register(new NoFireModule());
        ModuleRegistry.register(new NotificationsModule());
        ModuleRegistry.register(new PlayerInfoModule());
        ModuleRegistry.register(new PotionsModule());
        ModuleRegistry.register(new ScoreBoardModule());
        ModuleRegistry.register(new TabListModule());
        ModuleRegistry.register(new TargetHudModule());
        ModuleRegistry.register(new TotemPopModule());
        // Визуалы
        ModuleRegistry.register(new BlockHighlightModule());
        ModuleRegistry.register(new ChinaHatModule());
        ModuleRegistry.register(new FriendsRenderModule());
        ModuleRegistry.register(new HandsGlowModule());
        ModuleRegistry.register(new HitboxesModule());
        ModuleRegistry.register(new JumpCirclesModule());
        ModuleRegistry.register(new DamageNumbersModule());
        ModuleRegistry.register(new CritEffectModule());
        ModuleRegistry.register(new TrajectoryModule());
        ModuleRegistry.register(new TargetRenderModule());
        ModuleRegistry.register(new TrailsModule());
        // Попадания, урон и смерть
        ModuleRegistry.register(new ComboKanjiModule());
        ModuleRegistry.register(new CritLightningModule());
        ModuleRegistry.register(new DamageInkModule());
        ModuleRegistry.register(new DamageVignetteModule());
        ModuleRegistry.register(new LowHealthModule());
        ModuleRegistry.register(new DeathAnimationModule());
        ModuleRegistry.register(new DeathScreenModule());
        ModuleRegistry.register(new HitShockwaveModule());
        ModuleRegistry.register(new KirisuteModule());
        ModuleRegistry.register(new TotemPopFxModule());
        // Визуалы персонажа (modules/self)
        ModuleRegistry.register(new WingsModule());
        ModuleRegistry.register(new KitsuneTailsModule());
        ModuleRegistry.register(new CapeModule());
        ModuleRegistry.register(new BackItemModule());
        ModuleRegistry.register(new PlayerHatModule());
        ModuleRegistry.register(new AfterimageModule());
        ModuleRegistry.register(new InvokerSpheresModule());
        ModuleRegistry.register(new ElytraEffectsModule());
        ModuleRegistry.register(new SwingAnimationModule());
        ModuleRegistry.register(new ZoomModule());
        // Частицы
        ModuleRegistry.register(new AmbientParticlesModule());
        ModuleRegistry.register(new HitBubblesModule());
        ModuleRegistry.register(new HitParticlesModule());
        ModuleRegistry.register(new ImpactFxModule());
        ModuleRegistry.register(new TotemParticlesModule());
        // Мир
        ModuleRegistry.register(new BrightModule());
        ModuleRegistry.register(new FogModule());
        ModuleRegistry.register(new ItemPhysicsModule());
        ModuleRegistry.register(new GpsModule());
        ModuleRegistry.register(new LightModule());
        ModuleRegistry.register(new TimeModule());
        ModuleRegistry.register(new WeatherModule());
        ModuleRegistry.register(new SnowModule());
        ModuleRegistry.register(new RainModule());
        ModuleRegistry.register(new FlowerModule());
        ModuleRegistry.register(new SparklesModule());
        ModuleRegistry.register(new LanternsModule());
        ModuleRegistry.register(new CubesModule());
        ModuleRegistry.register(new FootprintsModule());
        ModuleRegistry.register(new BreadcrumbsModule());
        ModuleRegistry.register(new WaterSplashModule());
        ModuleRegistry.register(new JoinWaveModule());
        ModuleRegistry.register(new ChunkAnimatorModule());
        ModuleRegistry.register(new NightSkyModule());
        ModuleRegistry.register(new WorldColorModule());
        ModuleRegistry.register(new SeasonGradeModule());
        ModuleRegistry.register(new BloomModule());
        ModuleRegistry.register(new MotionBlurModule());
        // Прочее
        ModuleRegistry.register(new AspectRatioModule());
        ModuleRegistry.register(new EndCrystalModule());
        ModuleRegistry.register(new HandTweaksModule());
        ModuleRegistry.register(new HitSoundsModule());
        ModuleRegistry.register(new KillEffectModule());
        ModuleRegistry.register(new NameProtectModule());
        ModuleRegistry.register(new TrinketModule());
        ModuleRegistry.register(new MusicModule());
        // Клиент
        ModuleRegistry.register(new FakePlayerModule());
        ModuleRegistry.register(new KeyBindModule());
        ModuleRegistry.register(new LanguageModule());
        ModuleRegistry.register(new ThemeModule());
        ModuleRegistry.register(new DiscordModule());
    }

    private static void tick(Minecraft mc) {
        ConfigManager.tick();
        milk.oculusvisuals.music.MusicPlayer.tickIfStarted();
        if (mc.level != null) {
            Targets.tick();
            ParticleSystem.tick();
            ModuleRegistry.tick();
        }
        handleKeys(mc);
    }

    private static void handleKeys(Minecraft mc) {
        if (mc.screen == null) {
            KeyBindModule keys = ModuleRegistry.get(KeyBindModule.class);
            while (menuKey.consumeClick()) mc.setScreen(new OculusMenuScreen());
            long window = mc.getWindow().handle();
            Set<Integer> interesting = new HashSet<>();
            for (var m : ModuleRegistry.all()) if (m.bind.isBound()) interesting.add(m.bind.get());
            interesting.addAll(keys.extraKeys());
            for (int key : interesting) {
                boolean down = key <= -100
                        ? GLFW.glfwGetMouseButton(window, -100 - key) == GLFW.GLFW_PRESS
                        : InputConstants.isKeyDown(mc.getWindow(), key);
                if (down && !DOWN.contains(key)) {
                    DOWN.add(key);
                    if (!keys.handle(key)) ModuleRegistry.key(key);
                } else if (!down) DOWN.remove(key);
            }
            DOWN.removeIf(k -> !interesting.contains(k));
        } else {
            DOWN.clear();
            // гасим накопившиеся нажатия клавиши меню, пока открыт экран
            while (menuKey.consumeClick()) { /* no-op */ }
        }
    }

    public static boolean isKeyDown(int key) {
        if (key == KeybindSetting.NONE) return false;
        Minecraft mc = Minecraft.getInstance();
        if (key <= -100) return GLFW.glfwGetMouseButton(mc.getWindow().handle(), -100 - key) == GLFW.GLFW_PRESS;
        return InputConstants.isKeyDown(mc.getWindow(), key);
    }
}
