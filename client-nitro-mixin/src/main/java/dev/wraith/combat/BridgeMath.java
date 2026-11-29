package dev.wraith.combat;

/**
 * The geometry of bridging, as plain numbers (no game objects) so it can be simulated offline:
 * which face to click to fill a cell, where on it to aim so vanilla's crosshair lands on exactly
 * that face, and where a player standing on blocks needs the next one.
 * <p>
 * Blocks are full cubes on an integer grid. Faces: 0 down, 1 up, 2 north (-z), 3 south (+z),
 * 4 west (-x), 5 east (+x), as in vanilla. Angles are vanilla's: yaw 0 looks along +z, 90 along
 * -x; pitch 90 straight down.
 */
public final class BridgeMath {
    private BridgeMath() {}

    /** Which cells hold a full block. */
    public interface Grid {
        boolean solid(int x, int y, int z);
    }

    public static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};
    public static final double HALF = 0.3, HEIGHT = 1.8;
    /** How far (degrees) a hand's aim may wobble: aims that a wobble this big knocks off their face cost more. */
    static final float WOBBLE = 0.5f;

    /** A click that fills cell (cx, cy, cz): block (nx, ny, nz)'s face {@code face}, at these angles. */
    public record Click(int nx, int ny, int nz, int face, int cx, int cy, int cz, float yaw, float pitch, double cost) {}

    /** Look angles from {@code eye} to {@code p}. */
    public static float[] angles(double ex, double ey, double ez, double px, double py, double pz) {
        double dx = px - ex, dy = py - ey, dz = pz - ez, h = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, h));
        return new float[]{yaw, pitch};
    }

    public static float wrap(float a) {
        a %= 360f;
        if (a >= 180f) a -= 360f;
        if (a < -180f) a += 360f;
        return a;
    }

    /**
     * The first full block a ray from the eye at these angles reaches within {@code range}, as
     * {x, y, z, face}, or null. Steps cell to cell (like vanilla's block raycast on full cubes).
     */
    public static int[] raycast(Grid g, double ex, double ey, double ez, float yaw, float pitch, double range) {
        double yr = Math.toRadians(yaw), pr = Math.toRadians(pitch);
        double dx = -Math.sin(yr) * Math.cos(pr), dy = -Math.sin(pr), dz = Math.cos(yr) * Math.cos(pr);
        int x = (int) Math.floor(ex), y = (int) Math.floor(ey), z = (int) Math.floor(ez);
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        double tdx = Math.abs(dx) < 1e-12 ? Double.MAX_VALUE : Math.abs(1 / dx);
        double tdy = Math.abs(dy) < 1e-12 ? Double.MAX_VALUE : Math.abs(1 / dy);
        double tdz = Math.abs(dz) < 1e-12 ? Double.MAX_VALUE : Math.abs(1 / dz);
        double tx = Math.abs(dx) < 1e-12 ? Double.MAX_VALUE : ((dx > 0 ? x + 1 - ex : ex - x) * tdx);
        double ty = Math.abs(dy) < 1e-12 ? Double.MAX_VALUE : ((dy > 0 ? y + 1 - ey : ey - y) * tdy);
        double tz = Math.abs(dz) < 1e-12 ? Double.MAX_VALUE : ((dz > 0 ? z + 1 - ez : ez - z) * tdz);
        if (g.solid(x, y, z)) return null; // inside a block
        double t = 0;
        while (t <= range) {
            int face;
            if (tx <= ty && tx <= tz) {
                t = tx;
                x += sx;
                tx += tdx;
                face = sx > 0 ? 4 : 5; // entered through its west (moving +x) or east face
            } else if (ty <= tz) {
                t = ty;
                y += sy;
                ty += tdy;
                face = sy > 0 ? 0 : 1;
            } else {
                t = tz;
                z += sz;
                tz += tdz;
                face = sz > 0 ? 2 : 3;
            }
            if (t > range) return null;
            if (g.solid(x, y, z)) return new int[]{x, y, z, face};
        }
        return null;
    }

    /**
     * The best click to fill cell (cx, cy, cz) from the eye: any solid neighbour (below it or beside
     * it) whose face towards the cell the crosshair can land on first, at angles whose yaw stays
     * within {@code yawSlack} of {@code baseYaw}, within {@code reach}. Cheapest is the smallest
     * turn from where you look now (plus a little for straying from the base yaw). Null if none.
     */
    public static Click aimFor(Grid g, double ex, double ey, double ez, int cx, int cy, int cz,
                               float curYaw, float curPitch, float baseYaw, float yawSlack, double reach) {
        Click best = null;
        for (int f = 0; f < 6; f++) {
            if (f == 0) continue; // the block above the cell: you'd click its underside, never a bridge
            // neighbour n is the cell minus the face's direction; the face of n pointing at the cell is f
            int nx = cx - DX[f], ny = cy - DY[f], nz = cz - DZ[f];
            if (!g.solid(nx, ny, nz)) continue;
            for (int i = 0; i < 5; i++) {
                for (int j = 0; j < 5; j++) {
                    double a = 0.1 + 0.2 * i, b = 0.1 + 0.2 * j;
                    double px, py, pz;
                    switch (f) {
                        case 1 -> { px = nx + a; py = ny + 1; pz = nz + b; }
                        case 2 -> { px = nx + a; py = ny + b; pz = nz; }
                        case 3 -> { px = nx + a; py = ny + b; pz = nz + 1; }
                        case 4 -> { px = nx; py = ny + b; pz = nz + a; }
                        default -> { px = nx + 1; py = ny + b; pz = nz + a; }
                    }
                    double d = Math.sqrt((px - ex) * (px - ex) + (py - ey) * (py - ey) + (pz - ez) * (pz - ez));
                    if (d > reach - 0.05) continue;
                    float[] an = angles(ex, ey, ez, px, py, pz);
                    float off = Math.abs(wrap(an[0] - baseYaw));
                    if (off > yawSlack || an[1] > 89.9f) continue;
                    int[] hit = raycast(g, ex, ey, ez, an[0], an[1], reach);
                    if (hit == null || hit[0] != nx || hit[1] != ny || hit[2] != nz || hit[3] != f) continue;
                    // the face's edges are where aim wobble slips onto the next face: keep to the middle
                    double edge = Math.min(Math.min(a, 1 - a), Math.min(b, 1 - b));
                    double turn = Math.abs(wrap(an[0] - curYaw)) + Math.abs(an[1] - curPitch);
                    double cost = turn + off * 0.15 + (0.5 - edge) * 6;
                    if (best != null && cost >= best.cost()) continue;
                    // and an aim a hand's wobble (half a degree) would knock onto another face is a poor one
                    for (int w = 0; w < 4; w++) {
                        float wy = an[0] + (w == 0 ? WOBBLE : w == 1 ? -WOBBLE : 0), wp = Math.min(90f, an[1] + (w == 2 ? WOBBLE : w == 3 ? -WOBBLE : 0));
                        int[] h2 = raycast(g, ex, ey, ez, wy, wp, reach);
                        if (h2 == null || h2[0] != nx || h2[1] != ny || h2[2] != nz || h2[3] != f) cost += 10;
                    }
                    if (best == null || cost < best.cost()) best = new Click(nx, ny, nz, f, cx, cy, cz, an[0], an[1], cost);
                }
            }
        }
        return best;
    }

    /**
     * A steady click to fill cell (cx, cy, cz): the yaw stays within {@code yawSlack} of
     * {@code baseYaw} (as close to where the camera is as it can), and the pitch is searched
     * finely, so the camera mostly just nods. Aims a half-degree wobble would knock onto another
     * face cost more. Null if no aim within those yaws reaches a face that fills the cell.
     */
    public static Click aimSteady(Grid g, double ex, double ey, double ez, int cx, int cy, int cz,
                                  float curYaw, float curPitch, float baseYaw, float yawSlack, double reach) {
        Click best = null;
        float lo = baseYaw - yawSlack, hi = baseYaw + yawSlack;
        float start = baseYaw + Math.max(-yawSlack, Math.min(yawSlack, wrap(curYaw - baseYaw)));
        start = Math.round(start * 2f) / 2f;
        float stepYaw = yawSlack > 8f ? 1f : 0.5f;
        int n = 2 * (int) Math.ceil(yawSlack / stepYaw);
        for (int k = 0; k <= n; k++) {
            float yaw = start + stepYaw * ((k & 1) == 0 ? k / 2 : -(k + 1) / 2);
            if (wrap(yaw - lo) < 0 || wrap(hi - yaw) < 0) continue;
            double yawCost = Math.abs(wrap(yaw - curYaw));
            if (best != null && yawCost >= best.cost()) {
                if (k > 2) break; // further out only costs more
                continue;
            }
            for (float pitch = 40f; pitch <= 90f; pitch += 0.5f) {
                double cost = yawCost + Math.abs(pitch - curPitch);
                if (best != null && cost >= best.cost()) continue;
                if (!fills(g, ex, ey, ez, yaw, pitch, reach, cx, cy, cz)) continue;
                // a hand's wobble shouldn't knock it onto another face
                int ok = 0;
                if (fills(g, ex, ey, ez, yaw + WOBBLE, pitch, reach, cx, cy, cz)) ok++;
                if (fills(g, ex, ey, ez, yaw - WOBBLE, pitch, reach, cx, cy, cz)) ok++;
                if (fills(g, ex, ey, ez, yaw, Math.min(90f, pitch + WOBBLE), reach, cx, cy, cz)) ok++;
                if (fills(g, ex, ey, ez, yaw, pitch - WOBBLE, reach, cx, cy, cz)) ok++;
                cost += (4 - ok) * 3;
                if (best == null || cost < best.cost()) {
                    int[] h = raycast(g, ex, ey, ez, yaw, pitch, reach);
                    best = new Click(h[0], h[1], h[2], h[3], cx, cy, cz, yaw, pitch, cost);
                }
            }
        }
        return best;
    }

    /** Whether a ray at these angles lands on a side or top face whose block would fill (cx, cy, cz). */
    static boolean fills(Grid g, double ex, double ey, double ez, float yaw, float pitch, double reach, int cx, int cy, int cz) {
        int[] h = raycast(g, ex, ey, ez, yaw, pitch, reach);
        if (h == null || h[3] == 0) return false;
        return h[0] + DX[h[3]] == cx && h[1] + DY[h[3]] == cy && h[2] + DZ[h[3]] == cz;
    }

    /** Whether a player with feet at (x, y, z) overlaps cell (cx, cy, cz) (a block there would be refused). */
    public static boolean bodyIn(double x, double y, double z, int cx, int cy, int cz) {
        return x + HALF > cx && x - HALF < cx + 1 && z + HALF > cz && z - HALF < cz + 1 && y < cy + 1 && y + HEIGHT > cy;
    }

    /** Whether feet at (x, z) over level {@code level} (the block row whose top is at level + 1) have a block under them. */
    public static boolean supported(Grid g, double x, double z, int level) {
        int x0 = (int) Math.floor(x - HALF + 1e-6), x1 = (int) Math.floor(x + HALF - 1e-6);
        int z0 = (int) Math.floor(z - HALF + 1e-6), z1 = (int) Math.floor(z + HALF - 1e-6);
        for (int i = x0; i <= x1; i++) for (int k = z0; k <= z1; k++) if (g.solid(i, level, k)) return true;
        return false;
    }

    /**
     * The cells at {@code level} under feet at (x, z) that are empty, the one under the middle of
     * you first (then the others by how much of you is over them), as {x, z} pairs.
     */
    public static int[][] cellsUnder(Grid g, double x, double z, int level) {
        int x0 = (int) Math.floor(x - HALF + 1e-6), x1 = (int) Math.floor(x + HALF - 1e-6);
        int z0 = (int) Math.floor(z - HALF + 1e-6), z1 = (int) Math.floor(z + HALF - 1e-6);
        int n = 0;
        int[][] tmp = new int[4][];
        double[] area = new double[4];
        for (int i = x0; i <= x1; i++) {
            for (int k = z0; k <= z1; k++) {
                if (g.solid(i, level, k)) continue;
                double ox = Math.min(x + HALF, i + 1) - Math.max(x - HALF, i), oz = Math.min(z + HALF, k + 1) - Math.max(z - HALF, k);
                tmp[n] = new int[]{i, k};
                area[n++] = Math.max(0, ox) * Math.max(0, oz);
            }
        }
        int[][] out = new int[n][];
        boolean[] used = new boolean[n];
        for (int o = 0; o < n; o++) {
            int bi = -1;
            for (int q = 0; q < n; q++) if (!used[q] && (bi < 0 || area[q] > area[bi])) bi = q;
            used[bi] = true;
            out[o] = tmp[bi];
        }
        return out;
    }

    // ------------------------------------------------------------------ the planner

    /** What the planner keeps between ticks. */
    public static final class Plan {
        /** The way the bridge goes (a unit vector along one of 8 directions) and a point on its line. */
        public double dirX, dirZ, lineX, lineZ;
        /** Look this many degrees off straight back (the classic S+D god bridge: 45, side by sign). */
        public float lookOff;
        /** The camera yaw you're steering with (the aim stays near it), or NaN to use back + lookOff. */
        public float steerYaw = Float.NaN;
        /** The block row you last stood on (its top at groundLevel + 1). */
        public int groundLevel;
        public boolean stepping;
        /** Climb when you jump high enough; sneak for a tick rather than step off with nothing placed. */
        public boolean climb = true, safety = true;
        /**
         * Climbing, until the block you'll come down on is there: above this speed along the bridge
         * push back, above the coast speed let go of the keys (a slower camera wants these lower).
         */
        public double climbBrake = 0.16, climbCoast = 0.08;
        /** How far (degrees) the aim may stray from the base yaw: small keeps the camera steady (pitch nods only). */
        public float yawSlack = 6f;
        /** How far the camera turns in one tick at the aim speed (degrees). */
        public float turnPerTick = 8.5f;

        /** Braking for a camera turning at {@code aimSpeed} (the pace Rotator takes): slower cameras land climbs closer. */
        public void aimSpeed(double aimSpeed) {
            climbBrake = 0.08 + 0.08 * Math.max(0, Math.min(1, (aimSpeed - 60) / 30));
            climbCoast = climbBrake / 2;
            turnPerTick = (float) (aimSpeed / 20.0 * 0.9);
        }

        public Plan(double dirX, double dirZ, double lineX, double lineZ, float lookOff, int groundLevel) {
            double l = Math.sqrt(dirX * dirX + dirZ * dirZ);
            this.dirX = dirX / l;
            this.dirZ = dirZ / l;
            this.lineX = lineX;
            this.lineZ = lineZ;
            this.lookOff = lookOff;
            this.groundLevel = groundLevel;
            // a diagonal bridge is a staircase: its blocks go on two different sides, so the aim
            // needs a little more room to swing than along an axis
            if (Math.abs(this.dirX) > 0.1 && Math.abs(this.dirZ) > 0.1) yawSlack = 22f;
        }

        /**
         * A plan from where you start: along an axis the line runs through the middle of the
         * block row; diagonally it runs between the two rows of the staircase of blocks a diagonal
         * bridge is (each block touches the next by a side), on whichever side you're nearer.
         */
        public static Plan start(int dirX, int dirZ, double x, double z, int cellX, int cellZ, float lookOff, int level) {
            double cx = cellX + 0.5, cz = cellZ + 0.5;
            if (dirX != 0 && dirZ != 0) {
                double ox = -dirZ * 0.25, oz = dirX * 0.25;
                double side = (x - cx) * ox + (z - cz) * oz;
                if (side < 0) {
                    ox = -ox;
                    oz = -oz;
                }
                return new Plan(dirX, dirZ, cx + ox, cz + oz, lookOff, level);
            }
            return new Plan(dirX, dirZ, cx, cz, lookOff, level);
        }

        public float backYaw() { return (float) Math.toDegrees(Math.atan2(-dirZ, -dirX)) - 90f; }
    }

    /** The player this tick. */
    public static final class Body {
        public double x, y, z, vx, vy, vz, eyeH = 1.62;
        public boolean onGround, jumpHeld;
        public float yaw, pitch;
    }

    /** The planner's answer for this tick. */
    public static final class Step {
        public boolean fwd, back, left, right, sneak;
        /** Where to turn the camera for next tick (aim false: leave it). */
        public boolean aim;
        public float yaw, pitch;
        /** Cells a click may fill this tick (x, y, z triples), most needed first. */
        public int[] cells = new int[0];
        public int level;
        /** Which coming tick the aim is for (1 = next), or -1. */
        public int aimTick = -1;
        public String status = "";
    }

    /** Keys for world direction (wx, wz) from yaw: the closest of the eight W/A/S/D combinations. */
    static boolean[] keysFor(double wx, double wz, float yaw) {
        if (wx * wx + wz * wz < 1e-6) return new boolean[4];
        float wishYaw = (float) Math.toDegrees(Math.atan2(wz, wx)) - 90f;
        float rel = wrap(wishYaw - yaw);
        boolean f = Math.abs(rel) < 67.5f, b = Math.abs(rel) > 112.5f;
        boolean l = rel < -22.5f && rel > -157.5f, r = rel > 22.5f && rel < 157.5f;
        return new boolean[]{f, b, l, r};
    }

    /** The world direction (unit) keys {W, S, A, D} push you, from yaw. */
    public static double[] keyDirPublic(boolean[] k, float yaw) { return keyDir(k, yaw); }

    /** The world direction (unit) those keys push you, from yaw. */
    static double[] keyDir(boolean[] k, float yaw) {
        double fw = (k[0] ? 1 : 0) - (k[1] ? 1 : 0), st = (k[2] ? 1 : 0) - (k[3] ? 1 : 0); // left is +strafe in vanilla
        if (fw == 0 && st == 0) return new double[]{0, 0};
        double yr = Math.toRadians(yaw), sin = Math.sin(yr), cos = Math.cos(yr);
        // vanilla: x = strafe*cos - forward*sin, z = forward*cos + strafe*sin
        double x = st * cos - fw * sin, z = fw * cos + st * sin, l = Math.sqrt(x * x + z * z);
        return new double[]{x / l, z / l};
    }

    /** Predicted feet positions for the next {@code n} ticks (index 0 = now), pushing along (ax, az). */
    static double[][] predict(Grid g, Body b, double ax, double az, double accelGround, int level, int n) {
        double[][] out = new double[n + 1][];
        double x = b.x, y = b.y, z = b.z, vx = b.vx, vy = b.vy, vz = b.vz;
        boolean ground = b.onGround;
        out[0] = new double[]{x, y, z, ground ? 1 : 0};
        for (int t = 1; t <= n; t++) {
            if (ground && b.jumpHeld) {
                vy = JUMP;
                ground = false;
            }
            double a = ground ? accelGround : 0.02;
            vx += ax * a;
            vz += az * a;
            if (!ground) {
                // vanilla moves vertically first: you land on what's under you before this tick's step sideways
                double ny = y + vy;
                if (ny <= level + 1 && vy < 0 && y >= level + 1 - 1e-6 && supported(g, x, z, level)) {
                    ny = level + 1;
                    vy = 0;
                    ground = true;
                } else vy = (vy - 0.08) * 0.98;
                y = ny;
                x += vx;
                z += vz;
            } else if (!supported(g, x + vx, z + vz, level)) {
                x += vx;
                z += vz;
                ground = false; // walked off: falling from here
                vy = -0.0784;
            } else {
                x += vx;
                z += vz;
            }
            double keep = ground ? 0.546 : 0.91;
            vx *= keep;
            vz *= keep;
            out[t] = new double[]{x, y, z, ground ? 1 : 0};
        }
        return out;
    }

    static final double JUMP = 0.42;

    /** How much higher feet going up at {@code vy} still rise. */
    static double rise(double vy) {
        double h = 0;
        while (vy > 0) {
            h += vy;
            vy = (vy - 0.08) * 0.98;
        }
        return h;
    }

    /**
     * One tick of bridging: which keys, where the camera goes for next tick, and which cells a click
     * now may fill.
     * <ul>
     *   <li><b>Level</b>: the row you stand on; jumping high enough to clear a block (your feet going
     *   past one block above it), the row above it, so the bridge climbs.</li>
     *   <li><b>Needed cells</b>: where your feet will be over nothing in the next few ticks (or,
     *   climbing, the cells under you), then the next cells along the way to keep ahead.</li>
     *   <li><b>Aim</b>: for the most needed cell that can be clicked from where your eyes will be next
     *   tick, the face (below it or beside it) and point on it that needs the smallest turn, the yaw
     *   kept near looking back along the bridge so the keys stay the same; if none can be clicked yet,
     *   the pose for a tick or two later.</li>
     *   <li><b>Keys</b>: whichever W/A/S/D combination pushes you closest to along the bridge (and back
     *   onto its line) from that yaw; sneak for a tick if you'd step off with nothing placed.</li>
     * </ul>
     */
    public static Step plan(Grid g, Plan pl, Body b, boolean clickedNow, double reach) {
        Step st = new Step();
        if (b.onGround) {
            pl.groundLevel = (int) Math.floor(b.y + 1e-3) - 1;
            pl.stepping = false;
        }
        int level = pl.groundLevel;
        if (pl.climb && !b.onGround && b.vy > 0 && b.y + rise(b.vy) >= pl.groundLevel + 2 - 1e-3) pl.stepping = true;
        if (pl.stepping) level = pl.groundLevel + 1;
        st.level = level;

        // the way to go: along the bridge, eased back onto its line
        double px = -pl.dirZ, pz = pl.dirX; // across the bridge
        double off = (b.x - pl.lineX) * px + (b.z - pl.lineZ) * pz;
        double corr = Math.max(-0.3, Math.min(0.3, -off * 0.9));
        double wx = pl.dirX + px * corr, wz = pl.dirZ + pz * corr, wl = Math.sqrt(wx * wx + wz * wz);
        wx /= wl;
        wz /= wl;
        float baseYaw = Float.isNaN(pl.steerYaw) ? pl.backYaw() + pl.lookOff : pl.steerYaw;

        // predict with the keys the current look gives (the camera moves only a little per tick)
        boolean[] k = keysFor(wx, wz, b.yaw);
        double[] kd = keyDir(k, b.yaw);
        // steer like a hand on the mouse: the yaw that walks these keys straight along the wish
        // direction (back onto the line), kept close to the base so the camera barely moves
        float steer = b.yaw;
        if (kd[0] != 0 || kd[1] != 0) {
            float err = wrap((float) (Math.toDegrees(Math.atan2(wz, wx)) - Math.toDegrees(Math.atan2(kd[1], kd[0]))));
            steer = baseYaw + Math.max(-pl.yawSlack, Math.min(pl.yawSlack, wrap(b.yaw + err - baseYaw)));
        }
        double accel = (k[0] || k[1]) && (k[2] || k[3]) ? 0.1 : 0.098;
        double[][] path = predict(g, b, kd[0], kd[1], accel, level, 10);

        // ---- which cells: the ones you'll need under you, most needed first, each followed by the
        // cells that let it be placed at all (a chain back to a block that's there: going
        // diagonally, the block beside it; climbing, the block under it)
        java.util.List<int[]> need = new java.util.ArrayList<>();
        int needAt = -1;
        if (pl.stepping) {
            // climbing: where you'll come down at the new row
            int land = path.length - 1;
            for (int t = 1; t < path.length; t++) {
                if (path[t][1] <= level + 1 + 1e-6) {
                    land = t;
                    break;
                }
            }
            if (!supported(g, path[land][0], path[land][2], level)) {
                needAt = land;
                for (int[] c : cellsUnder(g, path[land][0], path[land][2], level)) addCell(need, c[0], level, c[1]);
            }
            // and the cells under you on the way there (any of them can carry you)
            for (int t = 1; t < land; t++) for (int[] c : cellsUnder(g, path[t][0], path[t][2], level)) addCell(need, c[0], level, c[1]);
        } else {
            for (int t = 0; t <= 8; t++) {
                if (!supported(g, path[t][0], path[t][2], level)) {
                    needAt = t;
                    for (int[] c : cellsUnder(g, path[t][0], path[t][2], level)) addCell(need, c[0], level, c[1]);
                    break;
                }
            }
        }
        // keep ahead: the next cells along the way
        for (double ahead = 0.6; ahead <= 1.8; ahead += 0.6) {
            double ax = b.x + pl.dirX * ahead, az = b.z + pl.dirZ * ahead;
            for (int[] c : cellsUnder(g, ax, az, level)) addCell(need, c[0], level, c[1]);
        }
        java.util.List<int[]> cells = new java.util.ArrayList<>();
        for (int[] c : need) {
            addCell(cells, c[0], c[1], c[2]);
            java.util.List<int[]> ch = chain(g, pl, c[0], c[1], c[2]);
            for (int i = ch.size() - 2; i >= 0; i--) addCell(cells, ch.get(i)[0], ch.get(i)[1], ch.get(i)[2]);
        }
        st.cells = new int[cells.size() * 3];
        for (int i = 0; i < cells.size(); i++) System.arraycopy(cells.get(i), 0, st.cells, i * 3, 3);

        // ---- the camera, for next tick (or a little later if nothing can be clicked from there yet).
        // Steady: the yaw stays near the base (pitch nods do the work), and only an aim the camera
        // can reach in time counts: the earliest tick it can, so the clicks come in a rhythm.
        Click aim = null;
        int aimAt = -1;
        for (int t = 1; t <= 3 && aim == null; t++) {
            double[] at = path[Math.min(t, path.length - 1)];
            for (int i = 0; i < cells.size() && aim == null; i++) {
                int[] c = cells.get(i);
                if (bodyIn(at[0], at[1], at[2], c[0], c[1], c[2])) continue; // you'd be in the way of it then
                Click cl = aimSteady(g, at[0], at[1] + 1.62, at[2], c[0], c[1], c[2], steer, b.pitch, baseYaw, pl.yawSlack, reach);
                if (cl == null) continue;
                double turn = Math.abs(wrap(cl.yaw() - b.yaw)) + Math.abs(cl.pitch() - b.pitch);
                if (turn <= pl.turnPerTick * t + 0.5) {
                    aim = cl;
                    aimAt = t;
                }
            }
        }
        // walking off this tick with nothing placed: hold on (sneak) for a tick, but only if no
        // click is on its way next tick that would put the block there in time
        boolean sneakNext = false;
        if (pl.safety && b.onGround && !clickedNow && needAt >= 0 && needAt <= 1) sneakNext = true;
        if (aim != null) {
            st.aim = true;
            st.yaw = aim.yaw();
            st.pitch = aim.pitch();
        } else {
            // nothing to click yet: keep the camera where it is (steady), back to a bridging pitch if it's high
            st.aim = b.pitch < 70f || Math.abs(wrap(steer - b.yaw)) > 0.4f;
            st.yaw = steer;
            st.pitch = Math.max(b.pitch, 78f);
        }
        if (aim == null && needAt >= 0 && needAt <= 3) {
            // nothing reachable with a steady camera in time (you drifted, a corner, a gap): a wider
            // turn this once rather than sneaking at the edge
            for (int t = 1; t <= 3 && aim == null; t++) {
                double[] at = path[Math.min(t, path.length - 1)];
                for (int i = 0; i < cells.size() && aim == null; i++) {
                    int[] c = cells.get(i);
                    if (bodyIn(at[0], at[1], at[2], c[0], c[1], c[2])) continue;
                    aim = aimFor(g, at[0], at[1] + 1.62, at[2], c[0], c[1], c[2], b.yaw, b.pitch, baseYaw, 80f, reach);
                    if (aim != null) aimAt = t;
                }
            }
            if (aim != null) {
                st.aim = true;
                st.yaw = aim.yaw();
                st.pitch = aim.pitch();
            }
        }
        st.aimTick = aimAt;

        // ---- keys: this tick's move uses the camera as it is now (it turns between ticks).
        // Climbing, until there's a block where you'll come down, ease off so you come down
        // sooner (closer to the blocks there are): coast, or push back if you're going fast.
        if (pl.stepping && !b.onGround && needAt >= 0) {
            double along = b.vx * pl.dirX + b.vz * pl.dirZ;
            if (along > pl.climbBrake) k = keysFor(-wx, -wz, b.yaw);
            else if (along > pl.climbCoast) k = new boolean[4];
        }
        if (!pl.stepping && b.onGround && Math.abs(off) > 0.1 && (k[0] || k[1]) && !(k[2] || k[3])) {
            // drifting off the line: a touch of strafe back towards it (the keys alone only move in 8 directions)
            boolean[] side = keysFor(-px * Math.signum(off), -pz * Math.signum(off), b.yaw);
            k = new boolean[]{k[0], k[1], side[2], side[3]};
        }
        st.fwd = k[0];
        st.back = k[1];
        st.left = k[2];
        st.right = k[3];
        st.sneak = sneakNext;
        st.status = pl.stepping ? "climbing" : needAt >= 0 ? "bridging" : "walking";
        return st;
    }

    /** Whether a block could go in empty cell (x, y, z) now: one is there below it or beside it. */
    public static boolean placeable(Grid g, int x, int y, int z) {
        for (int f = 1; f < 6; f++) if (g.solid(x - DX[f], y - DY[f], z - DZ[f])) return true;
        return false;
    }

    /**
     * The cells to place, in order, so that a block can go in empty cell (cx, cy, cz): a short path
     * of empty cells (beside or below each other) from one that's placeable now to the cell itself
     * (last). Shortest first, then the one keeping closest to the bridge's line and level. Just the
     * cell if it's placeable already; empty if it's out of reach of any block within a few cells.
     */
    static java.util.List<int[]> chain(Grid g, Plan pl, int cx, int cy, int cz) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        if (placeable(g, cx, cy, cz)) {
            out.add(new int[]{cx, cy, cz});
            return out;
        }
        final int R = 3, W = 2 * R + 1, H = 3;
        double[] cost = new double[W * W * H];
        int[] prev = new int[W * W * H];
        java.util.Arrays.fill(cost, Double.MAX_VALUE);
        java.util.Arrays.fill(prev, -1);
        boolean[] done = new boolean[W * W * H];
        int start = idx(R, R, H - 1, W);
        cost[start] = 0;
        double px = -pl.dirZ, pz = pl.dirX;
        while (true) {
            int u = -1;
            for (int i = 0; i < cost.length; i++) if (!done[i] && cost[i] < Double.MAX_VALUE && (u < 0 || cost[i] < cost[u])) u = i;
            if (u < 0) return out;
            done[u] = true;
            int ux = u % W, uz = (u / W) % W, uy = u / (W * W);
            int x = cx + ux - R, z = cz + uz - R, y = cy + uy - (H - 1);
            if (u != start && placeable(g, x, y, z)) {
                for (int v = u; v >= 0; v = prev[v]) out.add(new int[]{cx + v % W - R, cy + v / (W * W) - (H - 1), cz + (v / W) % W - R});
                return out;
            }
            for (int f = 1; f < 6; f++) {
                // the cell whose face f would carry u: below it, or beside it
                int nx = ux - DX[f], ny = uy - DY[f], nz = uz - DZ[f];
                if (nx < 0 || nz < 0 || ny < 0 || nx >= W || nz >= W || ny >= H) continue;
                int wx = cx + nx - R, wy = cy + ny - (H - 1), wz = cz + nz - R;
                if (g.solid(wx, wy, wz)) continue;
                int v = idx(nx, nz, ny, W);
                double lat = Math.abs((wx + 0.5 - pl.lineX) * px + (wz + 0.5 - pl.lineZ) * pz);
                double c = cost[u] + 1 + lat * 0.25 + (wy < cy ? 0.6 : 0);
                if (c < cost[v]) {
                    cost[v] = c;
                    prev[v] = u;
                }
            }
        }
    }

    private static int idx(int x, int z, int y, int w) { return x + z * w + y * w * w; }

    private static void addCell(java.util.List<int[]> cells, int x, int y, int z) {
        for (int[] c : cells) if (c[0] == x && c[1] == y && c[2] == z) return;
        cells.add(new int[]{x, y, z});
    }

    /** The cell a click on block (x, y, z)'s face fills. */
    public static int[] filled(int x, int y, int z, int face) { return new int[]{x + DX[face], y + DY[face], z + DZ[face]}; }

    /** Whether {@code cells} (triples) contains (x, y, z). */
    public static boolean has(int[] cells, int x, int y, int z) {
        for (int i = 0; i + 2 < cells.length; i += 3) if (cells[i] == x && cells[i + 1] == y && cells[i + 2] == z) return true;
        return false;
    }
}
