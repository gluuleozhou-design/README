package dev.wraith.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Looks through the loaded chunks around you a little at a time, for Block ESP and Base Finder,
 * so big ranges never stutter the game:
 * <ol>
 *   <li>chunks the server just sent or changed (block updates) first,</li>
 *   <li>then chunks not looked at yet, nearest first,</li>
 *   <li>then, slowly, everything again (in case an update was missed).</li>
 * </ol>
 * Each tick it stops when its time budget is used up. Everything runs on the game thread and
 * only reads what the server already sent you: nothing is sent.
 */
public final class ChunkScan<R> {
    /** Looks through one loaded chunk; returns what it found, or null for nothing. */
    public interface Scanner<R> { R scan(WorldChunk chunk); }

    private static final List<ChunkScan<?>> ALL = new ArrayList<>();

    /** A chunk arrived or a block in it changed: look at it again soon. Game thread only. */
    public static void markDirty(int cx, int cz) {
        long k = ChunkPos.toLong(cx, cz);
        long now = System.currentTimeMillis();
        for (ChunkScan<?> s : ALL) if (now - s.lastTickAt < 2000) s.dirty.add(k); // only scans that are running (module on)
    }

    private final Scanner<R> scanner;
    private final Map<Long, R> results = new HashMap<>();
    private final Set<Long> scanned = new HashSet<>();
    private final LinkedHashSet<Long> dirty = new LinkedHashSet<>();
    private long[] order = new long[0]; // chunks within the radius, nearest first
    private int centerX = Integer.MIN_VALUE, centerZ, radius = -1, sweep, clock;
    private ClientWorld world;
    private boolean sweeping;
    private long lastTickAt;
    private int sweepAgainAt;

    public ChunkScan(Scanner<R> scanner) {
        this.scanner = scanner;
        ALL.add(this);
    }

    /** Forget everything (settings changed): it all gets looked at again, nearest first. */
    public void clear() {
        results.clear();
        scanned.clear();
        dirty.clear();
        sweeping = false;
        sweep = 0;
    }

    /** How many chunks have results. */
    public int size() { return results.size(); }

    /** Calls {@code c} for each chunk with results, nearest chunk first. */
    public void forEachNearest(BiConsumer<Long, R> c) {
        for (long k : order) {
            R r = results.get(k);
            if (r != null) c.accept(k, r);
        }
    }

    public Map<Long, R> results() { return results; }

    /**
     * Look through chunks within {@code radius} chunks of you for up to {@code budgetNanos}.
     * {@code resweepTicks}: how long after finishing before everything is looked at again.
     */
    public void tick(int radius, long budgetNanos, int resweepTicks) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        if (p == null || w == null) return;
        clock++;
        lastTickAt = System.currentTimeMillis();
        if (w != world) {
            world = w;
            clear();
            centerX = Integer.MIN_VALUE;
        }
        int cx = p.getBlockPos().getX() >> 4, cz = p.getBlockPos().getZ() >> 4;
        if (cx != centerX || cz != centerZ || radius != this.radius) rebuildOrder(cx, cz, radius);
        if (clock % 40 == 0) evictUnloaded(w);

        long start = System.nanoTime();
        // 1. chunks that changed
        Iterator<Long> it = dirty.iterator();
        while (it.hasNext()) {
            long k = it.next();
            it.remove();
            int x = ChunkPos.getPackedX(k), z = ChunkPos.getPackedZ(k);
            if (Math.max(Math.abs(x - cx), Math.abs(z - cz)) > radius) continue;
            scan(w, k);
            if (System.nanoTime() - start > budgetNanos) return;
        }
        // 2. chunks not looked at yet, nearest first
        boolean allDone = true;
        for (long k : order) {
            if (scanned.contains(k)) continue;
            if (w.getChunkManager().getWorldChunk(ChunkPos.getPackedX(k), ChunkPos.getPackedZ(k), false) == null) continue;
            allDone = false;
            scan(w, k);
            if (System.nanoTime() - start > budgetNanos) return;
        }
        if (!allDone) return;
        // 3. everything again, slowly
        if (!sweeping) {
            if (clock < sweepAgainAt) return;
            sweeping = true;
            sweep = 0;
        }
        while (sweep < order.length) {
            scan(w, order[sweep++]);
            if (System.nanoTime() - start > budgetNanos / 2) return;
        }
        sweeping = false;
        sweepAgainAt = clock + resweepTicks;
    }

    private void scan(ClientWorld w, long k) {
        WorldChunk chunk = w.getChunkManager().getWorldChunk(ChunkPos.getPackedX(k), ChunkPos.getPackedZ(k), false);
        if (chunk == null) {
            results.remove(k);
            scanned.remove(k);
            return;
        }
        R r = scanner.scan(chunk);
        if (r == null) results.remove(k);
        else results.put(k, r);
        scanned.add(k);
    }

    private void rebuildOrder(int cx, int cz, int radius) {
        centerX = cx;
        centerZ = cz;
        this.radius = radius;
        int side = radius * 2 + 1;
        long[] keys = new long[side * side];
        int[] dist = new int[side * side];
        Integer[] idx = new Integer[side * side];
        int n = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                keys[n] = ChunkPos.toLong(cx + dx, cz + dz);
                dist[n] = dx * dx + dz * dz;
                idx[n] = n;
                n++;
            }
        }
        Arrays.sort(idx, (a, b) -> Integer.compare(dist[a], dist[b]));
        long[] sorted = new long[n];
        for (int i = 0; i < n; i++) sorted[i] = keys[idx[i]];
        order = sorted;
        sweep = Math.min(sweep, order.length);
        // drop what's now well outside the radius
        results.keySet().removeIf(k -> outside(k, cx, cz, radius + 1));
        scanned.removeIf(k -> outside(k, cx, cz, radius + 1));
    }

    private static boolean outside(long k, int cx, int cz, int r) {
        return Math.max(Math.abs(ChunkPos.getPackedX(k) - cx), Math.abs(ChunkPos.getPackedZ(k) - cz)) > r;
    }

    private void evictUnloaded(ClientWorld w) {
        Set<Long> gone = new HashSet<>();
        for (long k : scanned) {
            if (w.getChunkManager().getWorldChunk(ChunkPos.getPackedX(k), ChunkPos.getPackedZ(k), false) == null) gone.add(k);
        }
        if (gone.isEmpty()) return;
        scanned.removeAll(gone);
        results.keySet().removeAll(gone);
    }
}
