package dev.wraith.combat;

/**
 * Crystal Bot's judgement as plain numbers (no game objects), so it can be checked offline: what
 * a blast is worth given how the fight stands, and how hard to lean in.
 * <ul>
 *   <li>A kill (they'd die with no totem in hand) is worth everything; a pop is next (more during
 *   a double-pop chain, when they're at 1 health with absorption and re-toteming).</li>
 *   <li>Otherwise damage, plus a little when it leaves them one blast from dead.</li>
 *   <li>Minus what it costs you, weighed up when you have no totem in hand or few spares.</li>
 *   <li>Never a blast that kills you; a totem of yours only ever for a kill.</li>
 *   <li>Your thresholds (min damage, max self damage, ratio, keep health) are your settings,
 *   loosened when the fight favours you and tightened when it doesn't.</li>
 * </ul>
 */
public final class FightMath {
    private FightMath() {}

    public static final double KILL = 1000, POP = 170, CHAIN_POP = 240, SELF_POP = 150;
    /** The active model's weight on double-pop chains (Revenant hunts them). */
    public static double chainScale = 1.0;

    /** How the fight stands this tick, with the thresholds already scaled for it. */
    public record Stance(float theirHp, boolean theirTotem, float myHp, boolean myTotem, int mySpares,
                         float minDamage, float maxSelf, double ratio, float keepHealth, double selfWeight,
                         boolean goForKills, boolean popChain, float finisher) {}

    public static double lerp(double a, double b, double t) { return a + (b - a) * Math.max(0, Math.min(1, t)); }

    /** {@code lo} at aggression 0, 1 at 0.5 (your setting as it is), {@code hi} at 1. */
    public static double around(double lo, double hi, double agg) {
        return agg < 0.5 ? lerp(lo, 1.0, agg * 2) : lerp(1.0, hi, (agg - 0.5) * 2);
    }

    /**
     * How hard to lean in: 0 all defence, 1 all in. {@code playstyle}: 0 safe, 1 adaptive, 2 aggressive.
     * Up when they're low, have no totem in hand or just popped; down when you're low, have no totem
     * in hand, few spares, or could die to the next blast.
     */
    public static double aggression(int playstyle, float theirHp, float aggroHp, boolean theirTotem, boolean popChain,
                                    float myHp, float carefulHp, boolean myTotem, int mySpares, boolean lethalThreat) {
        return aggression(playstyle, theirHp, aggroHp, theirTotem, popChain, myHp, carefulHp, myTotem, mySpares, lethalThreat, 0);
    }

    /** Same, also leaning in a little once they've burnt through a few totems ({@code theirPops}). */
    public static double aggression(int playstyle, float theirHp, float aggroHp, boolean theirTotem, boolean popChain,
                                    float myHp, float carefulHp, boolean myTotem, int mySpares, boolean lethalThreat, int theirPops) {
        double a = playstyle == 2 ? 0.75 : playstyle == 0 ? 0.25 : 0.5;
        if (theirPops >= 3) a += 0.1;
        if (theirHp <= aggroHp) a += 0.2;
        if (!theirTotem) a += 0.25;
        if (popChain) a += 0.15;
        if (myHp <= carefulHp) a -= 0.25;
        if (!myTotem) a -= 0.35;
        if (mySpares <= 1) a -= 0.15;
        if (lethalThreat && !myTotem) a -= 0.2;
        return Math.max(0, Math.min(1, a));
    }

    /** The stance for this tick: your thresholds scaled by {@code agg}; a punish window lowers the minimum a little more. */
    public static Stance stance(float theirHp, boolean theirTotem, float myHp, boolean myTotem, int mySpares, double agg,
                                float minDamage, float maxSelf, double ratio, float keepHealth, boolean goForKills,
                                boolean popChain, boolean punish, float finisher) {
        float min = (float) (minDamage * around(1.35, 0.6, agg) * (punish ? 0.85 : 1.0));
        float maxS = (float) (maxSelf * around(0.6, 1.35, agg));
        double r = ratio * around(1.4, 0.75, agg);
        double sw = agg < 0.5 ? lerp(1.25, 0.6, agg * 2) : lerp(0.6, 0.3, (agg - 0.5) * 2);
        float keep = (float) (keepHealth * around(1.25, 0.8, agg));
        return new Stance(theirHp, theirTotem, myHp, myTotem, mySpares, min, maxS, r, keep, sw, goForKills, popChain, finisher);
    }

    // ------------------------------------------------------------------ timing

    /**
     * When an air place's two blasts land, as {first, second}, given their window ({@code immune}
     * at the first's earliest tick {@code now + 3}, ending at {@code until}, last hit {@code windowRaw}).
     * Inside a light hit's window (at most {@code light}) the first lands as late in it as leaves the
     * second room to land the tick it ends: both count in full (the first for its excess over the
     * light hit), two ticks apart. Inside a big hit's window the first waits for it to end and the
     * second comes one window later; with none running the first starts one and the second lands as
     * it ends. Without timing: as soon as possible, one window apart.
     */
    public static int[] airTimes(int now, boolean timing, boolean immune, int until, float windowRaw, float light, int length) {
        int d1 = now + 3; // place, charge, the double click
        if (!timing) return new int[]{d1, d1 + length};
        if (immune) {
            if (windowRaw <= light) {
                d1 = Math.max(d1, until - 2);
                return new int[]{d1, Math.max(d1 + 2, until)};
            }
            d1 = Math.max(d1, until);
        }
        return new int[]{d1, d1 + length};
    }

    /** May the air place's first blast go now (its click lands like an action sent at {@code at})? See {@link #airTimes}. */
    public static boolean det1Open(int at, boolean timing, boolean immune, int until, float windowRaw, float light) {
        if (!timing || !immune) return true;
        if (windowRaw <= light) return at >= until - 2;
        return false;
    }

    public static Double value(Stance s, float applied, float self, int wait, boolean followUp) {
        return value(s, applied, self, wait, followUp, s.theirHp(), s.theirTotem());
    }

    /**
     * What a blast is worth (higher is better), or null when it isn't worth it or isn't safe.
     * @param applied damage to them as it will land: after their immunity, shield and armour
     * @param self    damage to you after armour (and your own immunity)
     * @param wait    ticks until it lands
     * @param followUp lenient minimum (a combo's second half, a punish window)
     */
    public static Double value(Stance s, float applied, float self, int wait, boolean followUp, float theirHp, boolean theirTotem) {
        if (applied <= 0f) return null;
        boolean lethalHit = applied >= theirHp - 0.05f;
        boolean kill = lethalHit && !theirTotem;
        boolean popsMe = self >= s.myHp() - 0.5f;
        if (popsMe && !s.myTotem()) return null;                    // never die to your own blast
        if (popsMe && !(kill && s.goForKills())) return null;       // a totem of yours only for a kill
        boolean go = lethalHit && s.goForKills();
        if (!go) {
            float min = s.minDamage() * (followUp ? 0.5f : 1f);
            if (applied < min || self > s.maxSelf() || applied < self * s.ratio()) return null;
            if (self >= s.myHp() - 1f) return null;
            if (self > 0.5f && s.myHp() - self < s.keepHealth()) return null; // their next blast mustn't finish you
        }
        double v;
        if (kill) v = KILL;
        else if (lethalHit) v = s.popChain() ? CHAIN_POP * chainScale : POP;
        else {
            v = applied;
            if (theirHp - applied <= s.finisher()) v += theirTotem ? 4 : 12; // one blast from dead after this
        }
        double w = s.selfWeight() * (s.myTotem() ? 1.0 : 2.5) * (s.mySpares() <= 1 ? 1.4 : 1.0);
        v -= self * w;
        if (popsMe) v -= SELF_POP;
        v -= wait * 0.35;
        return v;
    }
}
