package dev.wraith.module.impl.render;

import dev.wraith.WraithClient;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.WorldBoxes;
import dev.wraith.setting.BlockListSetting;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ColorSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.util.ChunkScan;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Set;

/**
 * Points you to the closest block of your choice (a spawner by default) in the chunks you have
 * loaded: a line from your crosshair to it, an outline through walls, and a HUD readout with
 * its distance, compass direction, how far above or below it is, and an arrow that turns with
 * your view. While Freelook flies it measures from the camera, and Freelook's X-ray shows it.
 * Only reads what the server sent you: nothing is sent.
 */
public final class BlockTracker extends Module {
    public final BlockListSetting blocks = add(new BlockListSetting("Blocks", "What to track: the closest one of these gets the line, distance and direction", "minecraft:spawner"));
    public final ColorSetting color = add(new ColorSetting("Colour", "Colour of the line, outline and arrow", 0xFF7AF0FF));
    public final BooleanSetting tracer = add(new BooleanSetting("Tracer", "A line from your crosshair to it", true));
    public final BooleanSetting box = add(new BooleanSetting("Outline", "Outline it through walls", true));
    public final BooleanSetting notify = add(new BooleanSetting("Notify", "A notification when a new closest one is found", false));

    public final NumberSetting margin = nitro(new NumberSetting("Switch margin",
            "Only move to another one when it's this much closer than the one you're following (no flicking between two that are about as close)", 3, 0, 16, 0.5).suffix(" blocks"));
    public final NumberSetting extra = nitro(new NumberSetting("Also outline", "Outline this many of the next closest too (the line still goes to the closest)", 2, 0, 8, 1));
    public final NumberSetting fill = nitro(new NumberSetting("Fill", "A see-through fill in the outlines (0 = outlines only)", 18, 0, 60, 2).suffix("%"));

    private static final java.util.List<BlockPos> next = new java.util.ArrayList<>();

    /** One chunk's matches (packed positions). */
    private record Found(long[] pos, int n) {}

    private static final String[] DIRS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
    private static volatile BlockPos target;
    private static volatile String targetName;

    private final ChunkScan<Found> scan = new ChunkScan<>(this::scanChunk);
    private int signature;

    public BlockTracker() {
        super("Block Tracker", "A line, distance and direction to the closest block you pick", Category.RENDER);
        icon(Icon.TARGET);
    }

    @Override
    protected void onDisable() {
        scan.clear();
        target = null;
    }

    @Override
    public void onWorldChange() {
        scan.clear();
        target = null;
    }

    private boolean wanted(Object s) { return s instanceof BlockState bs && blocks.blocks().contains(bs.getBlock()); }

    private Found scanChunk(WorldChunk chunk) {
        Set<Block> want = blocks.blocks();
        if (want.isEmpty()) return null;
        ChunkSection[] sections = chunk.getSectionArray();
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        long[] pos = null;
        int n = 0;
        for (int i = 0; i < sections.length; i++) {
            ChunkSection sec = sections[i];
            if (sec == null || sec.isEmpty() || !sec.hasAny(this::wanted)) continue;
            int baseY = chunk.sectionIndexToCoord(i) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (!want.contains(sec.getBlockState(x, y, z).getBlock())) continue;
                        if (pos == null) pos = new long[8];
                        else if (n == pos.length) pos = java.util.Arrays.copyOf(pos, n * 2);
                        pos[n++] = BlockPos.asLong(bx + x, baseY + y, bz + z);
                    }
                }
            }
        }
        return n == 0 ? null : new Found(pos, n);
    }

    /** Where you're looking from: the Freelook camera while it flies, otherwise your eyes. */
    private static Vec3d eye() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Camera cam = mc.gameRenderer == null ? null : mc.gameRenderer.getCamera();
        if (cam != null && cam.isReady()) return cam.getPos();
        return mc.player == null ? Vec3d.ZERO : mc.player.getEyePos();
    }

    @Override
    protected void onTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.world == null) return;
        int sig = blocks.get().hashCode();
        if (sig != signature) {
            signature = sig;
            scan.clear();
            target = null;
        }
        // your whole render distance, looked through constantly: changed chunks at once (the server's
        // block updates), everything again every 5 seconds
        int radius = Math.max((Integer) mc.options.getViewDistance().getValue(), mc.options.getClampedViewDistance()) + 1;
        scan.tick(radius, 3_000_000L, 100);
        // the closest one to where you're looking from
        Vec3d e = eye();
        double best = Double.MAX_VALUE;
        long bestPos = 0;
        boolean any = false;
        Set<Block> want = blocks.blocks();
        int k = extra.getInt();
        java.util.PriorityQueue<long[]> near = new java.util.PriorityQueue<>((a, b) -> Long.compare(b[1], a[1])); // the k+1 nearest, farthest on top
        for (Found f : scan.results().values()) {
            for (int i = 0; i < f.n(); i++) {
                long l = f.pos()[i];
                double dx = BlockPos.unpackLongX(l) + 0.5 - e.x, dy = BlockPos.unpackLongY(l) + 0.5 - e.y, dz = BlockPos.unpackLongZ(l) + 0.5 - e.z;
                double d = dx * dx + dy * dy + dz * dz;
                if (d >= best) continue;
                // still that block right now? (broken since its chunk was looked at: skip it and look again)
                BlockPos at = BlockPos.fromLong(l);
                if (!want.contains(mc.world.getBlockState(at).getBlock())) {
                    ChunkScan.markDirty(at.getX() >> 4, at.getZ() >> 4);
                    continue;
                }
                best = d;
                bestPos = l;
                any = true;
            }
        }
        if (k > 0) {
            for (Found f : scan.results().values()) for (int i = 0; i < f.n(); i++) {
                long l = f.pos()[i];
                double dx = BlockPos.unpackLongX(l) + 0.5 - e.x, dy = BlockPos.unpackLongY(l) + 0.5 - e.y, dz = BlockPos.unpackLongZ(l) + 0.5 - e.z;
                near.add(new long[] {l, (long) ((dx * dx + dy * dy + dz * dz) * 16)});
                if (near.size() > k + 1) near.poll();
            }
        }
        java.util.List<BlockPos> others = new java.util.ArrayList<>();
        for (long[] n : near) if (n[0] != bestPos && want.contains(mc.world.getBlockState(BlockPos.fromLong(n[0])).getBlock())) others.add(BlockPos.fromLong(n[0]));
        synchronized (next) {
            next.clear();
            next.addAll(others);
        }
        BlockPos was = target;
        if (!any) {
            target = null;
            return;
        }
        BlockPos now = BlockPos.fromLong(bestPos);
        if (was != null && !was.equals(now) && want.contains(mc.world.getBlockState(was).getBlock())) {
            // keep following the one you had unless the new one is clearly closer
            double dWas = Math.sqrt(was.getSquaredDistance(e.x, e.y, e.z)), dNow = Math.sqrt(best);
            if (dWas - dNow < margin.get()) now = was;
        }
        target = now;
        targetName = mc.world.getBlockState(now).getBlock().getName().getString();
        if (notify.get() && !now.equals(was)) {
            WraithClient.get().notifications().info("Block Tracker", targetName + " at " + now.getX() + ", " + now.getY() + ", " + now.getZ());
        }
    }

    public void collectBoxes(Camera cam) {
        BlockPos t = target;
        if (!isEnabled() || t == null) return;
        int c = color.get();
        float f = fill.getFloat() / 100f;
        if (box.get()) {
            WorldBoxes.add(t.getX(), t.getY(), t.getZ(), t.getX() + 1, t.getY() + 1, t.getZ() + 1, c, f);
            synchronized (next) {
                int dim = dev.wraith.util.ColorUtil.withAlpha(c, 0.45f * ((c >>> 24) / 255f));
                for (BlockPos b : next) WorldBoxes.add(b.getX(), b.getY(), b.getZ(), b.getX() + 1, b.getY() + 1, b.getZ() + 1, dim, f * 0.6f);
            }
        }
        if (tracer.get() && cam != null) {
            Vec3d start = cam.getPos().add(Vec3d.fromPolar(cam.getPitch(), cam.getYaw()).multiply(0.6));
            WorldBoxes.line(start.x, start.y, start.z, t.getX() + 0.5, t.getY() + 0.5, t.getZ() + 0.5, c);
        }
    }

    // ------------------------------------------------------------------ for the HUD readout

    /** Something is being tracked right now. */
    public static boolean hasTarget() { return target != null; }

    /** "Spawner  42 m  NE  12 below" (null when nothing is tracked). */
    public static String readout() {
        BlockPos t = target;
        if (t == null) return null;
        Vec3d e = eye();
        double dx = t.getX() + 0.5 - e.x, dy = t.getY() + 0.5 - e.y, dz = t.getZ() + 0.5 - e.z;
        int dist = (int) Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz));
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)); // vanilla yaw: 0 = south
        String compass = DIRS[Math.round((((yaw % 360f) + 360f) % 360f) / 45f) % 8];
        int up = (int) Math.round(dy);
        String vertical = Math.abs(up) <= 1 ? "level" : Math.abs(up) + (up > 0 ? " above" : " below");
        return targetName + "  " + dist + " m  " + compass + "  " + vertical;
    }

    /** Which way the arrow points, in degrees clockwise from straight ahead (0 = in front of you). */
    public static float arrowAngle() {
        BlockPos t = target;
        if (t == null) return 0f;
        Vec3d e = eye();
        double dx = t.getX() + 0.5 - e.x, dz = t.getZ() + 0.5 - e.z;
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        MinecraftClient mc = MinecraftClient.getInstance();
        Camera cam = mc.gameRenderer == null ? null : mc.gameRenderer.getCamera();
        float view = cam != null && cam.isReady() ? cam.getYaw() : mc.player == null ? 0f : mc.player.getYaw();
        return MathHelper.wrapDegrees(yaw - view);
    }

    public int arrowColor() { return color.get(); }

    @Override
    public String getSuffix() { return targetName == null || target == null ? null : targetName; }
}
