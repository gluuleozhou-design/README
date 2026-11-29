package dev.wraith.model;

import java.util.HashMap;
import java.util.Map;

/**
 * The models' gamesense: plain numbers in, an {@link Intent} out, so it can be checked offline.
 * Filled once a tick by {@link Sense} from the world, read by every combat module.
 * <ul>
 *   <li><b>The exchange</b>: damage and pops dealt and taken, fading over a few seconds, make a
 *   momentum between -1 (losing it) and 1 (winning it).</li>
 *   <li><b>Each opponent, remembered</b>: how long they take to get a totem back in hand after a
 *   pop (measured from their equipment, every pop), whether they spam-click (their hits are weak
 *   then) and how often they've popped. The double-pop chain lasts as long as their re-totem gap
 *   actually is.</li>
 *   <li><b>The intent</b>: survive, regroup, hold, pressure, punish, chain or all in, each with the
 *   model's own thresholds ({@link Doctrine}). Aggressive intents are kept a little while
 *   (hysteresis) so the play doesn't flicker; survive always cuts in at once.</li>
 * </ul>
 */
public final class Mind {
    /** The fight this tick, as {@link Sense} sees it. Health is health plus absorption. */
    public static final class Read {
        public int tick;
        /** Someone to fight is near. */
        public boolean engaged;
        /** Which opponent (any stable key: their UUID). */
        public Object foe;
        public float myHp = 20f, myMax = 20f;
        public boolean myTotem = true;
        public int mySpares = 3;
        public float theirHp = 20f;
        public boolean theirTotem = true;
        /** Most a single blast or hit of theirs could do to you right now, after armour (0 if nothing). */
        public float threat;
        /** Horizontal distance, and how fast they're closing it (blocks per tick, + coming in). */
        public double dist = 8, closing;
        /** They're eating or drinking, standing still without swinging (re-toteming), shield up, stuck (web). */
        public boolean theyEat, theyIdle, theyBlock, theyStuck;
        /** They're in a hole (crystals struggle) and you are. */
        public boolean theyInHole, meInHole;
        /** Their weapon's charge 0..1 and whether they face you. */
        public float theirCharge = 1f;
        public boolean theyFace;
        /** They swung this tick (with the charge they swung at). */
        public boolean theySwung;
        public float swingCharge;
    }

    /** What's remembered about one opponent. */
    public static final class Foe {
        /** Ticks from their pop until a totem is back in their hand (learned; 6 to start, a quick hand). */
        public float retotem = 6f;
        public int retotemSamples;
        /** Share of their swings well short of a full charge (0 disciplined .. 1 spam). */
        public float spam = 0.3f;
        public int swings;
        /** Pops seen this life. */
        public int pops;
        int popAt = -1000;
        boolean awaitingTotem;
        /** Their totem was seen gone after the pop (so its return is a real re-totem, not a stale read). */
        boolean sawEmpty;
    }

    private final Map<Object, Foe> foes = new HashMap<>();
    private Doctrine doc = Doctrine.nexus();
    private Foe foe;
    private Intent intent = Intent.HOLD;
    private int intentSince, tick;
    private float dealt, taken, lastTheirHp = -1f, lastMyHp = -1f;
    private float momentum, lean;
    private boolean killWindow, chainOpen, running;
    private int chainTicks = 30, myPopAt = -1000;
    private String why = "";
    private Object lastFoeKey;

    /** Damage fades with a half-life of 4 seconds. */
    private static final float FADE = (float) Math.pow(0.5, 1.0 / 80.0);

    public void use(Doctrine d) { if (d != null) doc = d; }

    public Doctrine doctrine() { return doc; }

    // ------------------------------------------------------------------ events

    /** They popped a totem. */
    public void theyPopped(Object key, int tick) {
        Foe f = foe(key);
        f.pops++;
        f.popAt = tick;
        f.awaitingTotem = true;
        f.sawEmpty = false;
        if (key != null && key.equals(lastFoeKey)) dealt += 8f; // a pop is worth a lot in the exchange
    }

    /** You popped a totem. */
    public void iPopped(int tick) {
        myPopAt = tick;
        taken += 8f;
    }

    /** A new life or a new world: the exchange starts over (opponents are still remembered). */
    public void reset() {
        dealt = taken = 0f;
        lastTheirHp = lastMyHp = -1f;
        momentum = 0f;
        intent = Intent.HOLD;
        intentSince = tick;
        lastFoeKey = null;
        for (Foe f : foes.values()) {
            f.pops = 0;
            f.awaitingTotem = false;
        }
    }

    public Foe foe(Object key) {
        if (key == null) return foe != null ? foe : new Foe();
        return foes.computeIfAbsent(key, k -> new Foe());
    }

    // ------------------------------------------------------------------ the tick

    public void tick(Read r) {
        tick = r.tick;
        if (!r.engaged || r.foe == null) {
            dealt *= FADE;
            taken *= FADE;
            momentum = momentum(dealt, taken);
            foe = null;
            lastFoeKey = null;
            lastTheirHp = -1f;
            setIntent(Intent.HOLD, "no one near", true);
            lean = doc.baseLean;
            killWindow = chainOpen = running = false;
            return;
        }
        Foe f = foe(r.foe);
        if (!r.foe.equals(lastFoeKey)) { // a new opponent: their health isn't damage you did
            lastTheirHp = -1f;
            lastFoeKey = r.foe;
        }
        foe = f;

        // the exchange
        dealt *= FADE;
        taken *= FADE;
        if (lastTheirHp >= 0f && r.theirHp < lastTheirHp) dealt += lastTheirHp - r.theirHp;
        if (lastMyHp >= 0f && r.myHp < lastMyHp) taken += lastMyHp - r.myHp;
        lastTheirHp = r.theirHp;
        lastMyHp = r.myHp;
        momentum = momentum(dealt, taken);

        // their re-totem: pop -> totem gone -> totem back. Only clean samples count (seen gone first).
        if (f.awaitingTotem) {
            int since = tick - f.popAt;
            if (!r.theirTotem) f.sawEmpty = true;
            else if (f.sawEmpty) {
                learnRetotem(f, since);
                f.awaitingTotem = false;
            }
            if (since > 60) f.awaitingTotem = false; // no totems left, or we lost track
        }
        // their clicking: a swing well short of full charge is a spam click
        if (r.theySwung) {
            f.swings++;
            float k = f.swings < 8 ? 1f / f.swings : 0.12f;
            f.spam += ((r.swingCharge < 0.75f ? 1f : 0f) - f.spam) * k;
        }

        int sincePop = tick - f.popAt;
        chainTicks = Math.max(doc.chainMin, Math.min(doc.chainMax, Math.round(f.retotem) + doc.chainMargin));
        if (doc.chainMin == doc.chainMax) chainTicks = doc.chainMin;
        chainOpen = sincePop >= 0 && sincePop <= chainTicks;
        // re-toteming right now: popped, totem not back yet, inside their usual gap (plus a little)
        boolean retoteming = !r.theirTotem && sincePop >= 0 && sincePop <= Math.round(f.retotem) + 4;
        killWindow = (!r.theirTotem && r.theirHp <= Math.max(doc.allInHp, 4f) * 1.5f) || retoteming;
        // backing off fast while losing: running (to heal, re-totem or pearl out)
        running = r.closing < -0.15 && r.dist > 4.5 && r.theirHp < r.myHp;

        decide(r, f, sincePop, retoteming);

        float l = doc.baseLean + intent.lean * doc.intentGain + momentum * doc.momentumGain;
        lean = Math.max(-1f, Math.min(1f, l));
    }

    private static float momentum(float dealt, float taken) {
        return (dealt - taken) / (dealt + taken + 8f);
    }

    private void learnRetotem(Foe f, int ticks) {
        if (ticks < 1 || ticks > 60) return;
        f.retotemSamples++;
        float k = f.retotemSamples == 1 ? 0.6f : f.retotemSamples < 5 ? 0.4f : 0.25f;
        f.retotem += (ticks - f.retotem) * k;
    }

    private void decide(Read r, Foe f, int sincePop, boolean retoteming) {
        float full = Math.max(1f, r.myMax);
        float share = r.myHp / full;

        // safety first: their next blast or hit could finish you
        boolean lethal = r.threat >= r.myHp - 1f;
        boolean surviving = (lethal && !r.myTotem)
                || (r.myHp <= 4f && !r.myTotem && r.threat > 1f)
                || (r.threat >= r.myHp * doc.surviveThreat && share < 0.5f && r.threat > 2f)
                || (lethal && r.mySpares == 0);

        // a kill on the table
        boolean killable = killWindow
                || (doc.allInThroughTotems && r.theirHp <= doc.allInHp && r.myHp >= r.theirHp && !r.theyInHole);
        boolean canCommit = r.myTotem || r.myHp > r.threat + 2f;
        boolean allIn = killable && canCommit && (r.theirHp <= doc.allInHp * 1.5f || retoteming);

        if (surviving && !(allIn && doc.tradeTotemForKill && r.myTotem && r.mySpares > 0)) {
            setIntent(Intent.SURVIVE, lethal ? "one more blast and you're gone" : "too low to stay in", true);
            return;
        }
        if (allIn) {
            setIntent(Intent.ALL_IN, retoteming ? "they're re-toteming" : !r.theirTotem ? "no totem in their hand" : "they're nearly dead", false);
            return;
        }

        // behind: back off and reset (stays until health is back)
        boolean regroupNow = share <= doc.regroupHp
                || (!r.myTotem && r.mySpares == 0 && r.theirTotem)
                || momentum <= doc.regroupMomentum
                || (r.mySpares <= doc.regroupSpares && r.theirTotem && share < 0.75f && doc.regroupSpares > 0);
        boolean regroupHold = intent == Intent.REGROUP && share < doc.regroupExit && r.myHp < r.theirHp + 6f;
        if (regroupNow || regroupHold) {
            setIntent(Intent.REGROUP, share <= doc.regroupHp ? "low: healing up" : momentum <= doc.regroupMomentum ? "losing the exchange" : "short on totems", true);
            return;
        }

        if (chainOpen && doc.chainMax > 0 && f.pops > 0) {
            setIntent(Intent.CHAIN, "popped: next one inside their re-totem", false);
            return;
        }
        boolean open = r.theyEat || r.theyIdle || r.theyStuck || retoteming || (!r.theirTotem && r.engaged);
        if (open) {
            setIntent(Intent.PUNISH, r.theyEat ? "they're eating" : r.theyStuck ? "they're stuck" : r.theyIdle ? "they stopped moving" : "their hand is empty", false);
            return;
        }
        boolean ahead = momentum >= doc.pressureMomentum || r.theirHp <= r.myHp * doc.pressureLead || (running && doc.intentGain >= 1f);
        if (ahead) {
            setIntent(Intent.PRESSURE, running ? "they're running: after them" : doc.pressureMomentum <= -1f ? "always on them" : "ahead: keep it going", false);
            return;
        }
        setIntent(Intent.HOLD, "even: wait for an opening", false);
    }

    /** Changes intent, keeping a committed one for the doctrine's dwell unless {@code now}. */
    private void setIntent(Intent next, String reason, boolean now) {
        if (next == intent) {
            why = reason;
            return;
        }
        boolean calming = intent.above(next) && !next.defensive();
        if (calming && !now && tick - intentSince < doc.dwell) return; // let the push play out
        intent = next;
        intentSince = tick;
        why = reason;
    }

    // ------------------------------------------------------------------ what the modules read

    public Intent intent() { return intent; }

    /** Seconds-ish since the intent changed, in ticks. */
    public int intentAge() { return tick - intentSince; }

    /** Added to Crystal Bot's aggression (and read as "how hard to lean" elsewhere), -1 .. 1. */
    public float lean() { return lean; }

    /** They're backing off fast while behind (to heal or re-totem): the aggressive models chase. */
    public boolean running() { return running; }

    /** -1 losing the exchange .. 1 winning it. */
    public float momentum() { return momentum; }

    /** They're re-toteming, or have no totem in hand and are low: a lethal blast kills. */
    public boolean killWindow() { return killWindow; }

    /** A pop of theirs is recent enough that the next one beats their re-totem. */
    public boolean chainOpen() { return chainOpen; }

    /** How long after their pop the chain stays open, ticks. */
    public int chainTicks() { return chainTicks; }

    /** The opponent being read (or a blank one). */
    public Foe foe() { return foe != null ? foe : new Foe(); }

    /** Melee: worth stepping into an even trade (both charged, in reach)? Spam clickers hit weakly, so trading them is cheaper. */
    public boolean tradeOk(float myHp, float theirHp) {
        if (doc.tradeRatio <= 0f) return false;
        float need = doc.tradeRatio * (foe().spam > 0.5f ? 0.8f : 1f);
        if (intent == Intent.ALL_IN) need *= 0.7f;
        if (intent.defensive()) need *= 1.4f;
        return myHp >= theirHp * need;
    }

    public String why() { return why; }

    public int sinceMyPop() { return tick - myPopAt; }
}
