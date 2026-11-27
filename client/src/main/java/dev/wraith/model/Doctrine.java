package dev.wraith.model;

/**
 * A model's whole way of fighting as numbers: how it reads the fight ({@link Mind}), and what every
 * combat module does differently because of it. Nexus is all neutral (the modules exactly as you
 * set them). Nothing here lifts a limit from {@code vanilla-possible-rules}: those caps (click rate,
 * flick pace, reaction floors) sit downstream and hold for every model.
 */
public final class Doctrine {
    // ------------------------------------------------------------------ reading the fight

    /** Lean added to Crystal Bot's aggression (0 all defence .. 1 all in) before any intent. */
    public float baseLean;
    /** How strongly the intent moves the lean (0: the intent is only shown, Nexus). */
    public float intentGain;
    /** How strongly the exchange so far (momentum, -1 .. 1) moves the lean. */
    public float momentumGain;
    /** Regroup at or below this share of full health (health + absorption over 20). */
    public float regroupHp = 0.3f;
    /** ...and stay regrouped until this share is back. */
    public float regroupExit = 0.55f;
    /** Regroup when the exchange is going this badly (-1 never). */
    public float regroupMomentum = -0.5f;
    /** Regroup with this many spare totems or fewer while they still hold one. */
    public int regroupSpares = 0;
    /** Survive when their best blast or hit could do this share of your health (with a totem in hand). */
    public float surviveThreat = 0.9f;
    /** All in when they're at or below this (effective health) with no totem in hand, or re-toteming. */
    public float allInHp = 6f;
    /** All in even while they hold a totem, when they're at or below {@link #allInHp} and you're no lower. */
    public boolean allInThroughTotems;
    /** Spend your own totem on a kill: stays all in when their next blast could pop you (never without a totem in hand). */
    public boolean tradeTotemForKill;
    /** Pressure once the exchange favours you by this much (-1: always, the model's nature). */
    public float pressureMomentum = 0.25f;
    /** Pressure when their health is at most this share of yours. */
    public float pressureLead = 0.7f;
    /**
     * After a pop: the chain stays open for their re-totem time (learned per opponent) plus this
     * margin, bounded by {@link #chainMin} and {@link #chainMax} ticks.
     */
    public int chainMargin = 6, chainMin = 30, chainMax = 30;
    /** What a pop inside the chain is worth against a single pop (Crystal Bot's double pop drive). */
    public float chainValue = 1f;
    /** Ticks an aggressive intent is kept before it may calm down (Survive always cuts in at once). */
    public int dwell = 10;

    // ------------------------------------------------------------------ crystal

    /** Blocks added to where it stands for crystals and anchors (+ further back, - closer in). */
    public float standOff;
    /** How much it weighs their possible blasts when picking where to stand (cover). */
    public float dangerWeight = 1f;
    /** How early it sees danger: danger thresholds are scaled by this (above 1 sooner). */
    public float shelter = 1f;
    /** Holes up while careful or regrouping, not only in real danger. */
    public boolean holeEarly;
    /** Holes up only in real danger with no totem in hand. */
    public boolean holeLate;
    /** Score scale on each opener: hit crystal, air place double pop, crystal spike, anchors. */
    public float openerHit = 1f, openerAir = 1f, openerSpike = 1f, openerAnchor = 1f;
    /** Walks into sword reach for hit crystals only when they're open (punish or better), else keeps crystal distance. */
    public boolean hitOnOpenings;
    /** Air place double pops whenever it can open with a hit, not only in punish windows. */
    public boolean airPlaceAnytime;
    /** Crystals placed into one of their immunity windows. */
    public int windowCrystals = 2;
    /** Pressure crystals: smaller blasts count while it's pressing (they keep the windows running). */
    public boolean pokes;
    /** Pearls away from the fight when it must survive and no hole is close. */
    public boolean escapePearl;
    /** Self defense breaks win over anything scoring below this. */
    public float selfDefense = 8f;
    /** Obsidian placed per three seconds. */
    public int obsidianRate = 2;
    /** Ticks of nothing to do before it closes in on them. */
    public int closeInAfter = 10;

    // ------------------------------------------------------------------ sword

    /** How much a free hit for them costs in the spacing plan (above 1 keeps more room). */
    public float caution = 1f;
    /** Hit select: how long it waits for them to step in (x 30 ticks). */
    public float patience = 1f;
    /** Steps into trades (both charged, in reach) when your health is at least this share of theirs (0 never changes the plan). */
    public float tradeRatio;
    /** Scale on strafe periods (below 1 switches sides more often). */
    public float strafeScale = 1f;
    /** Sprint-jumps in when they're further than this. */
    public float chaseJump = 5.5f;
    /** Hop-strafes: sprint jumps while circling in, to close faster and leave their crosshair. */
    public boolean jumpStrafe;
    /** Being comboed: turns and hits back first (a jump reset into a crit), instead of backing out. */
    public boolean counterHit;
    /** Knockback hits to make room when they're charged and close and you're not ahead. */
    public boolean knockSpace;
    /** Crit jumps whenever they line up, even when they could answer. */
    public boolean critAlways;
    /** Chance (0..1) of switching strafe sides after a hit. */
    public float sideSwitch = 0.33f;

    // ------------------------------------------------------------------ targeting and survival

    /** Who to fight first when there's a choice: Setting (yours), Threat, Pops or Finisher. */
    public String priority = "Setting";
    /** Eats only when nothing is about to hit it (unless it's critical). */
    public boolean safeEating;
    /** While all in it won't stop to eat above this health. */
    public float allInEatBelow = 20f;
    /** Starts a retreat (Auto Retreat) when it must survive and can't shelter. */
    public boolean retreatOnSurvive;

    Doctrine() {}

    /** Nexus: neutral. Every number above at its default, nothing leaned. */
    static Doctrine nexus() {
        Doctrine d = new Doctrine();
        d.chainMin = d.chainMax = 30; // the original fixed window
        return d;
    }

    /** Sentinel: defensive and calculated. */
    static Doctrine sentinel() {
        Doctrine d = new Doctrine();
        d.baseLean = -0.22f;
        d.intentGain = 0.8f;
        d.momentumGain = 0.10f;
        d.regroupHp = 0.5f;
        d.regroupExit = 0.75f;
        d.regroupMomentum = -0.35f;
        d.regroupSpares = 1;
        d.surviveThreat = 0.6f;
        d.allInHp = 4f;
        d.pressureMomentum = 0.4f;
        d.pressureLead = 0.55f;
        d.chainMargin = 2;
        d.chainMin = 10;
        d.chainMax = 22;
        d.chainValue = 0.85f;
        d.dwell = 6;
        d.standOff = 0.5f;
        d.dangerWeight = 1.8f;
        d.shelter = 1.4f;
        d.holeEarly = true;
        d.openerHit = 0.85f;
        d.openerAir = 0.6f;
        d.openerSpike = 0.9f;
        d.openerAnchor = 1.25f;
        d.hitOnOpenings = true;
        d.windowCrystals = 1;
        d.escapePearl = true;
        d.selfDefense = 20f;
        d.closeInAfter = 16;
        d.caution = 1.6f;
        d.patience = 1.5f;
        d.tradeRatio = 1.5f;
        d.strafeScale = 1.3f;
        d.chaseJump = 7f;
        d.knockSpace = true;
        d.sideSwitch = 0.5f;
        d.priority = "Threat";
        d.safeEating = true;
        d.retreatOnSurvive = true;
        return d;
    }

    /** Revenant: aggressive, built around crystal double pops. */
    static Doctrine revenant() {
        Doctrine d = new Doctrine();
        d.baseLean = 0.16f;
        d.intentGain = 1.0f;
        d.momentumGain = 0.12f;
        d.regroupHp = 0.28f;
        d.regroupExit = 0.5f;
        d.regroupMomentum = -0.6f;
        d.surviveThreat = 0.95f;
        d.allInHp = 8f;
        d.tradeTotemForKill = true;
        d.pressureMomentum = 0.1f;
        d.pressureLead = 0.85f;
        d.chainMargin = 8;
        d.chainMin = 18;
        d.chainMax = 60;
        d.chainValue = 1.5f;
        d.dwell = 16;
        d.standOff = -0.2f;
        d.dangerWeight = 0.9f;
        d.shelter = 0.9f;
        d.openerHit = 1.1f;
        d.openerAir = 1.5f;
        d.openerSpike = 1.4f;
        d.airPlaceAnytime = true;
        d.windowCrystals = 3;
        d.pokes = true;
        d.selfDefense = 8f;
        d.obsidianRate = 3;
        d.closeInAfter = 8;
        d.caution = 0.8f;
        d.patience = 0.7f;
        d.tradeRatio = 1.0f;
        d.strafeScale = 0.85f;
        d.chaseJump = 4.8f;
        d.counterHit = true;
        d.sideSwitch = 0.4f;
        d.priority = "Pops";
        d.allInEatBelow = 8f;
        return d;
    }

    /** Oblivion: only wants the kill. */
    static Doctrine oblivion() {
        Doctrine d = new Doctrine();
        d.baseLean = 0.32f;
        d.intentGain = 1.1f;
        d.momentumGain = 0.15f;
        d.regroupHp = 0.18f;
        d.regroupExit = 0.4f;
        d.regroupMomentum = -0.85f;
        d.surviveThreat = 1.15f;
        d.allInHp = 12f;
        d.allInThroughTotems = true;
        d.tradeTotemForKill = true;
        d.pressureMomentum = -1f;
        d.pressureLead = 1f;
        d.chainMargin = 6;
        d.chainMin = 15;
        d.chainMax = 45;
        d.chainValue = 1.25f;
        d.dwell = 24;
        d.standOff = -0.45f;
        d.dangerWeight = 0.6f;
        d.shelter = 0.6f;
        d.holeLate = true;
        d.openerHit = 1.4f;
        d.openerAir = 1.3f;
        d.openerSpike = 1.2f;
        d.airPlaceAnytime = true;
        d.windowCrystals = 3;
        d.pokes = true;
        d.selfDefense = 6f;
        d.obsidianRate = 3;
        d.closeInAfter = 4;
        d.caution = 0.55f;
        d.patience = 0.4f;
        d.tradeRatio = 0.8f;
        d.strafeScale = 0.65f;
        d.chaseJump = 4f;
        d.jumpStrafe = true;
        d.counterHit = true;
        d.critAlways = true;
        d.sideSwitch = 0.66f;
        d.priority = "Finisher";
        d.allInEatBelow = 6f;
        return d;
    }
}
