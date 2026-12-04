package dev.wraith.module.impl.render;

import dev.wraith.WraithClient;
import dev.wraith.bases.BaseMath;
import dev.wraith.combat.Keys;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BlockListSetting;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SpawnerBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.vehicle.StorageMinecartEntity;
import net.minecraft.registry.Registries;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A free camera, like spectator mode but only on your screen: it flies through walls with your
 * movement keys (jump up, sneak down, sprint faster) and turns with your mouse, while your real
 * player stands still where you left it. Nothing is sent to the server: your player doesn't move
 * or turn, and your clicks are held back while you fly (so nothing gets hit or placed unseen).
 * <p>
 * <b>X-ray</b> (while flying): every block disappears except spawners, the blocks Base Finder
 * looks for (chests, barrels, shulker boxes, ender chests, beacons, storage and valuable blocks,
 * hoppers and redstone, signs, banners, concrete, obsidian, portals) and any you add, all drawn
 * fully lit. Water, lava and mobs go too; players, item frames, armor stands and storage carts
 * stay. Only what the server has sent you can be shown (loaded chunks; servers with anti-xray
 * hide some blocks).
 * <p>
 * The server only sends chunks around your real player, so the camera can't make new ones load.
 * <b>Remember chunks</b> (on all the time, flying or not) keeps every chunk your player has been
 * near, out to your render distance, instead of dropping it when the server lets go, so the
 * camera (and Block ESP, Base Finder, Block Tracker) can see everywhere you've been.
 * <p>
 * <b>Tour finds</b> (while flying, with Base Finder on): left click jumps to Base Finder's next
 * find, nearest first, right click to the one before. Sneak + left click marks it as not a base
 * (hidden from then on); sneak + right click confirms it and saves a screenshot of your view.
 * <p>
 * <b>Captures</b> (Base Finder's "Freelook capture"): when something new is found and you're
 * standing still with nobody around, the camera goes there for a moment (no X-ray, lit up so dark
 * rooms show), a screenshot is taken once it's drawn, and it comes straight back. Any key or click
 * cancels it. Your player doesn't move and nothing is sent.
 */
public final class Freelook extends Module {
    public final NumberSetting speed = add(new NumberSetting("Speed", "How fast the camera flies (hold sprint for 2.5x)", 1.0, 0.1, 5.0, 0.1).suffix(" blocks/tick"));
    public final BooleanSetting xray = add(new BooleanSetting("X-ray", "While flying, hide every block except the ones below", true));
    public final BooleanSetting spawners = add(new BooleanSetting("Spawners", "Mob spawners and trial spawners", true).visibleWhen(xray::get));
    public final BooleanSetting baseBlocks = add(new BooleanSetting("Base blocks", "What Base Finder looks for: storage, shulker boxes, ender chests, beacons, valuable blocks, hoppers and redstone, signs, banners, concrete, obsidian, portals", true).visibleWhen(xray::get));
    public final BooleanSetting ores = add(new BooleanSetting("Ores", "The ores you pick below", false).visibleWhen(xray::get));
    public final BlockListSetting oreList = add(new BlockListSetting("Ore list", "Which ores to show",
            "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:ancient_debris").visibleWhen(() -> xray.get() && ores.get()));
    public final BooleanSetting custom = add(new BooleanSetting("Custom blocks", "Any other blocks you want to see", false).visibleWhen(xray::get));
    public final BlockListSetting customList = add(new BlockListSetting("Blocks", "Type part of a name and click it to add").visibleWhen(() -> xray.get() && custom.get()));
    public final BooleanSetting players = add(new BooleanSetting("Show players", "Keep other players visible in X-ray", true).visibleWhen(xray::get));
    public final BooleanSetting holdClicks = add(new BooleanSetting("Hold clicks", "Your attack and use clicks do nothing while you fly, so you can't hit or place what you can't see", true));
    public final BooleanSetting returnWhenHurt = add(new BooleanSetting("Return when hurt", "Snap back to your player the moment you take damage", true));
    public final BooleanSetting tour = add(new BooleanSetting("Tour finds",
            "With Base Finder on: left click jumps to its next find (nearest first), right click to the one before. Sneak + left click: not a base (hidden from then on). Sneak + right click: confirmed, with a screenshot", true));
    public final BooleanSetting rememberChunks = add(new BooleanSetting("Remember chunks",
            "Works all the time, flying or not: chunks your player has been near stay loaded (as last seen) out to your render distance instead of being dropped when the server lets go, so the camera can fly over everywhere you've been. Set your render distance above the server's view distance to remember more", true));

    // ---- read by the render mixins (chunk meshes are built on other threads)
    private static volatile boolean active, xrayOn, showPlayers;
    private static volatile Set<Block> shown = Collections.emptySet();
    private static boolean inMouse; // game thread: vanilla is turning the camera from mouse movement right now

    private static Freelook instance;

    public final NumberSetting glide = nitro(new NumberSetting("Glide", "Smooth flight: how much the camera carries on after you let go (0 = stops dead, like before)", 0.55, 0, 0.9, 0.05));
    public final NumberSetting returnNear = nitro(new NumberSetting("Return when players near",
            "Snap back to your body when another player comes this close to it (0 = off), so you're never caught looking away", 16, 0, 64, 2).suffix(" blocks"));

    private Vec3d pos = Vec3d.ZERO, prevPos = Vec3d.ZERO, vel = Vec3d.ZERO;
    private float yaw, pitch;
    private boolean started, savedCulling;
    private int signature, lastHurt;
    /** The find the tour is at (its most telling block), or null. */
    private int[] tourAt;

    public Freelook() {
        super("Freelook", "Fly a free camera (only you see it) with an X-ray that shows spawners and bases", Category.RENDER);
        icon(Icon.GHOST);
        inline(speed);
        instance = this;
    }

    // ------------------------------------------------------------------ for the mixins

    /** The free camera is flying. */
    public static boolean active() { return active; }

    /** The picture is drawn from somewhere other than your player: flying, or a capture. */
    public static boolean cameraActive() { return active || capture != null; }

    /** X-ray: this block isn't drawn (called while chunk meshes are built). */
    public static boolean hides(BlockState s) { return xrayOn && !shown.contains(s.getBlock()); }

    /** X-ray is on: water and lava aren't drawn, blocks are fully lit and drawn on every side. */
    public static boolean xrayOn() { return xrayOn; }

    /** X-ray hides this entity (mobs, items...). You, base entities and (if wanted) players stay. */
    public static boolean hidesEntity(Entity e) {
        if (!xrayOn || e == MinecraftClient.getInstance().player) return false;
        if (e instanceof PlayerEntity) return !showPlayers;
        return !(e instanceof ItemFrameEntity || e instanceof ArmorStandEntity || e instanceof StorageMinecartEntity);
    }

    /** Your attack/use clicks are held back while flying. */
    public static boolean holdsClicks() { return active && instance != null && instance.holdClicks.get(); }

    public static void setInMouse(boolean b) { inMouse = b; }

    // ------------------------------------------------------------------ remember chunks

    /** Chunks the server lets go of stay on your side. */
    public static boolean remembersChunks() { return instance != null && instance.rememberChunks.get(); }

    /** Room vanilla needs for remembered chunks: your render distance (+3 like vanilla), or 0. */
    public static int memoryRadius() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!remembersChunks() || mc.options == null) return 0;
        return (Integer) mc.options.getViewDistance().getValue() + 3;
    }

    private static int lastMemoryRadius = -1;

    /** Every tick: when Remember chunks or your render distance changes, resize vanilla's chunk storage to match. */
    public static void chunkMemoryTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        int r = memoryRadius();
        if (r == lastMemoryRadius) return;
        boolean first = lastMemoryRadius < 0;
        lastMemoryRadius = r;
        if (first || mc.world == null || mc.options == null) return; // a new world sizes it itself
        int server = ((dev.wraith.mixin.GameOptionsAccessor) mc.options).wraith$getServerViewDistance();
        if (server <= 0) server = (Integer) mc.options.getViewDistance().getValue();
        ((net.minecraft.client.world.ClientChunkManager) (Object) mc.world.getChunkManager()).updateLoadDistance(server); // vanilla rebuilds it, keeping the chunks that fit
    }

    /** Mouse movement turns the free camera instead of your player. @return true if it did. */
    public static boolean look(Entity e, double dx, double dy) {
        if (!active || !inMouse || instance == null || e != MinecraftClient.getInstance().player) return false;
        instance.yaw += (float) dx * 0.15f;
        instance.pitch = MathHelper.clamp(instance.pitch + (float) dy * 0.15f, -90f, 90f);
        return true;
    }

    /** Where the camera is drawn from this frame. */
    public static Vec3d cameraPos(float tickDelta) {
        Capture c = capture;
        if (c != null) return new Vec3d(c.x, c.y, c.z);
        Freelook f = instance;
        return f.prevPos.lerp(f.pos, tickDelta);
    }

    public static float cameraYaw() {
        Capture c = capture;
        return c != null ? c.yaw : instance.yaw;
    }

    public static float cameraPitch() {
        Capture c = capture;
        return c != null ? c.pitch : instance.pitch;
    }

    /**
     * Your attack or use key was pressed (no screen open). A capture is cancelled (and the press
     * swallowed: you didn't see what it would hit); while flying, the tour takes it, or it's held
     * back. @return true if vanilla shouldn't act on it.
     */
    public static boolean handleClick(boolean attack) {
        if (capture != null) {
            abortCapture();
            return true;
        }
        Freelook f = instance;
        if (!active || f == null) return false;
        if (f.tour.get() && f.tourClick(attack)) return true;
        return f.holdClicks.get();
    }

    /** Any other key or button pressed during a capture: back to your player. */
    public static void inputDuringCapture() {
        if (capture != null) abortCapture();
    }

    // ------------------------------------------------------------------ tour of Base Finder's finds

    private boolean tourClick(boolean attack) {
        MinecraftClient mc = MinecraftClient.getInstance();
        WraithClient w = WraithClient.get();
        if (w == null || mc.player == null || mc.world == null) return false;
        BaseFinder bf = w.modules().get(BaseFinder.class);
        if (!bf.isEnabled()) return false;
        List<BaseMath.Spot> finds = bf.finds();
        if (Keys.held(mc.options.sneakKey)) {
            BaseMath.Spot at = bf.findAt(tourAt);
            if (at == null) {
                w.notifications().info("Tour", "Jump to a find first (left click), then sneak-click to mark it");
                return true;
            }
            if (attack) {
                bf.dismiss(at);
                w.notifications().info("Not a base", BaseFinder.title(at.verdict) + " at " + at.centerX + " " + at.centerY + " " + at.centerZ + " is hidden from now on");
                int i = finds.indexOf(at);
                finds = bf.finds();
                if (finds.isEmpty()) {
                    tourAt = null;
                    return true;
                }
                goTo(mc, finds, Math.max(0, Math.min(i, finds.size() - 1)));
            } else {
                bf.confirm(at);
                requestShot(bf.confirmShot(at));
                w.notifications().success("Confirmed", BaseFinder.title(at.verdict) + " at " + at.centerX + " " + at.centerY + " " + at.centerZ + " (screenshot saved)");
            }
            return true;
        }
        if (finds.isEmpty()) {
            w.notifications().info("Tour", "Base Finder hasn't found anything to show yet");
            return true;
        }
        BaseMath.Spot at = bf.findAt(tourAt);
        int i = at == null ? -1 : finds.indexOf(at);
        int next = i < 0 ? 0 : Math.floorMod(i + (attack ? 1 : -1), finds.size());
        goTo(mc, finds, next);
        return true;
    }

    private void goTo(MinecraftClient mc, List<BaseMath.Spot> finds, int i) {
        BaseMath.Spot s = finds.get(i);
        double[] v = BaseFinder.vantage(mc.world, s, xrayOn, mc.player.getEyePos());
        pos = prevPos = new Vec3d(v[0], v[1], v[2]);
        yaw = (float) v[3];
        pitch = (float) v[4];
        tourAt = new int[]{s.anchorX, s.anchorY, s.anchorZ};
        double dx = s.centerX - mc.player.getX(), dz = s.centerZ - mc.player.getZ();
        WraithClient.get().notifications().info((i + 1) + "/" + finds.size() + "  " + BaseFinder.title(s),
                Math.round(Math.sqrt(dx * dx + dz * dz)) + " m away · sneak + left click: not a base · sneak + right click: confirm");
    }

    // ------------------------------------------------------------------ captures: a quick look somewhere else, then straight back

    private static final class Capture {
        double x, y, z;
        float yaw, pitch;
        long started;
        int frames;
        Consumer<NativeImage> done;
        boolean savedCulling;
        Object savedGamma;
    }

    private static Capture capture;
    /** A screenshot of the next frame as it is (the tour's confirm). */
    private static Consumer<NativeImage> shotRequest;

    /** A capture is under way. */
    public static boolean capturing() { return capture != null; }

    /**
     * Shows {@code view} ({x, y, z, yaw, pitch}) until it's drawn, then hands {@code done} a
     * screenshot of it (null if cancelled) and comes back. Not while flying or with a screen open.
     */
    public static boolean startCapture(double[] view, Consumer<NativeImage> done) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (active || capture != null || mc.player == null || mc.world == null || mc.currentScreen != null || view == null) return false;
        Capture c = new Capture();
        c.x = view[0];
        c.y = view[1];
        c.z = view[2];
        c.yaw = (float) view[3];
        c.pitch = (float) view[4];
        c.started = System.currentTimeMillis();
        c.done = done;
        c.savedCulling = mc.chunkCullingEnabled;
        mc.chunkCullingEnabled = false; // see into rooms behind rock
        WraithClient w = WraithClient.get();
        if (w != null && !w.modules().get(Fullbright.class).isEnabled()) {
            // lit up for the picture, like Fullbright (a dark room shows nothing)
            var gamma = mc.options.getGamma();
            c.savedGamma = gamma.getValue();
            ((dev.wraith.mixin.SimpleOptionAccessor) (Object) gamma).wraith$setRawValue(16.0);
        }
        capture = c;
        return true;
    }

    /** Cancels a capture (its callback gets null) and puts everything back. */
    public static void abortCapture() {
        Capture c = capture;
        if (c == null) return;
        end(c);
        try {
            c.done.accept(null);
        } catch (Throwable ignored) {
        }
    }

    private static void end(Capture c) {
        MinecraftClient mc = MinecraftClient.getInstance();
        capture = null;
        mc.chunkCullingEnabled = c.savedCulling;
        if (c.savedGamma != null) ((dev.wraith.mixin.SimpleOptionAccessor) (Object) mc.options.getGamma()).wraith$setRawValue(c.savedGamma);
    }

    /** Every tick while one's under way: cancelled if you're hurt, open a screen, start flying, or it takes too long. */
    public static void captureTick() {
        Capture c = capture;
        if (c == null) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null || mc.currentScreen != null || mc.player.hurtTime > 0 || active
                || System.currentTimeMillis() - c.started > 4000) abortCapture();
    }

    /** Asks for a screenshot of the next frame, as you see it. */
    public static void requestShot(Consumer<NativeImage> done) { shotRequest = done; }

    /**
     * After the world is drawn each frame (boxes and labels included, before the hand and HUD): the
     * screenshot, once the capture's view is drawn (its chunks built, the light caught up).
     */
    public static void afterWorld() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Consumer<NativeImage> req = shotRequest;
        if (req != null && capture == null) {
            shotRequest = null;
            req.accept(ScreenshotRecorder.takeScreenshot(mc.getFramebuffer()));
            return;
        }
        Capture c = capture;
        if (c == null) return;
        c.frames++;
        long age = System.currentTimeMillis() - c.started;
        boolean built = mc.worldRenderer != null && mc.worldRenderer.isTerrainRenderComplete();
        if (c.frames < 4 || age < 200 || (!built && age < 1600)) return;
        NativeImage img = ScreenshotRecorder.takeScreenshot(mc.getFramebuffer());
        end(c);
        c.done.accept(img);
    }

    // ------------------------------------------------------------------ lifecycle

    private void start(MinecraftClient mc) {
        abortCapture();
        tourAt = null;
        ClientPlayerEntity p = mc.player;
        pos = prevPos = p.getCameraPosVec(1f);
        vel = Vec3d.ZERO;
        yaw = p.getYaw();
        pitch = p.getPitch();
        lastHurt = p.hurtTime;
        // vanilla skips chunks hidden behind solid rock when you look from inside it (spectator
        // turns that off for the same reason); the X-ray needs to see past it too
        savedCulling = mc.chunkCullingEnabled;
        mc.chunkCullingEnabled = false;
        signature = settingsSignature();
        applyXray(mc);
        started = true;
        active = true;
    }

    private void stop(MinecraftClient mc) {
        if (!started) return;
        started = false;
        active = false;
        tourAt = null;
        mc.chunkCullingEnabled = savedCulling;
        boolean hadXray = xrayOn;
        xrayOn = false;
        if (hadXray && mc.worldRenderer != null) mc.worldRenderer.reload(); // blocks back
    }

    @Override
    protected void onDisable() { stop(MinecraftClient.getInstance()); }

    @Override
    public void onWorldChange() {
        if (started) setEnabled(false); // a new world: back to your player
    }

    private int settingsSignature() {
        BlockTracker bt = dev.wraith.WraithClient.get().modules().get(BlockTracker.class);
        return Objects.hash(xray.get(), spawners.get(), baseBlocks.get(), ores.get(), oreList.get(), custom.get(), customList.get(),
                bt.isEnabled(), bt.blocks.get());
    }

    /** Work out which blocks X-ray keeps and rebuild the chunks with it. */
    private void applyXray(MinecraftClient mc) {
        showPlayers = players.get();
        boolean was = xrayOn;
        if (xray.get()) {
            BlockTracker bt = dev.wraith.WraithClient.get().modules().get(BlockTracker.class);
            Set<Block> tracked = bt.isEnabled() ? bt.blocks.blocks() : Collections.emptySet(); // what you're tracking shows too
            Set<Block> s = new HashSet<>(tracked);
            for (Block b : Registries.BLOCK) {
                if ((spawners.get() && (b instanceof SpawnerBlock || b == Blocks.TRIAL_SPAWNER))
                        || (baseBlocks.get() && BaseFinder.isBaseBlock(b))
                        || (ores.get() && oreList.blocks().contains(b))
                        || (custom.get() && customList.blocks().contains(b))) s.add(b);
            }
            shown = Collections.unmodifiableSet(s);
            xrayOn = true;
        } else {
            xrayOn = false;
        }
        if ((was || xrayOn) && mc.worldRenderer != null) mc.worldRenderer.reload();
    }

    @Override
    protected void onTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return;
        if (!started && !dev.wraith.util.Compat.renderPipeline) {
            // Reflect without its agent: the camera can't be moved, so don't take your clicks and keys either
            dev.wraith.WraithClient.get().notifications().warn("Freelook", "Needs the Wraith render agent in this edition (see REFLECT.md)");
            setEnabled(false, false);
            return;
        }
        if (!started) start(mc);
        showPlayers = players.get();
        int sig = settingsSignature();
        if (sig != signature) {
            signature = sig;
            applyXray(mc);
        }
        if (returnWhenHurt.get() && p.hurtTime > lastHurt && p.hurtTime >= 9) {
            setEnabled(false);
            return;
        }
        lastHurt = p.hurtTime;
        if (returnNear.get() > 0) {
            double r2 = returnNear.get() * returnNear.get();
            for (var o : mc.world.getPlayers()) {
                if (o != p && o.isAlive() && !o.isSpectator() && o.squaredDistanceTo(p) <= r2) {
                    dev.wraith.WraithClient.get().notifications().warn("Freelook", o.getName().getString() + " came close: back to you");
                    setEnabled(false);
                    return;
                }
            }
        }

        // fly: your movement keys (as you've bound them), relative to where the camera looks
        prevPos = pos;
        GameOptions o = mc.options;
        Vec3d forward = Vec3d.fromPolar(0f, yaw);
        Vec3d right = new Vec3d(-forward.z, 0, forward.x);
        Vec3d move = Vec3d.ZERO;
        if (Keys.held(o.forwardKey)) move = move.add(forward);
        if (Keys.held(o.backKey)) move = move.subtract(forward);
        if (Keys.held(o.rightKey)) move = move.add(right);
        if (Keys.held(o.leftKey)) move = move.subtract(right);
        if (Keys.held(o.jumpKey)) move = move.add(0, 1, 0);
        if (Keys.held(o.sneakKey)) move = move.add(0, -1, 0);
        double s = speed.get() * (Keys.held(o.sprintKey) ? 2.5 : 1.0);
        Vec3d want = move.lengthSquared() > 1e-6 ? move.normalize().multiply(s) : Vec3d.ZERO;
        double g = glide.get();
        vel = g <= 0 ? want : vel.multiply(g).add(want.multiply(1 - g)); // eases up to speed and coasts to a stop
        if (vel.lengthSquared() < 1e-5) vel = Vec3d.ZERO;
        pos = pos.add(vel);
    }

    @Override
    public String getSuffix() { return xray.get() ? "X-ray" : null; }
}
