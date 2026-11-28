package dev.wraith.combat;

/**
 * Vanilla 1.21.4's explosion and damage formulas as plain numbers, with no game objects, so they
 * can be checked offline against the game's own values. {@link ExplosionDamage} feeds these from
 * the world (exposure raycasts, armour, enchantments).
 * <ul>
 *   <li><b>Blast</b>: d = distance from the feet to the centre / (2 &middot; power); e = (1 - d) &middot;
 *   exposure; raw = (e&sup2; + e) / 2 &middot; 7 &middot; 2power + 1 (so anyone in range takes at least 1).</li>
 *   <li><b>Difficulty</b> (explosions always scale, before armour): easy min(d/2 + 1, d), hard &times;1.5.</li>
 *   <li><b>Armour</b>: g = clamp(armour - dmg / (2 + toughness / 4), armour &middot; 0.2, 20); &times;(1 - g/25).</li>
 *   <li><b>Resistance</b>: &times;(25 - 5(level))/25. <b>Protection</b>: EPF (Protection 1, Blast
 *   Protection 2 per level) capped at 20; &times;(1 - EPF/25). Then absorption, then health.</li>
 *   <li><b>Immunity</b>: for 10 ticks after a hit a weaker hit does nothing and a stronger one only
 *   its excess (compared before armour).</li>
 *   <li><b>Knockback</b>: speed (1 - d) &middot; exposure &middot; (1 - explosion knockback resistance), from
 *   the centre towards the eyes. Blast Protection is 15% per level, per piece.</li>
 *   <li><b>Totem</b>: a pop leaves 1 health and Absorption II (8).</li>
 * </ul>
 */
public final class BlastMath {
    private BlastMath() {}

    public static final float CRYSTAL = 6f, ANCHOR = 5f;
    public static final float POP_HEALTH = 1f, POP_ABSORPTION = 8f;
    public static final int IMMUNITY = 10;

    private static float clamp(float v, float lo, float hi) { return v < lo ? lo : Math.min(v, hi); }

    /** Raw blast damage (before difficulty and armour); 0 when the feet are out of the blast's reach. */
    public static float raw(double distance, float exposure, float power) {
        double q = power * 2.0;
        double d = distance / q;
        if (d > 1.0 || power <= 0f) return 0f;
        double e = (1.0 - d) * exposure;
        return (float) ((e * e + e) / 2.0 * 7.0 * q + 1.0);
    }

    /** Difficulty scaling explosions get. {@code difficulty}: 0 peaceful, 1 easy, 2 normal, 3 hard. */
    public static float scale(float dmg, int difficulty) {
        if (dmg <= 0f) return 0f;
        return switch (difficulty) {
            case 0 -> 0f;
            case 1 -> Math.min(dmg / 2f + 1f, dmg);
            case 3 -> dmg * 1.5f;
            default -> dmg;
        };
    }

    /** Armour points and toughness (vanilla DamageUtil.getDamageLeft). */
    public static float armour(float dmg, float armor, float tough) {
        if (dmg <= 0f) return 0f;
        float f = 2f + tough / 4f;
        float g = clamp(armor - dmg / f, armor * 0.2f, 20f);
        return dmg * (1f - g / 25f);
    }

    /** Resistance at {@code amplifier} (0 = level I); -1 for none. */
    public static float resistance(float dmg, int amplifier) {
        if (amplifier < 0 || dmg <= 0f) return Math.max(0f, dmg);
        int i = (amplifier + 1) * 5;
        return Math.max(dmg * (25 - i) / 25f, 0f);
    }

    /** Protection enchantments: {@code epf} points, capped at 20. */
    public static float protection(float dmg, float epf) {
        if (epf <= 0f || dmg <= 0f) return Math.max(0f, dmg);
        return dmg * (1f - clamp(epf, 0f, 20f) / 25f);
    }

    /** Everything after difficulty scaling, in vanilla's order: armour, Resistance, enchantments. */
    public static float reduce(float scaled, float armor, float tough, int resistanceAmp, float epf) {
        if (scaled <= 0f) return 0f;
        float d = armour(scaled, armor, tough);
        d = resistance(d, resistanceAmp);
        return protection(d, epf);
    }

    /** What a hit of {@code raw} takes inside damage immunity whose last hit was {@code last}. */
    public static float excess(float raw, float last) { return Math.max(0f, raw - last); }

    /** Knockback speed an explosion gives (direction: from the centre towards the eyes). */
    public static double knock(double distance, float exposure, float power, float kbResistance) {
        double d = distance / (power * 2.0);
        if (d > 1.0 || power <= 0f) return 0.0;
        return (1.0 - d) * exposure * (1.0 - clamp(kbResistance, 0f, 1f));
    }

    /** Health plus absorption right after a totem pop (before Regeneration's first heal). */
    public static float afterPop() { return POP_HEALTH + POP_ABSORPTION; }

    /**
     * The smallest raw (scaled) blast that takes at least {@code need} through this armour, by
     * bisection (the reduction is monotonic in the raw damage). Infinity if even 200 can't.
     */
    public static float rawNeeded(float need, float armor, float tough, int resistanceAmp, float epf) {
        if (need <= 0f) return 0f;
        float lo = 0f, hi = 200f;
        if (reduce(hi, armor, tough, resistanceAmp, epf) < need) return Float.POSITIVE_INFINITY;
        for (int i = 0; i < 40; i++) {
            float mid = (lo + hi) / 2f;
            if (reduce(mid, armor, tough, resistanceAmp, epf) >= need) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    /**
     * One tick of a player's motion with nothing pressed, after the move: blocked axes stop,
     * gravity 0.08 then drag 0.98 vertically, and friction horizontally (0.91 in the air, the
     * block's slipperiness &times; 0.91 on the ground). Returns {vx, vy, vz}.
     */
    public static double[] step(double vx, double vy, double vz, boolean hitX, boolean hitY, boolean hitZ, float slip) {
        double g = slip * 0.91;
        double nx = hitX ? 0 : vx, ny = hitY ? 0 : vy, nz = hitZ ? 0 : vz;
        return new double[]{nx * g, (ny - 0.08) * 0.98, nz * g};
    }

    /**
     * A melee hit's knockback (vanilla takeKnockback(0.4) away from the attacker), for a victim
     * whose velocity the server holds as ~0. {@code dx, dz}: attacker minus victim. Returns {vx, vy, vz}.
     */
    public static double[] meleeKnock(double dx, double dz, boolean onGround, float kbResistance) {
        return meleeKnock(dx, dz, onGround, kbResistance, Double.NaN);
    }

    /**
     * Same, plus a sprinting, charged hit's extra knockback ({@code sprintYaw}: your yaw in degrees,
     * NaN for none): vanilla's second takeKnockback(0.5) along where you face, halving what the first
     * gave.
     */
    public static double[] meleeKnock(double dx, double dz, boolean onGround, float kbResistance, double sprintYaw) {
        double res = 1.0 - clamp(kbResistance, 0f, 1f);
        double s = 0.4 * res;
        if (s <= 0) return new double[]{0, 0, 0};
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-4) {
            dx = 1;
            dz = 0;
            len = 1;
        }
        double vx = -dx / len * s, vy = onGround ? Math.min(0.4, s) : 0.0, vz = -dz / len * s;
        if (!Double.isNaN(sprintYaw)) {
            double s2 = 0.5 * res, r = Math.toRadians(sprintYaw);
            double kx = Math.sin(r), kz = -Math.cos(r); // takeKnockback(0.5, sin(yaw), -cos(yaw)): pushed the way you face
            double kl = Math.sqrt(kx * kx + kz * kz);
            vx = vx / 2 - kx / kl * s2;
            vz = vz / 2 - kz / kl * s2;
            if (onGround) vy = Math.min(0.4, vy / 2 + s2);
        }
        return new double[]{vx, vy, vz};
    }
}
