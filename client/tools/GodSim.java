// Offline god-bridge check: javac -d /tmp/gs src/main/java/dev/wraith/combat/BridgeMath.java tools/GodSim.java && java -cp /tmp/gs GodSim
import dev.wraith.combat.BridgeMath;
import java.util.*;

/** Offline god-bridge run: vanilla-like movement (BridgeMath.predict's model), a hand-paced camera, clicks on the crosshair. */
public class GodSim {
    static boolean TRACE = System.getenv("TRACE") != null;
    static int TRACE_RUN = Integer.parseInt(System.getenv().getOrDefault("RUN", "0")), TRACE_FROM = Integer.parseInt(System.getenv().getOrDefault("FROM", "0"));
    static Set<Long> world = new HashSet<>();
    static long k(int x, int y, int z) { return ((long) x & 0xFFFFF) | (((long) y & 0xFFF) << 20) | (((long) z & 0xFFFFF) << 32); }
    static BridgeMath.Grid g = (x, y, z) -> world.contains(k(x, y, z));

    public static void main(String[] a) {
        long seed = 1;
        String[] cases = a.length > 0 ? a : new String[]{"straight0", "straight45", "diag0", "diag45", "turn", "climb"};
        for (String c : cases) run(c, seed);
    }

    static void run(String name, long seed) {
        Random r = new Random(seed);
        int runs = 20, blocksTotal = 0, falls = 0, sneakTicks = 0, ticksTotal = 0;
        double camMove = 0, gapVar = 0; int gapN = 0;
        for (int run = 0; run < runs; run++) {
            world.clear();
            int dx = name.startsWith("diag") ? 1 : 1, dz = name.startsWith("diag") ? 1 : 0;
            float off = name.endsWith("45") ? 45 : 0;
            // a starting platform
            for (int x = -3; x <= 0; x++) for (int z = -3; z <= 0; z++) world.add(k(x, 63, z));
            BridgeMath.Body b = new BridgeMath.Body();
            b.x = 0.5; b.y = 64; b.z = 0.5; b.onGround = true;
            if (dz != 0 && name.equals("diag45")) off = 0; // the module looks straight back along diagonals
            BridgeMath.Plan pl = BridgeMath.Plan.start(dx, dz, b.x, b.z, 0, 0, off, 63);
            pl.climb = name.equals("climb");
            pl.aimSpeed(170);
            b.yaw = pl.backYaw() + off; b.pitch = 78;
            float tYaw = b.yaw, tPitch = b.pitch;
            int placed = 0, lastPlace = -1;
            List<Integer> gaps = new ArrayList<>();
            boolean fell = false, prevSneak = false;
            for (int t = 0; t < 600; t++) {
                if (name.equals("turn45") && t == 150) { pl = BridgeMath.Plan.start(1, 1, b.x, b.z, (int) Math.floor(b.x), (int) Math.floor(b.z), 0, pl.groundLevel); pl.aimSpeed(170); }
                if (name.equals("turn45") && t == 350) { pl = BridgeMath.Plan.start(0, 1, b.x, b.z, (int) Math.floor(b.x), (int) Math.floor(b.z), 45, pl.groundLevel); pl.aimSpeed(170); }
                if (name.equals("turn") && t == 150) { pl = BridgeMath.Plan.start(0, 1, b.x, b.z, (int) Math.floor(b.x), (int) Math.floor(b.z), off, pl.groundLevel); pl.aimSpeed(170); }
                b.jumpHeld = name.equals("climb") && t % 12 == 0 && t > 40;
                // camera: moves toward target, at most 170 deg/s = 8.5/tick, with a little wobble
                float dyw = BridgeMath.wrap(tYaw - b.yaw), dp = tPitch - b.pitch;
                double d = Math.sqrt(dyw * dyw + dp * dp), mx = 8.5;
                double s = d <= mx ? 1 : mx / d;
                b.yaw += dyw * s + (float) (r.nextGaussian() * 0.15); b.pitch = Math.min(90, b.pitch + dp * (float) s + (float) (r.nextGaussian() * 0.15));
                camMove += d * s;
                BridgeMath.Step st = BridgeMath.plan(g, pl, b, false, 4.5);
                int[] hit = BridgeMath.raycast(g, b.x, b.y + (prevSneak ? 1.27 : 1.62), b.z, b.yaw, b.pitch, 4.5);
                if (hit != null && hit[3] != 0) {
                    int[] c = BridgeMath.filled(hit[0], hit[1], hit[2], hit[3]);
                    if (BridgeMath.has(st.cells, c[0], c[1], c[2]) && !g.solid(c[0], c[1], c[2]) && !BridgeMath.bodyIn(b.x, b.y, b.z, c[0], c[1], c[2])) {
                        world.add(k(c[0], c[1], c[2]));
                        placed++;
                        if (lastPlace >= 0) gaps.add(t - lastPlace);
                        lastPlace = t;
                        st = BridgeMath.plan(g, pl, b, true, 4.5);
                    }
                }
                if (st.sneak) sneakTicks++;
                prevSneak = st.sneak;
                if (TRACE && run == TRACE_RUN && t >= TRACE_FROM && t < TRACE_FROM + 40) System.out.printf("t%d x=%.3f z=%.3f y=%.2f g=%b yaw=%.1f pit=%.1f aimT=%d -> %.1f/%.1f sneak=%b keys=%b%b%b%b placed=%d cells=%d%n", t, b.x, b.z, b.y, b.onGround, b.yaw, b.pitch, st.aimTick, st.yaw, st.pitch, st.sneak, st.fwd, st.back, st.left, st.right, placed, st.cells.length/3);
                if (st.aim) { tYaw = st.yaw; tPitch = st.pitch; }
                // move one tick with the chosen keys
                double[] kd = keyDir(new boolean[]{st.fwd, st.back, st.left, st.right}, b.yaw);
                double acc = (st.fwd || st.back) && (st.left || st.right) ? 0.1 : 0.098;
                if (st.sneak) acc *= 0.3;
                BridgeMath.Body nb = step(b, kd[0], kd[1], acc, st.sneak, pl.groundLevel);
                b.x = nb.x; b.y = nb.y; b.z = nb.z; b.vx = nb.vx; b.vy = nb.vy; b.vz = nb.vz; b.onGround = nb.onGround;
                ticksTotal++;
                if (b.y < 60) { fell = true; break; }
            }
            if (fell) falls++;
            if (System.getenv("PERRUN") != null) System.out.println("  run " + run + " placed " + placed + " fell " + fell);
            blocksTotal += placed;
            double mean = gaps.stream().mapToInt(i -> i).average().orElse(0);
            for (int gp : gaps) { gapVar += (gp - mean) * (gp - mean); gapN++; }
        }
        System.out.printf("%-11s blocks/run %.1f  falls %d/%d  sneak %.1f%%  gap sd %.2f ticks  camera %.2f deg/tick%n", name, blocksTotal / (double) runs, falls, runs,
                100.0 * sneakTicks / ticksTotal, Math.sqrt(gapVar / Math.max(1, gapN)), camMove / ticksTotal);
    }

    static double[] keyDir(boolean[] k, float yaw) {
        double fw = (k[0] ? 1 : 0) - (k[1] ? 1 : 0), st = (k[2] ? 1 : 0) - (k[3] ? 1 : 0);
        if (fw == 0 && st == 0) return new double[]{0, 0};
        double yr = Math.toRadians(yaw), sin = Math.sin(yr), cos = Math.cos(yr);
        double x = st * cos - fw * sin, z = fw * cos + st * sin, l = Math.sqrt(x * x + z * z);
        return new double[]{x / l, z / l};
    }

    /** One tick of movement: vanilla's order (vertical, then horizontal), sneaking stops at edges. */
    static BridgeMath.Body step(BridgeMath.Body b, double ax, double az, double acc, boolean sneak, int level) {
        BridgeMath.Body o = new BridgeMath.Body();
        double x = b.x, y = b.y, z = b.z, vx = b.vx, vy = b.vy, vz = b.vz;
        boolean ground = b.onGround;
        int lv = (int) Math.floor(y + 1e-3) - 1;
        if (ground && b.jumpHeld) { vy = 0.42; ground = false; }
        double a = ground ? acc : 0.02;
        vx += ax * a; vz += az * a;
        if (!ground) {
            double ny = y + vy;
            int below = (int) Math.floor(ny + 1e-3) - 1;
            // land on any row we come down onto
            int top = (int) Math.floor(y) - 1;
            boolean landed = false;
            for (int L = top; L >= below && vy < 0; L--) {
                if (ny <= L + 1 && y >= L + 1 - 1e-6 && BridgeMath.supported(g, x, z, L)) { ny = L + 1; vy = 0; ground = true; landed = true; break; }
            }
            if (!landed) vy = (vy - 0.08) * 0.98;
            y = ny; x += vx; z += vz;
        } else {
            if (sneak) {
                // sneaking never steps off an edge: cut the move back to stay supported
                double tx = x + vx, tz = z + vz;
                if (!BridgeMath.supported(g, tx, z, lv)) { vx = 0; tx = x; }
                if (!BridgeMath.supported(g, tx, tz, lv)) { vz = 0; tz = z; }
                x = tx; z = tz;
            } else if (!BridgeMath.supported(g, x + vx, z + vz, lv)) {
                x += vx; z += vz; ground = false; vy = -0.0784;
            } else { x += vx; z += vz; }
        }
        double keep = ground ? 0.546 : 0.91;
        o.x = x; o.y = y; o.z = z; o.vx = vx * keep; o.vy = vy; o.vz = vz * keep; o.onGround = ground;
        o.eyeH = 1.62; o.yaw = b.yaw; o.pitch = b.pitch; o.jumpHeld = b.jumpHeld;
        return o;
    }
}
