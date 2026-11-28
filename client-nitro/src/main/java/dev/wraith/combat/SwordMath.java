package dev.wraith.combat;

/**
 * Vanilla 1.21.4's sword-fight mechanics as plain numbers (no game objects), so Sword Bot's
 * timing can be checked offline:
 * <ul>
 *   <li><b>Charge</b>: (ticks since the last swing or item change + 0.5) / (20 / attack speed),
 *   capped at 1. A sword (attack speed 1.6) takes 12.5 ticks, an axe (1.0) 20.</li>
 *   <li><b>Movement</b>: on the ground each tick adds the input (0.1 walking, 0.13 sprinting,
 *   0.98 of that for one key, the full amount for a diagonal), moves, then keeps 0.546 of the
 *   speed (slipperiness 0.6 &times; 0.91). In the air it adds 0.02 (0.026 sprinting) and keeps
 *   0.91; vertically (vy - 0.08) &times; 0.98. A jump sets vy to 0.42 and, sprinting, adds 0.2
 *   along where you face. Steady speeds: walking 0.216 blocks/tick, sprinting 0.281.</li>
 *   <li><b>Crits</b>: a hit at more than 90% charge, falling (fall distance above 0, so the move
 *   before it went down), off the ground, and not sprinting as the server sees it. After a jump on
 *   flat ground that's the ticks 7 to 11 after the jump tick.</li>
 *   <li><b>Sprint as the server sees it</b>: a knockback hit (sprinting, over 90% charge) turns it
 *   off on the server, and the client only tells the server you sprint again when its own sprint
 *   flag goes off and back on (a W-tap). Holding sprint through a combo keeps you fast on your
 *   screen while every hit after the first lands as a non-sprint hit: no extra knockback, and a
 *   crit whenever you're falling.</li>
 *   <li><b>Knockback</b> (melee): 0.4 away from the attacker on a new damage window, plus 0.5 along
 *   the attacker's facing for a sprint hit (halving the first), less the netherite's 10% per piece;
 *   on the ground vy = min(0.4, vy/2 + strength). The attacker keeps 0.6 of their speed after a
 *   knockback hit. See {@link BlastMath#meleeKnock}.</li>
 * </ul>
 */
public final class SwordMath {
    private SwordMath() {}

    public static final double GROUND_KEEP = 0.546, AIR_KEEP = 0.91;
    public static final double WALK = 0.1, SPRINT = 0.13, AIR = 0.02, AIR_SPRINT = 0.026;
    public static final double ONE_KEY = 0.98;
    public static final double JUMP_VY = 0.42, SPRINT_JUMP = 0.2;
    public static final double GRAVITY = 0.08, DRAG = 0.98;
    /** Horizontal distance between centres at which reach (3, eye to hitbox) just covers them, level ground. */
    public static final double HALF_WIDTH = 0.3;

    // ------------------------------------------------------------------ charge

    /** Ticks a full charge takes at {@code attackSpeed} (vanilla 20 / speed). */
    public static float fullTicks(double attackSpeed) { return (float) (20.0 / Math.max(0.01, attackSpeed)); }

    /** Charge {@code ticksSince} ticks after the last swing (vanilla's baseTime 0.5). */
    public static float charge(int ticksSince, float fullTicks) {
        return Math.min(1f, Math.max(0f, (ticksSince + 0.5f) / fullTicks));
    }

    /** Ticks from now until the charge reaches {@code want}, from charge {@code now} (0 if already there). */
    public static int ticksUntil(float now, float want, float fullTicks) {
        if (now >= want - 1e-4f) return 0;
        return (int) Math.ceil((want - now) * fullTicks - 1e-4f);
    }

    /** Damage multiplier of a hit at charge {@code c}: (0.2 + 0.8 c&sup2;) for the base, crits 1.5x. */
    public static float damageScale(float c, boolean crit) {
        float s = 0.2f + c * c * 0.8f;
        return crit ? s * 1.5f : s;
    }

    // ------------------------------------------------------------------ jumps and crits

    /**
     * After a jump on the ground (vy = 0.42) onto ground {@code drop} blocks lower (0 = flat): the
     * first and last tick (the jump tick is 0) at whose start a hit crits, or null if it never
     * falls before landing. A hit at the start of tick n sees the moves of ticks 0..n-1.
     */
    public static int[] critWindow(double drop) {
        double y = 0, vy = JUMP_VY, fall = 0;
        int first = -1;
        for (int n = 1; n <= 40; n++) {
            // the move of tick n-1
            y += vy;
            if (vy < 0) fall -= vy;
            vy = (vy - GRAVITY) * DRAG;
            if (y <= -drop) return first < 0 ? null : new int[]{first, n - 1}; // landed during that move
            if (fall > 0 && first < 0) first = n;
        }
        return first < 0 ? null : new int[]{first, 40};
    }

    /** Ticks from now until a jump's fall starts counting for crits, for vertical speed {@code vy} now (in the air). */
    public static int ticksToCrit(double vy, double fallDistance) {
        if (fallDistance > 0 && vy <= 0) return 0;
        int n = 0;
        while (n < 40) {
            n++;
            if (vy < 0) return n; // the move this tick goes down: crits from the next tick
            vy = (vy - GRAVITY) * DRAG;
        }
        return 40;
    }

    // ------------------------------------------------------------------ knockback flight

    /**
     * How far a target knocked with horizontal speed {@code h} and vertical {@code vy} (on the
     * ground) has travelled after each tick, with them holding a key against it ({@code resist}:
     * their own air acceleration back towards you, 0 for none). Lands on flat ground; then ground
     * friction. Returns distances for ticks 1..n.
     */
    public static double[] knockTravel(double h, double vy, double resist, int n) {
        double[] out = new double[n];
        double x = 0, y = 0;
        boolean air = true;
        for (int t = 0; t < n; t++) {
            x += h;
            if (air) {
                y += vy;
                vy = (vy - GRAVITY) * DRAG;
                if (y <= 0) {
                    y = 0;
                    air = false;
                }
            }
            h = air ? (h - resist) * AIR_KEEP : (h - resist * 5) * GROUND_KEEP;
            if (!air && h < 0) h = 0; // they stop, then walk back in: the planner takes it from there
            out[t] = x;
        }
        return out;
    }

    // ------------------------------------------------------------------ spacing

    /** Radial moves the planner chooses between. */
    public static final int BACK = -1, HOLD = 0, IN = 1;

    /** One fighter's motion along the line between you: speed towards the other (after friction), on the ground or not. */
    public static final class Mover {
        public double u;
        public boolean ground;

        public Mover(double u, boolean ground) {
            this.u = u;
            this.ground = ground;
        }

        /** One tick with radial input {@code move}; {@code radial} is how much of the input points along the line (1 straight, 0.71 strafing), {@code sprint} whether moving in sprints. @return the distance moved towards the other */
        double step(int move, double radial, boolean sprint) {
            double a;
            if (ground) a = move > 0 ? (sprint ? SPRINT : WALK) : move < 0 ? -WALK : 0;
            else a = move > 0 ? (sprint ? AIR_SPRINT : AIR) : move < 0 ? -AIR : 0;
            a *= radial >= 0.999 ? ONE_KEY : radial;
            double v = u + a;
            u = v * (ground ? GROUND_KEEP : AIR_KEEP);
            return v;
        }
    }

    /** What the spacing planner needs to know. Distances are horizontal, centre to centre. */
    public static final class SpacingInput {
        /** Distance now. */
        public double dist;
        /** Your speed towards them (after friction) and theirs towards you. */
        public double myU, theirU;
        public boolean myGround = true;
        /** What they'll settle to: their steady speed towards you (0.22 walking in, 0 standing, negative backing off). */
        public double theirSteady = 0.22;
        /** Whether your forward moves sprint, and how much of the input points at them (strafing makes it 0.71). */
        public boolean sprint = true;
        public double radial = 1.0;
        /** Ticks until your hit is ready (0 = now), and until theirs is. */
        public int myReady, theirReady;
        /** Their hit is a threat while ready: they face you and are a fighter. */
        public boolean theyThreaten = true;
        /** Where your hit reaches them (centre distance), and where theirs stops reaching you. */
        public double hitDist = 3.15, safeDist = 3.55;
        /** How much a free hit for them costs (the model's caution; 1 = as designed). */
        public double caution = 1.0;
        /** Too close (body blocking, they can't miss): stay further than this. */
        public double minDist = 1.6;
        public int horizon = 18;
    }

    /** The planner's answer: this tick's radial move, and when you'd be in reach (-1 if not within the horizon). */
    public record Spacing(int move, int arrive, double cost) {}

    /**
     * Plans this tick's move in or out so that you're in reach the tick your hit is ready, and out
     * of their reach until then whenever theirs is ready first. Tries every "move A for j ticks,
     * then move B" over the horizon, simulating both of you with vanilla's acceleration and
     * friction (they ease from their current speed to their steady one), and keeps the cheapest:
     * <ul>
     *   <li>being in their reach while their hit is ready and yours isn't costs the most,</li>
     *   <li>not being in reach when your hit is ready costs per tick of delay,</li>
     *   <li>ties go to the plan that's in reach soonest, then to the calmer move.</li>
     * </ul>
     */
    public static Spacing plan(SpacingInput in) {
        int[] moves = {IN, HOLD, BACK};
        int h = Math.max(4, in.horizon);
        Spacing best = null;
        for (int a : moves) {
            for (int b : moves) {
                for (int j = 1; j <= h; j++) {
                    if (a == b && j < h) continue; // the same move throughout: once is enough
                    Spacing s = simulate(in, a, b, j, h);
                    if (best == null || s.cost() < best.cost() - 1e-9
                            || (Math.abs(s.cost() - best.cost()) <= 1e-9 && tieBetter(s, best))) best = s;
                }
            }
        }
        return best;
    }

    private static boolean tieBetter(Spacing s, Spacing best) {
        if (s.arrive() >= 0 && (best.arrive() < 0 || s.arrive() < best.arrive())) return true;
        if (s.arrive() != best.arrive()) return false;
        return Math.abs(s.move()) < Math.abs(best.move()); // calmer
    }

    private static Spacing simulate(SpacingInput in, int a, int b, int j, int h) {
        Mover me = new Mover(in.myU, in.myGround);
        double them = in.theirU;
        double d = in.dist;
        double cost = 0;
        int arrive = d <= in.hitDist ? 0 : -1;
        boolean readyHit = in.myReady == 0 && d <= in.hitDist;
        if (readyHit) return new Spacing(HOLD, 0, -1000); // already in reach and ready: hit, don't move away
        for (int t = 1; t <= h; t++) {
            int move = t <= j ? a : b;
            d -= me.step(move, in.radial, in.sprint);
            d -= them;
            them += (in.theirSteady - them) * 0.35; // they settle to their own pace
            if (d < in.minDist) cost += (in.minDist - d) * 6; // inside their body: no room to aim, they can't miss
            boolean inReach = d <= in.hitDist;
            if (inReach && arrive < 0) arrive = t;
            boolean myHit = t >= in.myReady;
            boolean theirHit = in.theyThreaten && t >= in.theirReady;
            if (theirHit && !myHit && d < in.safeDist) cost += (in.safeDist - d) * 12 * in.caution; // a free hit for them
            if (myHit && !inReach) cost += 1.0 + (d - in.hitDist) * 2; // ready and nobody to hit
            if (myHit && inReach) break; // the hit goes out here
        }
        if (arrive < 0) cost += 25;
        return new Spacing(a, arrive, cost);
    }

    /**
     * Centre distance at which your reach (eye to their hitbox) is {@code reach}, for eye height
     * {@code dy} above their feet (within their body: purely horizontal).
     */
    public static double centreDistFor(double reach, double eyeAboveTheirFeet, double theirHeight) {
        double vy = eyeAboveTheirFeet < 0 ? -eyeAboveTheirFeet : eyeAboveTheirFeet > theirHeight ? eyeAboveTheirFeet - theirHeight : 0;
        double hz = reach * reach - vy * vy;
        return hz <= 0 ? HALF_WIDTH : Math.sqrt(hz) + HALF_WIDTH;
    }
}
