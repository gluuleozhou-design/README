package dev.wraith.bases;

import dev.wraith.bases.BaseMath.Facts;
import dev.wraith.bases.BaseMath.Kind;
import dev.wraith.util.Log;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.BuddingAmethystBlock;
import net.minecraft.block.entity.BeaconBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.MobSpawnerBlockEntity;
import net.minecraft.block.entity.SignBlockEntity;
import net.minecraft.block.entity.SkullBlockEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.s2c.play.ChunkData;
import net.minecraft.network.packet.s2c.play.ChunkDataS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reads chunks for Base Finder, every block from the bottom of the world (y -64) to the top.
 * <p>
 * On the game thread it only does the cheap part: each 16x16x16 section's palette (the list of
 * block types in it) is checked against what Base Finder looks for, so solid stone and deepslate
 * cost nothing; sections that hold something (and the ones above and below them) are copied,
 * with the chunk's height map (how far under the surface each block is) and what its block
 * entities say (a spawner's mob, a sign's words, a player head's owner, whether a beacon is lit).
 * The block-by-block work happens on a background thread from those copies, so a whole render
 * distance of chunks arriving at once never stutters the game.
 * <p>
 * <b>Anti-xray.</b> Every chunk packet lists all of the chunk's block entities (chests, barrels,
 * shulker boxes, spawners, signs...). Anti-xray's fake blocks are never in that list and are only
 * ever put where nothing can see them, so a chest that wasn't listed is skipped as a fake, and any
 * other block only counts if it can be seen (see {@link BaseMath#visible}). A listed chest where the
 * chunk shows solid rock is a real chest anti-xray hid (counted as hidden storage). Blocks the server
 * changes in front of you after the packet are taken as they come. It only reads what the server
 * sends; nothing is sent.
 */
public final class BaseScanner {
    private BaseScanner() {}

    private static short[] kindOfState;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Wraith base finder");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private record Done(int generation, Facts facts) {}

    private static final ConcurrentLinkedQueue<Done> DONE = new ConcurrentLinkedQueue<>();
    /** Bumped on every world change: reads started before it are thrown away. */
    private static volatile int generation;
    private static final AtomicInteger PENDING = new AtomicInteger();
    /** Block changes seen per chunk recently: when (ms) and how many in the last minute. */
    private static final Map<Long, long[]> UPDATES = new ConcurrentHashMap<>();
    private static volatile boolean listening;

    /** What a chunk packet said: every block entity it listed, the storage ones by type, and what the server changed since. */
    private static final class PacketInfo {
        final Set<Long> blockEntities = new HashSet<>();
        final Map<Long, String> storage = new HashMap<>();
        final Set<Long> changed = ConcurrentHashMap.newKeySet();
    }

    private static final Map<Long, PacketInfo> PACKETS = new ConcurrentHashMap<>();

    // ------------------------------------------------------------------ the kind table

    /** Builds the block state to kind table once (every state in the game, through {@link BaseMath#kindOf}). */
    public static void ensureTable() {
        if (kindOfState != null) return;
        int n = Block.STATE_IDS.size();
        short[] t = new short[n];
        for (int i = 0; i < n; i++) {
            BlockState st = (BlockState) Block.STATE_IDS.get(i);
            if (st == null) continue;
            Map<String, String> props = new HashMap<>();
            for (Object o : st.getProperties()) {
                Property<?> p = (Property<?>) o;
                props.put(p.getName(), valueName(st, p));
            }
            Kind k = BaseMath.kindOf(Registries.BLOCK.getId(st.getBlock()).toString(), props::get);
            t[i] = (short) (k == null ? 0 : k.ordinal() + 1);
        }
        kindOfState = t;
    }

    private static <T extends Comparable<T>> String valueName(BlockState st, Property<T> p) { return p.name(st.get(p)); }

    /** The kind of a block state, or null. */
    public static Kind kind(BlockState st) {
        if (st == null) return null;
        ensureTable();
        int id = Block.getRawIdFromState(st);
        if (id < 0 || id >= kindOfState.length) return null;
        int k = kindOfState[id];
        return k == 0 ? null : BaseMath.KINDS[k - 1];
    }

    /** Whether a block is a trace Base Finder counts (for Freelook's X-ray). */
    public static boolean isTrace(Block b) {
        if (b == Blocks.SPAWNER) return true;
        Kind k = kind(b.getDefaultState());
        return k != null && k.evidence() && k != Kind.TORCH && k.group != BaseMath.Group.GRIEF;
    }

    // ------------------------------------------------------------------ chunk packets

    /** Start (or stop) noting what chunk packets list. */
    public static void listen(boolean on) {
        listening = on;
        if (!on) PACKETS.clear();
    }

    private static final Set<String> STORAGE_TYPES = Set.of("chest", "trapped_chest", "barrel", "shulker_box", "ender_chest");

    /** Called with each chunk packet, on the game thread, before the chunk is loaded from it. */
    public static void capturePacket(ChunkDataS2CPacket packet) {
        if (!listening) return;
        int cx = packet.getChunkX(), cz = packet.getChunkZ();
        PacketInfo info = new PacketInfo();
        try {
            ChunkData.BlockEntityVisitor visitor = (p, type, nbt) -> {
                long pos = p.asLong();
                info.blockEntities.add(pos);
                var id = Registries.BLOCK_ENTITY_TYPE.getId(type);
                String path = id == null ? "" : id.getPath();
                if (STORAGE_TYPES.contains(path)) info.storage.put(pos, path);
            };
            @SuppressWarnings("unchecked")
            java.util.function.Consumer<ChunkData.BlockEntityVisitor> each = packet.getChunkData().getBlockEntities(cx, cz);
            each.accept(visitor);
        } catch (RuntimeException e) {
            PACKETS.remove(BaseMath.key(cx, cz));
            return;
        }
        PACKETS.put(BaseMath.key(cx, cz), info);
    }

    /** The server set the block at {@code pos} (block update packets): from now on it's taken as it comes. */
    public static void noteUpdate(BlockPos pos) {
        if (!listening) return;
        PacketInfo info = PACKETS.get(BaseMath.key(pos.getX() >> 4, pos.getZ() >> 4));
        if (info != null && info.changed.size() < 16384) info.changed.add(pos.asLong());
    }

    /** One block update packet for chunk (cx, cz): someone may be there doing something. */
    public static void noteActivity(int cx, int cz) {
        if (!listening) return;
        long now = System.currentTimeMillis();
        UPDATES.compute(BaseMath.key(cx, cz), (k, v) -> {
            if (v == null || now - v[0] > 60_000) return new long[]{now, 1};
            v[0] = now;
            v[1]++;
            return v;
        });
    }

    /** Block update packets for chunk {@code key} within the last minute. */
    public static int recentUpdates(long key) {
        long[] v = UPDATES.get(key);
        return v == null || System.currentTimeMillis() - v[0] > 60_000 ? 0 : (int) v[1];
    }

    /** Forgets packet notes for chunks no longer loaded (game thread, every few seconds). */
    public static void prune(ClientWorld world) {
        if (PACKETS.size() < 1024) return;
        PACKETS.keySet().removeIf(k -> world.getChunkManager().getWorldChunk(BaseMath.keyX(k), BaseMath.keyZ(k), false) == null);
        long now = System.currentTimeMillis();
        UPDATES.values().removeIf(v -> now - v[0] > 120_000);
    }

    // ------------------------------------------------------------------ reading a chunk

    /** What's copied off the game thread for one chunk. */
    private static final class Snapshot {
        int cx, cz, bottomY;
        PalettedContainer[] sections; // block states (null: all air, or not copied)
        boolean[] look, air;
        /** Height of the first open block above each column (x + 16 z), from the chunk's height map. */
        final int[] surface = new int[256];
        boolean surfaceKnown;
        /** Block entities the packet listed (or the server set since): these are real. Packed positions. */
        final Set<Long> real = new HashSet<>();
        final List<int[]> spawnerPos = new ArrayList<>();
        final List<String> spawnerMob = new ArrayList<>(), signs = new ArrayList<>(), heads = new ArrayList<>();
        final List<int[]> hidden = new ArrayList<>();
        int beaconsLit;
    }

    /**
     * Reads one loaded chunk: the cheap part now, the rest on the background thread; the result
     * comes back through {@link #drain}. Game thread only.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void submit(WorldChunk chunk, World world) {
        ensureTable();
        Snapshot s = new Snapshot();
        s.cx = chunk.getPos().x;
        s.cz = chunk.getPos().z;
        s.bottomY = chunk.getBottomY();
        ChunkSection[] secs = chunk.getSectionArray();
        s.sections = new PalettedContainer[secs.length];
        s.look = new boolean[secs.length];
        s.air = new boolean[secs.length];
        boolean any = false;
        for (int i = 0; i < secs.length; i++) {
            ChunkSection sec = secs[i];
            if (sec == null || sec.isEmpty()) {
                s.air[i] = true;
                continue;
            }
            int minY = s.bottomY + i * 16;
            if (sec.hasAny(st -> BaseMath.worthLooking(kind((BlockState) st), minY))) {
                s.look[i] = true;
                any = true;
            }
        }
        // copy what's worth a look, and the sections touching it (faces, water above kelp, a spawner's surroundings)
        for (int i = 0; i < secs.length; i++) {
            boolean need = s.look[i] || (i > 0 && s.look[i - 1]) || (i + 1 < secs.length && s.look[i + 1]);
            if (need && !s.air[i]) s.sections[i] = secs[i].getBlockStateContainer().copy();
        }
        // how far under the surface: the height map (the server keeps it updated)
        try {
            Heightmap hm = chunk.getHeightmap(Heightmap.Type.WORLD_SURFACE);
            if (hm != null) {
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) s.surface[x + 16 * z] = hm.get(x, z);
                s.surfaceKnown = true;
            }
        } catch (RuntimeException ignored) {
        }
        // the real block entities: what the packet listed and the server set since; without the packet
        // (Base Finder was switched on after it came), the ones the game made from it
        PacketInfo info = PACKETS.get(BaseMath.key(s.cx, s.cz));
        if (info != null) {
            s.real.addAll(info.blockEntities);
            s.real.addAll(info.changed);
        } else {
            for (Object o : chunk.getBlockEntities().keySet()) s.real.add(((BlockPos) o).asLong());
        }
        // block entities: spawner mobs, sign text, head owners, lit beacons
        try {
            var reg = world.getRegistryManager();
            for (Object o : chunk.getBlockEntities().values()) {
                BlockEntity be = (BlockEntity) o;
                BlockPos p = be.getPos();
                if (!s.real.contains(p.asLong())) continue;
                if (be instanceof MobSpawnerBlockEntity) {
                    NbtCompound nbt = be.createNbt(reg);
                    s.spawnerPos.add(new int[]{p.getX(), p.getY(), p.getZ()});
                    s.spawnerMob.add(nbt.getCompound("SpawnData").getCompound("entity").getString("id"));
                    any = true;
                } else if (be instanceof SignBlockEntity sign) {
                    String t = signText(sign);
                    if (!t.isEmpty() && s.signs.size() < 8) s.signs.add(t);
                } else if (be instanceof SkullBlockEntity && (be.getCachedState().isOf(Blocks.PLAYER_HEAD) || be.getCachedState().isOf(Blocks.PLAYER_WALL_HEAD))) {
                    NbtCompound nbt = be.createNbt(reg);
                    String owner = nbt.getCompound("profile").getString("name");
                    if (!owner.isEmpty() && s.heads.size() < 8) s.heads.add(owner);
                } else if (be instanceof BeaconBlockEntity beacon) {
                    if (!beacon.getBeamSegments().isEmpty()) s.beaconsLit++;
                }
            }
        } catch (RuntimeException e) {
            Log.warn("Base Finder couldn't read a block entity: " + e.getMessage());
        }
        // storage the packet listed where the chunk shows solid rock: hidden by anti-xray
        if (info != null) {
            for (Map.Entry<Long, String> e : info.storage.entrySet()) {
                if (info.changed.contains(e.getKey())) continue; // the server set it since: what's there now is what's there
                BlockPos p = BlockPos.fromLong(e.getKey());
                BlockState st = chunk.getBlockState(p);
                if (!st.hasBlockEntity() && st.isOpaqueFullCube()) {
                    s.hidden.add(new int[]{p.getX(), p.getY(), p.getZ()});
                    any = true;
                }
            }
        }
        if (!any) {
            Facts empty = new Facts(s.cx, s.cz);
            empty.scannedAt = System.currentTimeMillis();
            DONE.add(new Done(generation, empty)); // nothing here (or not any more): replaces what was known
            return;
        }
        PENDING.incrementAndGet();
        int gen = generation;
        WORKER.execute(() -> {
            try {
                if (gen == generation) DONE.add(new Done(gen, analyze(s)));
            } catch (Throwable t) {
                Log.warn("Base Finder skipped a chunk: " + t);
            } finally {
                PENDING.decrementAndGet();
            }
        });
    }

    private static String signText(SignBlockEntity sign) {
        StringBuilder sb = new StringBuilder();
        for (Text t : sign.getFrontText().getMessages(false)) {
            String l = t.getString().trim();
            if (l.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(l);
        }
        for (Text t : sign.getBackText().getMessages(false)) {
            String l = t.getString().trim();
            if (l.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(l);
        }
        return BaseMath.clean(sb.toString());
    }

    /** Chunks read since last time (game thread). */
    public static List<Facts> drain() {
        List<Facts> out = new ArrayList<>();
        Done d;
        int g = generation;
        while ((d = DONE.poll()) != null) if (d.generation() == g) out.add(d.facts());
        return out;
    }

    /** A new world: forget packet notes and drop reads still in flight. */
    public static void reset() {
        generation++;
        DONE.clear();
        PACKETS.clear();
        UPDATES.clear();
    }

    /** Chunks still being read on the background thread. */
    public static int pending() { return PENDING.get(); }

    /** Runs {@code r} on the background thread (Base Finder's grouping and judging). */
    public static void background(Runnable r) { WORKER.execute(r); }

    // ------------------------------------------------------------------ the block-by-block part (background thread)

    private static final BlockState AIR = Blocks.AIR.getDefaultState();
    private static final Direction[] DIRS = Direction.values();

    /** The block at a spot in this chunk; null when unknown (past the chunk's edge, or below the world). */
    private static BlockState at(Snapshot s, int lx, int y, int lz) {
        if (lx < 0 || lx > 15 || lz < 0 || lz > 15) return null;
        int i = (y - s.bottomY) >> 4;
        if (i < 0) return null;
        if (i >= s.sections.length) return AIR; // above the world: open sky
        if (s.sections[i] == null) return s.air[i] ? AIR : null;
        return (BlockState) s.sections[i].get(lx, y & 15, lz);
    }

    /**
     * Whether you could see a block through its neighbour {@code n} at (x, y, z): air, water or
     * anything see-through, but not lava (servers can let lava hide blocks from anti-xray) and not a
     * block-entity block the packet never listed (a fake chest next to fakes). Unknown counts as shut.
     */
    private static boolean open(Snapshot s, BlockState n, int x, int y, int z) {
        if (n == null) return false;
        if (n.isAir()) return true;
        if (n.isOf(Blocks.LAVA)) return false;
        if (n.hasBlockEntity() && !s.real.contains(BlockPos.asLong(x, y, z))) return false;
        return !n.isOpaqueFullCube();
    }

    /** Whether a block touches anything you could see it through (see {@link #open}). */
    private static boolean exposed(Snapshot s, int lx, int y, int lz) {
        int bx = s.cx << 4, bz = s.cz << 4;
        for (Direction d : DIRS) {
            int nx = lx + d.getOffsetX(), ny = y + d.getOffsetY(), nz = lz + d.getOffsetZ();
            if (open(s, at(s, nx, ny, nz), bx + nx, ny, bz + nz)) return true;
        }
        return false;
    }

    /**
     * How far under the surface a block is: the highest of the columns within 2 blocks (so a shaft
     * dug straight down doesn't make the bottom of it "the surface"), minus its height.
     */
    private static int depth(Snapshot s, int lx, int y, int lz) {
        if (!s.surfaceKnown) return y < 40 ? 20 : 0;
        int top = Integer.MIN_VALUE;
        for (int dz = -2; dz <= 2; dz++) {
            int z = lz + dz;
            if (z < 0 || z > 15) continue;
            for (int dx = -2; dx <= 2; dx++) {
                int x = lx + dx;
                if (x < 0 || x > 15) continue;
                top = Math.max(top, s.surface[x + 16 * z]);
            }
        }
        return Math.max(0, Math.min(63, top - 1 - y));
    }

    private static int budStage(BlockState st) {
        Block b = st.getBlock();
        if (b == Blocks.SMALL_AMETHYST_BUD) return 1;
        if (b == Blocks.MEDIUM_AMETHYST_BUD) return 2;
        if (b == Blocks.LARGE_AMETHYST_BUD) return 3;
        if (b == Blocks.AMETHYST_CLUSTER) return 4;
        return 0;
    }

    /** What's around a spawner, for telling a dungeon's from a placed one (see {@link BaseMath#spawnerClass}). */
    private static String spawnerFlags(Snapshot s, int lx, int y, int lz) {
        StringBuilder f = new StringBuilder();
        BlockState below = at(s, lx, y - 1, lz);
        if (below != null && (below.isOf(Blocks.COBBLESTONE) || below.isOf(Blocks.MOSSY_COBBLESTONE))) f.append('f');
        boolean mossy = false, web = false, bricks = false, nether = false, blackstone = false;
        for (int dy = -4; dy <= 4; dy++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int dx = -4; dx <= 4; dx++) {
                    BlockState n = at(s, lx + dx, y + dy, lz + dz);
                    if (n == null) continue;
                    Block b = n.getBlock();
                    if (b == Blocks.MOSSY_COBBLESTONE) mossy = true;
                    if (Math.abs(dx) > 3 || Math.abs(dy) > 3 || Math.abs(dz) > 3) continue;
                    if (b == Blocks.COBWEB) web = true;
                    else if (b == Blocks.STONE_BRICKS || b == Blocks.MOSSY_STONE_BRICKS || b == Blocks.CRACKED_STONE_BRICKS) bricks = true;
                    else if (b == Blocks.NETHER_BRICKS || b == Blocks.NETHER_BRICK_FENCE) nether = true;
                    else if (b == Blocks.POLISHED_BLACKSTONE_BRICKS || b == Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS || b == Blocks.GILDED_BLACKSTONE)
                        blackstone = true;
                }
            }
        }
        if (mossy) f.append('m');
        if (web) f.append('w');
        if (bricks) f.append('b');
        if (nether) f.append('n');
        if (blackstone) f.append('k');
        return f.toString();
    }

    @SuppressWarnings("rawtypes")
    private static Facts analyze(Snapshot s) {
        Facts f = new Facts(s.cx, s.cz);
        int bx = s.cx << 4, bz = s.cz << 4;
        for (int i = 0; i < s.sections.length; i++) {
            if (!s.look[i] || s.sections[i] == null) continue;
            PalettedContainer c = s.sections[i];
            int baseY = s.bottomY + i * 16;
            for (int ly = 0; ly < 16; ly++) {
                int y = baseY + ly;
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState st = (BlockState) c.get(lx, ly, lz);
                        Kind k = kind(st);
                        if (k == null || k == Kind.SPAWNER) continue; // spawners come from their block entities, with their mob
                        int x = bx + lx, z = bz + lz;
                        // anti-xray's fakes: never listed, and only ever where nothing can see them
                        boolean be = st.hasBlockEntity();
                        if (!BaseMath.visible(be, be && s.real.contains(BlockPos.asLong(x, y, z)), !be && exposed(s, lx, y, lz))) continue;
                        switch (k) {
                            case BUDDING_AMETHYST -> {
                                boolean free = false;
                                for (Direction d : DIRS) {
                                    BlockState n = at(s, lx + d.getOffsetX(), y + d.getOffsetY(), lz + d.getOffsetZ());
                                    if (n == null) continue; // past the chunk's edge: unknown
                                    if (BuddingAmethystBlock.canGrowIn(n)) {
                                        f.faces++;
                                        free = true;
                                    } else {
                                        int stage = budStage(n);
                                        if (stage > 0 && n.get(Properties.FACING) == d) {
                                            f.faces++;
                                            f.occupied++;
                                            f.stageSum += stage;
                                            if (stage == 4) f.clusters++;
                                            free = true;
                                        }
                                    }
                                }
                                f.budding++;
                                if (free) f.buddingFree++;
                                f.budX += x;
                                f.budY += y;
                                f.budZ += z;
                            }
                            case KELP_TOP -> {
                                f.kelpTops++;
                                BlockState above = at(s, lx, y + 1, lz);
                                if (above != null && above.isOf(Blocks.WATER)) {
                                    int age = st.get(Properties.AGE_25);
                                    f.kelpGrowable++;
                                    f.kelpAgeSum += age;
                                    if (age >= 24) f.kelpGrown++;
                                }
                            }
                            case BEE_NEST -> {
                                f.nests++;
                                if (st.get(Properties.HONEY_LEVEL) >= 5) f.nestsFull++;
                            }
                            default -> {
                            }
                        }
                        boolean wet = false;
                        if (k == Kind.SEA_LANTERN) {
                            for (Direction d : DIRS) {
                                BlockState n = at(s, lx + d.getOffsetX(), y + d.getOffsetY(), lz + d.getOffsetZ());
                                if (n != null && (n.isOf(Blocks.WATER) || (n.contains(Properties.WATERLOGGED) && n.get(Properties.WATERLOGGED)))) wet = true;
                            }
                        }
                        Kind r = BaseMath.refine(k, y, wet);
                        if (r != null) f.add(r, x, y, z, depth(s, lx, y, lz));
                    }
                }
            }
        }
        for (int i = 0; i < s.spawnerPos.size(); i++) {
            int[] p = s.spawnerPos.get(i);
            int lx = p[0] - bx, lz = p[2] - bz;
            f.spawners.add(s.spawnerMob.get(i) + "@" + p[0] + "," + p[1] + "," + p[2] + "#" + spawnerFlags(s, lx, p[1], lz) + "#" + depth(s, lx, p[1], lz));
        }
        f.signs.addAll(s.signs);
        f.heads.addAll(s.heads);
        f.beaconsLit = s.beaconsLit;
        for (int[] h : s.hidden) f.add(Kind.HIDDEN_STORAGE, h[0], h[1], h[2], depth(s, h[0] - bx, h[1], h[2] - bz));
        f.scannedAt = System.currentTimeMillis();
        return f;
    }
}
