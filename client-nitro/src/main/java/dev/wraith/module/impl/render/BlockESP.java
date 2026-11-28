package dev.wraith.module.impl.render;

import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.render.WorldBoxes;
import dev.wraith.setting.BlockListSetting;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ColorSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.util.ChunkScan;
import net.minecraft.block.BarrelBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.EnderChestBlock;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.SpawnerBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Outlines chosen blocks through walls: containers, spawners, beds, respawn anchors, ores and
 * any block you pick, out to 512 blocks around you and as deep (or high) as you like, the whole
 * world height by default. Chunks are looked through a little at a time (see {@link ChunkScan}),
 * changed ones first, so even huge ranges don't stutter. Only shows what the server sends you:
 * nothing is sent. (Servers with anti-xray hide or fake ores in chunks you haven't been near.)
 */
public final class BlockESP extends Module {
    public final NumberSetting range = add(new NumberSetting("Range", "How far around you to look (sideways). Chunks past your render distance aren't loaded, so they can't be shown", 128, 16, 512, 8).suffix(" blocks"));
    public final NumberSetting depth = add(new NumberSetting("Depth", "How far above and below you to show blocks (384 = the whole world height)", 384, 8, 384, 8).suffix(" blocks"));
    public final BooleanSetting containers = add(new BooleanSetting("Containers", "Chests, ender chests, barrels and shulker boxes", true));
    public final ColorSetting containerColor = add(new ColorSetting("Container colour", "Colour for containers", 0xFFFFC46B).visibleWhen(containers::get));
    public final BooleanSetting spawners = add(new BooleanSetting("Spawners", "Mob spawners", true));
    public final ColorSetting spawnerColor = add(new ColorSetting("Spawner colour", "Colour for spawners", 0xFFFF6B8A).visibleWhen(spawners::get));
    public final BooleanSetting anchors = add(new BooleanSetting("Respawn anchors", "Anchors (charged ones glow brighter)", true));
    public final ColorSetting anchorColor = add(new ColorSetting("Anchor colour", "Colour for anchors", 0xFFB48CFF).visibleWhen(anchors::get));
    public final BooleanSetting beds = add(new BooleanSetting("Beds", "Beds", false));
    public final ColorSetting bedColor = add(new ColorSetting("Bed colour", "Colour for beds", 0xFFFF8C8C).visibleWhen(beds::get));
    public final BooleanSetting ores = add(new BooleanSetting("Ores", "Ores you pick below, each in its own ore colour", false));
    public final BlockListSetting oreList = add(new BlockListSetting("Ore list", "Which ores to show",
            "minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:ancient_debris",
            "minecraft:emerald_ore", "minecraft:deepslate_emerald_ore").visibleWhen(ores::get));
    public final ModeSetting oreColours = add(new ModeSetting("Ore colours", "Each ore in its own colour, or one colour for all", "By ore", "By ore", "One colour").visibleWhen(ores::get));
    public final ColorSetting oreColor = add(new ColorSetting("Ore colour", "Colour for every ore", 0xFF7AF0FF).visibleWhen(() -> ores.get() && oreColours.is("One colour")));
    public final BooleanSetting custom = add(new BooleanSetting("Custom blocks", "Any other blocks in the game you want to find", false));
    public final BlockListSetting customList = add(new BlockListSetting("Blocks", "Type part of a name and click it to add").visibleWhen(custom::get));
    public final ColorSetting customColor = add(new ColorSetting("Custom colour", "Colour for your custom blocks", 0xFFB7A7FF).visibleWhen(custom::get));
    public final BooleanSetting tracers = add(new BooleanSetting("Tracers", "Lines from your crosshair to the nearest blocks found", false));
    public final NumberSetting tracerCount = add(new NumberSetting("Tracer count", "How many of the nearest blocks get a line", 12, 1, 100, 1).visibleWhen(tracers::get));
    public final NumberSetting limit = add(new NumberSetting("Limit", "Most blocks to outline at once (nearest first)", 2000, 50, 10000, 50));

    public final NumberSetting fill = nitro(new NumberSetting("Fill", "A see-through fill inside each box (0 = outlines only)", 15, 0, 60, 2).suffix("%"));
    public final BooleanSetting realShapes = nitro(new BooleanSetting("Real shapes",
            "Boxes fit the block's own outline (a chest, a bed, an anchor) instead of a full cube; a double chest reads as one", true));
    public final NumberSetting rescan = nitro(new NumberSetting("Rescan every", "How often everything in range is scanned again for new blocks (broken ones vanish at once either way)", 15, 3, 60, 1).suffix(" s"));

    /** One chunk's finds: packed block positions and their colours. */
    private record Found(long[] pos, int[] color, int n) {}

    private final ChunkScan<Found> scan = new ChunkScan<>(this::scanChunk);
    private final Map<BlockState, Integer> colors = new IdentityHashMap<>();
    private int signature;
    private int shown;

    public BlockESP() {
        super("Block ESP", "Outlines containers, spawners, anchors, ores and any block you pick", Category.RENDER);
        icon(Icon.CHEST);
    }

    @Override
    protected void onDisable() {
        scan.clear();
        colors.clear();
    }

    /** Changes when any setting that decides what's found (or its colour) changes. */
    private int settingsSignature() {
        return Objects.hash(containers.get(), containerColor.get(), spawners.get(), spawnerColor.get(), anchors.get(), anchorColor.get(),
                beds.get(), bedColor.get(), ores.get(), oreList.get(), oreColours.get(), oreColor.get(), custom.get(), customList.get(), customColor.get());
    }

    @Override
    protected void onTick() {
        int sig = settingsSignature();
        if (sig != signature) {
            signature = sig;
            colors.clear();
            scan.clear();
        }
        MinecraftClient mc = MinecraftClient.getInstance();
        int radius = Math.min((range.getInt() >> 4) + 1, mc.options.getClampedViewDistance() + 1);
        scan.tick(radius, 2_500_000L, rescan.getInt() * 20); // 2.5 ms a tick; everything again every few seconds
    }

    /** Colour for a block, 0 for blocks Block ESP doesn't show. Cached per state. */
    private int color(BlockState s) {
        Integer c = colors.get(s);
        if (c == null) {
            Integer v = colorOf(s);
            c = v == null ? 0 : v;
            colors.put(s, c);
        }
        return c;
    }

    private boolean wanted(Object s) { return s instanceof BlockState bs && color(bs) != 0; }

    private Integer colorOf(BlockState s) {
        Block b = s.getBlock();
        if (containers.get() && (b instanceof ChestBlock || b instanceof EnderChestBlock || b instanceof BarrelBlock || b instanceof ShulkerBoxBlock)) return containerColor.get();
        if (spawners.get() && b instanceof SpawnerBlock) return spawnerColor.get();
        if (beds.get() && b instanceof BedBlock) return bedColor.get();
        if (anchors.get() && b instanceof RespawnAnchorBlock) {
            int c = anchorColor.get();
            return s.get(RespawnAnchorBlock.CHARGES) > 0 ? c : (c & 0x00FFFFFF) | 0x88000000;
        }
        if (ores.get() && oreList.blocks().contains(b)) return oreColours.is("By ore") ? oreColour(b) : oreColor.get();
        if (custom.get() && customList.blocks().contains(b)) return customColor.get();
        return null;
    }

    /** Each ore in the colour of what it drops. */
    private int oreColour(Block b) {
        String id = net.minecraft.registry.Registries.BLOCK.getId(b).getPath();
        if (id.contains("diamond")) return 0xFF5DF2FF;
        if (id.contains("emerald")) return 0xFF2BEA7A;
        if (id.contains("ancient_debris")) return 0xFFC27A5E;
        if (id.contains("gold")) return 0xFFFFDD45;
        if (id.contains("iron")) return 0xFFE8C4A4;
        if (id.contains("copper")) return 0xFFE4875D;
        if (id.contains("redstone")) return 0xFFFF3C3C;
        if (id.contains("lapis")) return 0xFF4470FF;
        if (id.contains("coal")) return 0xFF9C9C9C;
        if (id.contains("quartz")) return 0xFFF3ECDF;
        if (id.contains("amethyst")) return 0xFFC08CFF;
        return oreColor.get();
    }

    /** Everything Block ESP shows in one chunk (whole height; Depth is applied when drawing). */
    private Found scanChunk(WorldChunk chunk) {
        ChunkSection[] sections = chunk.getSectionArray();
        int bx = chunk.getPos().getStartX(), bz = chunk.getPos().getStartZ();
        long[] pos = null;
        int[] col = null;
        int n = 0;
        for (int i = 0; i < sections.length; i++) {
            ChunkSection sec = sections[i];
            if (sec == null || sec.isEmpty() || !sec.hasAny(this::wanted)) continue; // nothing of ours in this 16x16x16
            int baseY = chunk.sectionIndexToCoord(i) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        int c = color(sec.getBlockState(x, y, z));
                        if (c == 0) continue;
                        if (pos == null) {
                            pos = new long[16];
                            col = new int[16];
                        } else if (n == pos.length) {
                            pos = java.util.Arrays.copyOf(pos, n * 2);
                            col = java.util.Arrays.copyOf(col, n * 2);
                        }
                        pos[n] = BlockPos.asLong(bx + x, baseY + y, bz + z);
                        col[n] = c;
                        n++;
                    }
                }
            }
        }
        return n == 0 ? null : new Found(pos, col, n);
    }

    public void collectBoxes(Camera cam) {
        if (!isEnabled()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null) return;
        double px = p.getX(), py = p.getY(), pz = p.getZ();
        double r2 = range.get() * range.get(), dy = depth.get();
        int max = limit.getInt(), lines = tracers.get() ? tracerCount.getInt() : 0;
        Vec3d start = cam == null ? null : cam.getPos().add(Vec3d.fromPolar(cam.getPitch(), cam.getYaw()).multiply(0.6));
        int[] count = {0, 0};
        BlockPos.Mutable bp = new BlockPos.Mutable();
        scan.forEachNearest((k, f) -> {
            if (count[0] >= max) return;
            for (int i = 0; i < f.n(); i++) {
                long l = f.pos()[i];
                int x = BlockPos.unpackLongX(l), y = BlockPos.unpackLongY(l), z = BlockPos.unpackLongZ(l);
                if (Math.abs(y + 0.5 - py) > dy) continue;
                double ddx = x + 0.5 - px, ddz = z + 0.5 - pz;
                if (ddx * ddx + ddz * ddz > r2) continue;
                // the block as it is now: gone or changed since the scan means no box (no ghosts)
                bp.set(x, y, z);
                BlockState st = mc.world.getBlockState(bp);
                int col = color(st);
                if (col == 0) continue;
                double x1 = x, y1 = y, z1 = z, x2 = x + 1, y2 = y + 1, z2 = z + 1;
                if (realShapes.get()) {
                    var shape = st.getOutlineShape(mc.world, bp);
                    if (!shape.isEmpty()) {
                        var bb = shape.getBoundingBox();
                        x1 = x + bb.minX; y1 = y + bb.minY; z1 = z + bb.minZ; x2 = x + bb.maxX; y2 = y + bb.maxY; z2 = z + bb.maxZ;
                    }
                }
                WorldBoxes.add(x1, y1, z1, x2, y2, z2, col, fill.getFloat() / 100f);
                if (start != null && count[1] < lines) {
                    WorldBoxes.line(start.x, start.y, start.z, x + 0.5, y + 0.5, z + 0.5, f.color()[i]);
                    count[1]++;
                }
                if (++count[0] >= max) return;
            }
        });
        shown = count[0];
    }

    @Override
    public String getSuffix() { return Integer.toString(shown); }

    @Override
    public void onWorldChange() {
        scan.clear();
        shown = 0;
    }
}
