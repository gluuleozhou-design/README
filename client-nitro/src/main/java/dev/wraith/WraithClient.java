package dev.wraith;

import dev.wraith.combat.AnchorController;
import dev.wraith.combat.Rotator;
import dev.wraith.config.ClientSettings;
import dev.wraith.config.ConfigManager;
import dev.wraith.font.FontManager;
import dev.wraith.gui.HudEditorScreen;
import dev.wraith.gui.WraithScreen;
import dev.wraith.hud.HudManager;
import dev.wraith.keybind.KeybindManager;
import dev.wraith.module.ModuleManager;
import dev.wraith.module.impl.client.HudModule;
import dev.wraith.notification.NotificationManager;
import dev.wraith.setting.Setting;
import dev.wraith.theme.ThemeManager;
import dev.wraith.util.DeltaClock;
import dev.wraith.util.Log;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;

/** Entry point. Owns every Wraith system and wires them into Fabric's events. */
public final class WraithClient implements ClientModInitializer {
    private static WraithClient instance;

    private ClientSettings settings;
    private ThemeManager themes;
    private HudManager hud;
    private ModuleManager modules;
    private NotificationManager notifications;
    private KeybindManager keybinds;
    private ConfigManager config;
    private boolean greeted;
    private final DeltaClock frameClock = new DeltaClock();

    public static WraithClient get() { return instance; }

    /** Client settings, or null very early during startup (callers fall back to defaults). */
    public static ClientSettings settingsOrNull() { return instance == null ? null : instance.settings; }

    /**
     * Runtime-injection entrypoint. Called on the Minecraft client thread by
     * {@code dev.wraith.agent.InjectedEntry} once the Wraith injector has attached to a running game
     * and made this jar visible to the game's classloader. Funnels into the same
     * {@link #onInitializeClient()} path the Fabric entrypoint uses, so Wraith comes up identically
     * however it was loaded. Idempotent: a no-op if Wraith is already running.
     *
     * @return {@code true} if Wraith is initialised and live after the call
     */
    public static synchronized boolean bootstrapFromAgent() {
        if (instance != null) {
            Log.info("Wraith already running; runtime injection is a no-op");
            return true;
        }
        try {
            new WraithClient().onInitializeClient();
        } catch (Throwable t) {
            Log.error("Runtime bootstrap failed; Wraith will stay inactive", t);
        }
        return instance != null;
    }

    @Override
    public void onInitializeClient() {
        long start = System.nanoTime();
        instance = this;
        try {
            settings = new ClientSettings();
            Log.info("Client settings initialized");
            themes = new ThemeManager();
            themes.bind(settings);
            hud = new HudManager();
            modules = new ModuleManager(hud);
            notifications = new NotificationManager();
            keybinds = new KeybindManager(this);
            config = new ConfigManager(this);
            Setting.setChangeHook(config::markDirty);
            config.loadStartup();
            dev.wraith.model.Models.refresh(); // the launcher may have picked a model
        } catch (Throwable t) {
            Log.error("Initialization failed; Wraith will stay inactive", t);
            instance = null;
            return;
        }

        ClientTickEvents.START_CLIENT_TICK.register(this::onPreTick);
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        HudRenderCallback.EVENT.register(this::onHudRender);
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.START.register(this::onWorldFrame); // frames without the frame hook
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            modules.get(dev.wraith.module.impl.render.Fullbright.class).restore(); // never save boosted gamma
            dev.wraith.module.impl.render.Freelook.abortCapture();
            modules.get(dev.wraith.module.impl.render.BaseFinder.class).saveNow();
            config.saveIfDirty();
        });
        // Lunar Client opens its own mod menu with Right Shift: Wraith's menu moves to Right Ctrl there
        var gui = modules.get(dev.wraith.module.impl.client.ClickGuiModule.class);
        boolean lunarKeyMoved = false;
        if (dev.wraith.util.Compat.lunar() && gui.keybind.get().matchesKey(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_SHIFT)) {
            gui.keybind.set(dev.wraith.keybind.Keybind.key(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT_CONTROL));
            lunarKeyMoved = true;
        }
        Log.info("Running on {}", dev.wraith.util.Compat.launcher());
        boolean movedKey = lunarKeyMoved;
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (!greeted) {
                greeted = true;
                String key = gui.keybind.get().displayName();
                if (movedKey) notifications.info("Wraith on Lunar Client", "Lunar uses Right Shift for its own menu, so Wraith's menu is on " + key);
                else notifications.info("Wraith is ready", "Press " + key + " to open the menu");
                // a little later: which of Wraith's hooks run on this launcher (wraith/compat.txt)
                java.util.concurrent.CompletableFuture.delayedExecutor(30, java.util.concurrent.TimeUnit.SECONDS)
                        .execute(() -> client.execute(dev.wraith.util.Compat::report));
            }
        });
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.LAST.register(dev.wraith.render.WorldBoxes::render);
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, hit) ->
                modules.get(dev.wraith.module.impl.render.BlockHighlight.class).allowVanillaOutline());
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public Identifier getFabricId() { return Identifier.of("wraith", "fonts"); }

            @Override
            public void reload(ResourceManager manager) { FontManager.reload(); }
        });

        dev.wraith.hook.Hooks.install();
        // the render agent (-javaagent) says so at launch; without it Freelook and ESP Outline stand down
        dev.wraith.util.Compat.renderPipeline = Boolean.getBoolean("wraith.agent");
        if (!dev.wraith.util.Compat.renderPipeline) dev.wraith.util.Health.problem("Render agent", "not loaded (no -javaagent): Freelook and the ESP Outline style are off, everything else works"); // input, packets, attacks and reach, the mixin-free way
        Log.info("Wraith initialized in {} ms", (System.nanoTime() - start) / 1_000_000);
    }

    private Object lastWorld, lastPlayer;

    private void onPreTick(MinecraftClient client) {
        try {
            dev.wraith.hook.ParityHooks.watchKeys(client); // a binding moved: re-read this tick (was KeyBindingMixin)
            dev.wraith.combat.Keys.tick(); // your keybinds: re-read whenever one changes
            dev.wraith.hook.ParityHooks.chunkRadius(client); // room for remembered chunks (was ClientChunkManagerMixin)
            dev.wraith.combat.Input.tickStart(); // clicks a frame has shown come up before vanilla reads the keys
            dev.wraith.combat.KeyPlans.tick(); // the anchor / totem key sequences: told when they change
            dev.wraith.module.impl.render.Freelook.chunkMemoryTick(); // Remember chunks: room for them
            if (client.world != lastWorld || client.player != lastPlayer) {
                // New world, a proxy server switch, or a respawn (duel rounds often respawn you
                // without a world change): every cached entity, block and half-done macro is stale.
                lastWorld = client.world;
                lastPlayer = client.player;
                AnchorController.cancel();
                dev.wraith.combat.Rotator.stop();
                dev.wraith.combat.Tracker.reset();
                dev.wraith.combat.ClickRouter.reset();
                dev.wraith.combat.Keys.releaseAll();
                dev.wraith.combat.Input.liftAll();
                dev.wraith.combat.Duel.reset();
                dev.wraith.model.Sense.reset();
                dev.wraith.combat.Rules.reset();
                dev.wraith.combat.Combat.resetSprintState();
                modules.worldChanged();
            }
            // Everything that sends packets runs here, at the start of the tick, in the same place
            // vanilla handles your mouse and keyboard input: before the movement packet.
            dev.wraith.combat.Input.tickDrain();
            dev.wraith.combat.Input.screenGuard();
            dev.wraith.combat.Totems.tick();
            dev.wraith.combat.Duel.tick();
            dev.wraith.model.Sense.tick(); // the models' read of the fight, before any module decides
            dev.wraith.combat.Rules.tick();
            dev.wraith.combat.Mace.trackFall();
            dev.wraith.combat.Combat.tickSprintReset();
            dev.wraith.combat.InventoryGate.tick();
            dev.wraith.combat.InvUtil.startTick();
            dev.wraith.combat.InvUtil.applyPending();
            dev.wraith.module.impl.combat.HoverTotem.tickPopSwitch();
            // Work out what the crosshair is on exactly as vanilla will a moment later in this tick
            // (same call, same inputs: nothing moves in between). The frame-time crosshair can be a
            // tick of movement out of date, and a click on a stale crosshair can land on the wrong
            // face, or miss and cost vanilla's 10-tick miss cooldown. Purely client-side.
            if (client.world != null && client.player != null && client.gameRenderer != null && client.currentScreen == null) {
                client.gameRenderer.updateCrosshairTarget(1.0f);
            }
            modules.preTick();
            dev.wraith.combat.Move.afterModules();
            AnchorController.tick();
            dev.wraith.combat.Input.screenGuard(); // whatever a module did this tick, nothing stays held in a screen
        } catch (Throwable t) {
            Log.error("Pre-tick failed", t);
        }
    }

    private void onTick(MinecraftClient client) {
        try {
            dev.wraith.hook.ParityHooks.afterPlayerTick(client); // movement packets went out: sprint state, new window (was ClientPlayerEntityMixin)
            modules.tick();
            hud.tick();
            config.tick();
            dev.wraith.hook.ParityHooks.tabMarks(client); // the Wraith mark in the tab list (was PlayerListHudMixin)
        } catch (Throwable t) {
            Log.error("Tick failed", t);
        }
    }

    private long lastFrameAt, lastHookFrameAt, lastWorldFrameAt;

    /** The frame hook proper, at the start of every rendered frame (the mixin, or Reflect's agent). */
    public void onFrame() {
        lastHookFrameAt = System.nanoTime();
        runFrame();
    }

    /**
     * The world starting to draw: once a frame in game. Drives the frame when the frame hook isn't
     * running (Reflect without its agent, or another mod changed that code), right after the camera
     * is placed, so a turn shows on the next frame. (This used to fall to the HUD alone, and only
     * once every 150 ms: aim, clicks and every module's frame step ran ~6 times a second.)
     */
    private void onWorldFrame(net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext context) {
        long now = System.nanoTime();
        if (now - lastHookFrameAt < 100_000_000L) return; // the frame hook is live: it runs earlier in the frame
        if (now - lastFrameAt < 1_000_000L) return;       // a second world pass in the same frame
        lastWorldFrameAt = now;
        dev.wraith.util.Compat.framesFromWorld++;
        runFrame();
    }

    /** One frame's update, from whichever per-frame source is live. */
    private void runFrame() {
        lastFrameAt = System.nanoTime();
        float dt = frameClock.tick();
        keybinds.poll(); // binds the key hook didn't see (another client took the key first)
        try {
            dev.wraith.combat.Input.frame(); // clicks whose moment is over come up
            Rotator.frame(dt);
            AnchorController.frame();
            modules.frame(dt);
            dev.wraith.combat.Tracker.frame(dt);
        } catch (Throwable t) {
            Log.error("Frame update failed", t);
        }
    }

    private void onHudRender(DrawContext ctx, RenderTickCounter counter) {
        MinecraftClient mc = MinecraftClient.getInstance();
        dev.wraith.util.Compat.hudRender++;
        long now = System.nanoTime();
        if (now - lastHookFrameAt > 100_000_000L && now - lastWorldFrameAt > 100_000_000L && now - lastFrameAt > 1_000_000L) {
            // neither the frame hook nor the world is driving frames (no world drawn): every HUD frame instead
            dev.wraith.util.Compat.framesFromHud++;
            runFrame();
        }
        boolean editorOpen = mc.currentScreen instanceof HudEditorScreen;
        boolean hidden = mc.options.hudHidden
                || (mc.getDebugHud().shouldShowDebugHud() && !settings.hudInF3.get());
        if (!editorOpen && !hidden && modules.get(HudModule.class).isEnabled()) {
            hud.render(ctx, false);
        }
        // Wraith screens draw notifications above themselves.
        if (!(mc.currentScreen instanceof WraithScreen)) notifications.render(ctx);
    }

    public ClientSettings settings() { return settings; }

    public ThemeManager themes() { return themes; }

    public HudManager hud() { return hud; }

    public ModuleManager modules() { return modules; }

    public NotificationManager notifications() { return notifications; }

    public KeybindManager keybinds() { return keybinds; }

    public ConfigManager config() { return config; }
}
