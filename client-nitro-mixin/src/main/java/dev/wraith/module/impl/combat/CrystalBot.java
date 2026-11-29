package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.combat.AnchorController;
import dev.wraith.combat.BlastMath;
import dev.wraith.combat.Combat;
import dev.wraith.combat.DamageWindow;
import dev.wraith.combat.ExplosionDamage;
import dev.wraith.combat.FightMath;
import dev.wraith.combat.Input;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Interact;
import dev.wraith.combat.Mace;
import dev.wraith.combat.Move;
import dev.wraith.combat.PearlAim;
import dev.wraith.combat.Placements;
import dev.wraith.combat.Rotator;
import dev.wraith.combat.TargetFilter;
import dev.wraith.combat.Totems;
import dev.wraith.combat.Trajectory;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.BedBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ButtonBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FenceGateBlock;
import net.minecraft.block.LeverBlock;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.block.TrapdoorBlock;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.thrown.EnderPearlEntity;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Crystal Bot: fights a crystal PvP duel for you, through your own mouse and keys, working
 * everything out from the game's own rules every tick.
 * <p>
 * <b>The maths is vanilla's.</b> Every blast is scored with the game's exposure raycasts, distance
 * falloff, difficulty, armour, toughness, Protection and Blast Protection, a raised shield, and
 * where both of you will be when it lands (their server position moved on by their motion, with
 * gravity and block collisions, and the knockback your last blast or hit gave them).
 * <p>
 * <b>Damage immunity is planned around.</b> A hit starts 10 ticks in which a weaker hit does nothing
 * and a stronger one only its excess. The bot counts every window from the tick its own hit was
 * sent (confirmed by the hurt flash a round trip later; a hit with no flash didn't start one), and
 * reads other people's windows off the flash and the blast that caused it.
 * <p>
 * <b>The chain.</b> Each window opens with a <b>hit crystal</b>: a sword hit (number key and attack
 * together, back to the crystals next tick) knocks them up and starts their window with almost
 * nothing, and the crystal follows inside it for nearly all its damage: the one already standing
 * next to them (broken the tick after the hit), or one placed the exact tick their flight clears its
 * column on the server (their knock-up is simulated tick by tick and their body only moves once
 * their side has answered), clicked past their body as you'll see it. Then the <b>crystal spike</b>:
 * an anchor next to them, placed and charged and set off the tick that window ends. Then the next
 * hit crystal.
 * <p>
 * <b>Kills, pops, double pops.</b> A kill (no totem in their hands) beats everything, a pop is next.
 * The air place double pop opens with a hit too: inside that nearly empty window the first anchor
 * goes off as late as leaves the second room to go off the tick it ends, two ticks apart, too quick
 * for anyone to re-totem in between.
 * <p>
 * <b>Pearls.</b> Back down beside them when a blast throws you up, and in beside them when they're out
 * of reach or up on a ledge, straight into a hit crystal or spike. Always beside them at their height
 * or lower: never on them, never above them.
 * <p>
 * <b>Game sense.</b> Reads their armour (blast protection decides double taps against crystal
 * spikes), holes (anchors and crystals on the surround), raised shields (blasts behind them, an
 * axe hit to disable it), re-totem windows (no totem in hand, standing still, eating), and how the
 * fight stands for you: low, no totem in hand or few spares makes it careful, and real danger sends
 * you into a hole if one is close. It walks to wherever its crystals reach them best (around a ledge
 * too). Your own damage immunity is used as well: crystals near you that it makes harmless are
 * broken before they can be used on you.
 */
public final class CrystalBot extends Module {
    public final TargetFilter targets = new TargetFilter(false);
    // ---- decisions
    public final NumberSetting range = add(new NumberSetting("Target range", "Pick fights with players this close", 10, 4, 16, 0.5).suffix(" blocks"));
    public final ModeSetting targeting = add(new ModeSetting("Targeting",
            "Smart: whoever dies fastest (health, armour, totem in hand, holes, distance), staying on them unless someone is clearly easier. Closest / Weakest: plain rules",
            "Smart", "Smart", "Closest", "Weakest"));
    public final ModeSetting style = add(new ModeSetting("Style",
            "Double tap: a second crystal in each window comes before anchors (best when the blasts throw them: single blast protection). Hit crystal: anchors and spikes come first (best when they barely move: double blast protection). Auto picks by their armour. Hit crystals open the windows either way",
            "Auto", "Auto", "Double tap", "Hit crystal"));
    public final ModeSetting playstyle = add(new ModeSetting("Playstyle",
            "Adaptive: reads the fight (health, totems in hand, spares, pops) and leans in or holds back. Aggressive: trades harder. Safe: your health first",
            "Adaptive", "Adaptive", "Aggressive", "Safe"));
    public final NumberSetting minDamage = add(new NumberSetting("Min damage", "Smallest damage to them worth an explosion", 5, 1, 20, 0.5).suffix(" HP"));
    public final NumberSetting maxSelf = add(new NumberSetting("Max self damage", "Most damage you'll take from your own explosion", 10, 1, 20, 0.5).suffix(" HP"));
    public final NumberSetting keepHealth = add(new NumberSetting("Keep health", "Never let your own blast leave you below this (unless it kills them)", 7, 1, 20, 1).suffix(" HP"));
    public final NumberSetting ratio = add(new NumberSetting("Min ratio", "Their damage must be at least this many times yours", 1.5, 1.0, 5.0, 0.1).suffix("x"));
    public final BooleanSetting lethal = add(new BooleanSetting("Go for kills", "Ignore the limits when an explosion would pop or kill them (never if it would kill you)", true));
    public final NumberSetting aggroHealth = add(new NumberSetting("Aggro below", "Lean in when they're at or below this health", 10, 1, 20, 1).suffix(" HP"));
    public final NumberSetting safeHealth = add(new NumberSetting("Careful below", "Hold back when you're at or below this health", 10, 1, 20, 1).suffix(" HP"));
    public final NumberSetting idleTicks = add(new NumberSetting("Idle window", "Treat them as re-toteming after standing still and not swinging this long", 8, 3, 30, 1).suffix(" ticks"));
    public final BooleanSetting immunityTiming = add(new BooleanSetting("Immunity timing",
            "On (strongest): plans around their 10-tick damage immunity: a loaded crystal or anchor lands the tick it ends, and nothing goes off inside it unless the extra damage is worth it. Off: every crystal is broken the moment it appears", true));
    // ---- tools
    public final BooleanSetting crystals = add(new BooleanSetting("Crystals", "Place and break crystals", true));
    public final BooleanSetting hitFirst = add(new BooleanSetting("Hit crystal",
            "Open each window with a sword hit (it knocks them up and starts their immunity with almost nothing), then the crystal: the one already there, or one on the base their flight frees first, placed the tick it frees up", true));
    public final BooleanSetting obsidian = add(new BooleanSetting("Place obsidian", "Put obsidian down where the crystal should go when there's none", true));
    public final BooleanSetting anchors = add(new BooleanSetting("Anchors", "Anchors when crystals can't reach them", true));
    public final BooleanSetting spikes = add(new BooleanSetting("Crystal spikes", "Right after your crystal (a hit crystal's, say): an anchor next to them, placed, charged and set off the tick their immunity ends", true));
    public final ModeSetting safeAnchors = add(new ModeSetting("Safe anchors",
            "Auto: shield the anchor with glowstone when the shield (worked out exactly) saves you real damage. Always / Off",
            "Auto", "Auto", "Always", "Off"));
    public final BooleanSetting airPlace = add(new BooleanSetting("Air place", "Air place double anchors when they're low, just popped, re-toteming or in a hole: a sword hit first, then the two anchors two ticks apart, the second the tick their immunity ends", true));
    public final BooleanSetting doublePop = add(new BooleanSetting("Double pop",
            "Right after they pop: the next blast lands the tick that pop's immunity ends, while they're on 1 health and re-toteming", true));
    public final BooleanSetting pearlChase = add(new BooleanSetting("Pearl chase", "Pearl after them when the blasts throw them far", true));
    public final BooleanSetting pearlIn = add(new BooleanSetting("Pearl in",
            "Out of reach, or up on a ledge or down below: pearl in beside them (at their height or lower, never on or above them) and go straight into a hit crystal or spike", true));
    public final NumberSetting pearlRange = add(new NumberSetting("Chase beyond", "Pearl in when they're farther than this", 6, 4, 20, 0.5).suffix(" blocks"));
    public final BooleanSetting pearlRecover = add(new BooleanSetting("Pearl recovery",
            "A blast threw you up: pearl back down beside them (a pearl landing also cancels the fall)", true));
    public final BooleanSetting swordHits = add(new BooleanSetting("Sword hits", "Hit them when they're in reach and no explosion is worth it", true));
    public final BooleanSetting shieldBreak = add(new BooleanSetting("Shield breaker", "When they raise a shield: an axe hit disables it, and blasts go behind it meanwhile", true));
    public final BooleanSetting selfDefense = add(new BooleanSetting("Self defense",
            "Right after you take a hit, break crystals near you that your own damage immunity makes harmless, before they're used on you", true));
    // ---- hands
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How quick the flicks are (90 = a quick player, 160 = fast but natural, 210 = the fastest a hand flicks)", 160, 60, 210, 5));
    public final NumberSetting focusCone = add(new NumberSetting("Focus cone", "Only click things within this angle of the target, so the mouse stays on them instead of flicking around (kills ignore it)", 65, 30, 180, 5).suffix("°"));
    public final ModeSetting positioning = add(new ModeSetting("Positioning", "Full: keeps crystal distance, walks in for hits, strafes, steps out of blasts they could set up, and moves to wherever its crystals reach them best (around a ledge too). Off: you move",
            "Full", "Full", "Off"));
    public final BooleanSetting holeIn = add(new BooleanSetting("Hole in", "When you're low, have no totem in hand or one blast could finish you: step into a nearby hole and fight from there", true));
    public final NumberSetting crystalDist = add(new NumberSetting("Crystal distance", "Where to stand from them for crystals (too close and the blasts hurt you)", 3.6, 2.8, 5.0, 0.1).suffix(" blocks"));
    public final BooleanSetting showPlan = nitro(new BooleanSetting("Show plan",
            "Outline what the bot is about to do in the world (the spot, the crystal, the anchor) with the damage it expects, in your theme's colours", true));
    public final BooleanSetting gameSense = nitro(new BooleanSetting("Game sense",
            "Reads the fight beyond health: worn-out armour, a drained totem stock, their gapple running out and your own stock, and leans in or holds back on them", true));
    public final BooleanSetting facePlace = nitro(new BooleanSetting("Face place",
            "When they sit in a hole: crystals at face height on their surround, worth taking even for small damage once they're low or their armour is nearly broken", true));
    public final NumberSetting facePlaceHp = nitro(new NumberSetting("Face place below", "Their health at or below which face placing starts", 12, 2, 36, 1).suffix(" HP"));
    public final BooleanSetting pressure = nitro(new BooleanSetting("Break stalemates",
            "Nothing has landed for a few seconds: accept smaller blasts and lower ratios (never past your own safety limits) until something does", true));
    public final NumberSetting stalemateAfter = nitro(new NumberSetting("Stalemate after", "How long nothing has to land before Break stalemates leans in", 5, 2, 12, 0.5).suffix(" s")
            .visibleWhen(() -> pressure.get()));
    public final BooleanSetting prepBases = nitro(new BooleanSetting("Prep bases",
            "Never idle: with nothing worth doing this tick, put obsidian down where the next crystal will hurt them most, so the next window is ready", true));
    public final BooleanSetting readout = nitro(new BooleanSetting("Target readout",
            "Above your target: their health, pops, damage immunity left and what the bot is playing for", true));
    public final BooleanSetting fightReport = nitro(new BooleanSetting("Fight report",
            "When a fight ends: a short note of how it went (pops, crystals, hit crystals, how long, and how it ended)", true));
    public final NumberSetting anchorDist = add(new NumberSetting("Anchor distance", "Where to stand when anchoring (in reach of the cells next to them, not on top of them)", 3.2, 2.6, 4.5, 0.1).suffix(" blocks"));

    private enum Kind { BREAK, PLACE, OBSIDIAN, HIT, AXE, ANCHOR, ANCHOR_EXISTING, SPIKE, PEARL, AIRPLACE }

    /**
     * One thing to do. {@code raw} is the blast's damage to them before armour (what immunity
     * compares). For a hit-crystal opener, {@code pos} is the base the crystal follows on;
     * {@code combo} marks obsidian put down for one.
     */
    private record Option(Kind kind, double score, BlockPos pos, Entity entity, Placements.Plan plan, Vec3d aim,
                          boolean safe, float raw, boolean combo) {}

    /** A blast's damage before armour (after difficulty) to them and to you. */
    private record Blast(float raw, float selfRaw) {}

    /** A crystal that just vanished (its blast may be what hit someone). */
    private record Gone(Vec3d pos, int tick) {}

    /** What follows a hit: the crystal already there, a crystal placed on a base, or an air place. */
    private enum Follow { NONE, CRYSTAL, BREAK, AIRPLACE }

    /**
     * A hit and what follows it: {@code pos} is the base (or the air place spot), {@code placeAt}
     * the tick the crystal goes down, {@code bodies} their body as you'll see it meanwhile (the
     * clicks are aimed past it), {@code obsidian} that the base has to go down first.
     */
    private record HitPlan(Follow kind, BlockPos pos, Entity crystal, int placeAt, Placements.Plan plan, float raw,
                           double score, boolean obsidian, float hitRaw, List<Box> bodies) {}

    /** A window opened by a hit this light (or lighter) leaves a blast nearly all of its damage. */
    private static final float LIGHT_HIT = 18f;

    private static final float NOT_WORTH = 99f;
    private static final Direction[] SIDES = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    // ---- the target and timing
    private PlayerEntity target;
    private int botTick, pingTicks, latencyTicks = 1, theirLatency = 1, switchTicks;
    private final DamageWindow theirs = new DamageWindow(), mine = new DamageWindow();
    // ---- the fight, read once a tick
    private FightMath.Stance stance;
    private float theirHp, myHp, kbRes, threat, typicalBlast;
    private boolean theirTotem, myTotem, punish, popChain, careful, aggroMode, danger, windowOpen;
    private double agg;
    // the model's read and doctrine, refreshed in read()
    private dev.wraith.model.Mind mind = dev.wraith.model.Sense.mind();
    private dev.wraith.model.Doctrine doc = mind.doctrine();
    private dev.wraith.model.Intent intent = dev.wraith.model.Intent.HOLD;
    private boolean modelOn;
    private int mySpares, popTick = -100, idle, threatTick = -100;
    private long popWindow;
    private Vec3d lastTargetPos;
    private final Map<UUID, Integer> pops = new HashMap<>();
    // their movement on the server, and the knockback your last blast gave them that hasn't shown yet
    private Vec3d srvNow, srvVel = Vec3d.ZERO, kick = Vec3d.ZERO;
    private int srvAt, kickTick = -100, kickShownTick = -100;
    private Entity srvOf;
    private Vec3d[] pathCache;
    private int pathTick = -1;
    /** Their ender pearl in flight: where it lands, and how far into their path that is. */
    private Vec3d pearlLanding;
    private int pearlLandIdx;
    // crystals as seen last tick, and the ones that just vanished
    private final Map<Integer, Vec3d> crystalsLastTick = new HashMap<>();
    private final List<Gone> gone = new ArrayList<>();
    // ---- what the bot is doing
    private Option current;
    private int currentTicks, noOptionTicks, strafeSide = 1, strafeLeft;
    private boolean preferAnchors, wantHit, driving, loadedGood, ownJob, pearlForRecovery, pearlFar, pearlEscape;
    private Vec3d restAim;
    /** The crystal you just placed, until it shows up (one server round trip). */
    private BlockPos pendingBase;
    private int pendingTick = -100;
    /** Hit crystal: the base the crystal goes on right after the hit. */
    private BlockPos comboBase;
    private int comboTick = -100;
    private int lastBroken = -1, lastBrokenTick = -100, lastObsidianTick = -100, lastCrystalTick = -100, openerTick = -100,
            lastPearlTick = -100, axeTick = -100;
    private BlockPos chainBase;
    private int lastHcTick = -100, windowPlaced, obsidianWindowStart = -100, obsidianInWindow;
    /** Spots you put crystals on lately: any crystal sitting there gets broken, never left lying around. */
    private final Map<BlockPos, Integer> placedBases = new HashMap<>();
    /** Crystals whose click never landed: left alone for a moment (by entity id). */
    private final Map<Integer, Integer> avoidIds = new HashMap<>();
    /** Spots that just failed: skipped for a moment so the bot never loops on them. */
    private final Map<BlockPos, Integer> avoid = new HashMap<>();
    private PearlAim.Throw pearl, aimedPearl;
    private int pearlSolvedTick = -100, pearlAimTicks, hitFailUntil = -100, pearlInUntil = -100;
    // hit crystal outcomes (for the stalemate guard and Diagnostics): hits that opened one, their
    // crystals placed and gone off, misses in a row, and why the last one missed
    private int hcHits, hcPlaced, hcBlown, hcMissRun, hcSuspendUntil = -100, meleeRun, spaceUntil = -100;
    private boolean hcOpen;
    private String hcLastMiss = "", followWhy = "timed out";
    /** Aim points worked out this tick (re-checked every tick: you and they move). */
    private final Map<Long, Optional<Vec3d>> aimCache = new HashMap<>();
    /** Everything vanilla's crosshair can land on near you, this tick. */
    private List<Entity> hittables = List.of();
    /** Where their body will be during a hit crystal, while its bases are checked: clicks must get past it. */
    private List<Box> extraBodies;
    /** Bases near you they could put a crystal on, and a hole to fight from (rescanned every few ticks). */
    private List<BlockPos> enemyBases = List.of();
    private int enemyBasesTick = -100, holeTick = -100;
    // the hit's follow-up in progress
    private Follow followKind = Follow.NONE;
    private int followAt = -100, followUntil = -100;
    private float followRaw;
    private List<Box> followBodies;
    private HitPlan plannedHit;
    // a better spot to stand, for your crystals (rechecked every few ticks)
    private Vec3d seekSpot;
    private int seekTick = -100;
    private BlockPos hole, holeHeading;
    private int holeHeadingSince;
    private double holeHeadingDist;
    /** Holes that couldn't be reached (a wall in the way): left alone for a while. */
    private final Map<BlockPos, Integer> badHoles = new HashMap<>();
    private Vec3d stepWish;

    // ------------------------------------------------------------------ the fight, for the report
    private PlayerEntity fightWith;
    private String fightName;
    private long fightStart;
    private int fightPops, fightBreaks, fightPlaces, fightAnchors, fightHits, fightHcStart, fightHcBlownStart;
    private float fightDealt;

    private void fightTick(PlayerEntity now) {
        if (now == fightWith) return;
        if (fightWith != null) endFight(fightWith.isRemoved() || !fightWith.isAlive() || fightWith.getHealth() <= 0f);
        fightWith = now;
        if (now != null) {
            fightName = now.getName().getString();
            fightStart = System.currentTimeMillis();
            fightPops = fightBreaks = fightPlaces = fightAnchors = fightHits = 0;
            fightDealt = 0f;
            fightHcStart = hcHits;
            fightHcBlownStart = hcBlown;
        }
    }

    private void endFight(boolean down) {
        PlayerEntity was = fightWith;
        fightWith = null;
        if (!fightReport.get() || was == null) return;
        long ms = System.currentTimeMillis() - fightStart;
        int actions = fightBreaks + fightPlaces + fightAnchors + fightHits;
        if (ms < 3000 || (actions < 3 && fightPops == 0)) return; // nothing that was a fight
        boolean dead = down && was.squaredDistanceTo(MinecraftClient.getInstance().player) < 64 * 64 && !was.isRemoved();
        String ending = dead ? "down" : was.isRemoved() ? "out of sight" : "disengaged";
        int hc = hcHits - fightHcStart, hcGood = hcBlown - fightHcBlownStart;
        StringBuilder b = new StringBuilder();
        b.append(fightPops).append(fightPops == 1 ? " pop" : " pops");
        b.append(" · ").append(fightBreaks).append(" crystals");
        if (fightAnchors > 0) b.append(" · ").append(fightAnchors).append(" anchors");
        if (hc > 0) b.append(" · hit crystals ").append(hcGood).append('/').append(hc);
        b.append(" · ").append(ms / 1000).append(" s · ").append(ending);
        WraithClient.get().notifications().info("Fight with " + fightName, b.toString());
    }

    public boolean isTarget(PlayerEntity p) { return p != null && p == target; }

    /** Fills the world overlay with the plan: called from the world render, every frame. */
    public void collectBoxes() {
        if (!isEnabled() || target == null) return;
        if (readout.get()) {
            var t = dev.wraith.theme.Ui.theme();
            var bb = target.getBoundingBox();
            int left = Math.max(0, theirs.until() - botTick);
            String l1 = String.format(java.util.Locale.ROOT, "%.1f HP  ·  %d pops%s", theirHp, pops.getOrDefault(target.getUuid(), 0),
                    left > 0 ? "  ·  immune " + left + "t" : "");
            String l2 = !nitroMode.isEmpty() ? nitroMode : popChain ? "double pop" : windowOpen ? "punish" : careful ? "careful" : aggroMode ? "aggro" : "trading";
            dev.wraith.render.WorldLabels.add((bb.minX + bb.maxX) / 2, bb.maxY + 0.75, (bb.minZ + bb.maxZ) / 2,
                    left > 0 ? t.textSecondary : t.text, l1, l2.toUpperCase(java.util.Locale.ROOT));
        }
        if (!showPlan.get()) return;
        Option o = current;
        if (o == null) return;
        var t = dev.wraith.theme.Ui.theme();
        float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 140.0);
        int col = dev.wraith.util.ColorUtil.withAlpha(o.safe() ? t.accent : t.danger, 0.55f + 0.4f * pulse);
        String what = switch (o.kind()) {
            case BREAK -> "Break";
            case PLACE -> o.combo() ? "Hit crystal" : "Crystal";
            case OBSIDIAN -> "Obsidian";
            case HIT -> "Hit";
            case AXE -> "Shield break";
            case ANCHOR, ANCHOR_EXISTING -> "Anchor";
            case SPIKE -> "Spike";
            case PEARL -> "Pearl";
            case AIRPLACE -> "Air place";
        };
        double lx, ly, lz;
        if (o.entity() != null && o.kind() != Kind.HIT && o.kind() != Kind.AXE) {
            var bb = o.entity().getBoundingBox();
            dev.wraith.render.WorldBoxes.add(bb.minX, bb.minY, bb.minZ, bb.maxX, bb.maxY, bb.maxZ, col);
            lx = (bb.minX + bb.maxX) / 2; ly = bb.maxY + 0.35; lz = (bb.minZ + bb.maxZ) / 2;
        } else if (o.pos() != null) {
            BlockPos b = o.pos();
            double top = o.kind() == Kind.PLACE ? 1.0 : 0.0; // a crystal sits on top of its base
            dev.wraith.render.WorldBoxes.add(b.getX() + 0.02, b.getY() + 0.02, b.getZ() + 0.02, b.getX() + 0.98, b.getY() + 0.98, b.getZ() + 0.98, col);
            if (o.kind() == Kind.PLACE) {
                double y = b.getY() + 1;
                dev.wraith.render.WorldBoxes.add(b.getX() + 0.25, y, b.getZ() + 0.25, b.getX() + 0.75, y + 0.5, b.getZ() + 0.75,
                        dev.wraith.util.ColorUtil.withAlpha(t.glow, 0.35f + 0.3f * pulse));
            }
            lx = b.getX() + 0.5; ly = b.getY() + 1.6 + top * 0.5; lz = b.getZ() + 0.5;
        } else {
            return;
        }
        if (o.raw() > 0f && target != null) {
            float dmg = ExplosionDamage.armour(target, o.raw());
            dev.wraith.render.WorldLabels.add(lx, ly, lz, t.text, what, String.format(java.util.Locale.ROOT, "%.1f HP", dmg));
        } else {
            dev.wraith.render.WorldLabels.add(lx, ly, lz, t.text, what);
        }
    }

    public CrystalBot() {
        super("Crystal Bot", "Plays crystal PvP for you: plans around damage immunity, hit crystals, double pops, safe anchors, air places", Category.COMBAT);
        icon(Icon.BOT);
        sections(Section.CRYSTAL);
        targets.settings().forEach(this::add);
    }

    @Override
    protected void onEnable() {
        var mods = WraithClient.get().modules();
        if (!mods.get(AutoTotem.class).isEnabled() && !mods.get(HoverTotem.class).isEnabled()) {
            WraithClient.get().notifications().warn("Crystal Bot", "Turn on Auto Totem: the bot leaves totems to it");
        }
    }

    @Override
    protected void onDisable() {
        fightTick(null);
        AutoAirPlace ap = WraithClient.get().modules().get(AutoAirPlace.class);
        if (ap.isBusy() && !ap.isEnabled()) ap.cancel(); // ours, and nobody would drive it any more
        if (ownJob && AnchorController.isJobRunning()) AnchorController.cancel(); // our anchor half-way: don't let it go off on its own
        ownJob = false;
        reset();
        stopDriving();
        Rotator.stop();
    }

    private void reset() {
        current = null;
        target = null;
        pendingBase = null;
        comboBase = null;
        pearl = null;
        chainBase = null;
        theirs.reset();
        mine.reset();
        srvNow = null;
        srvOf = null;
        kick = Vec3d.ZERO;
        hcOpen = false;
        clearFollow();
        plannedHit = null;
        seekSpot = null;
        meleeRun = 0;
    }

    /** Pop Counter calls this for every pop it hears of (even with the counter off). */
    public void onEnemyPop(PlayerEntity p) {
        pops.merge(p.getUuid(), 1, Integer::sum);
        if (p != target) return;
        if (p == fightWith) fightPops++;
        popWindow = System.currentTimeMillis() + 1500;
        popTick = botTick;
    }

    // ------------------------------------------------------------------ reading the fight

    /** Explosion knockback resistance from their armour: 15% per Blast Protection level, per piece (1.21). */
    public static float kbResistance(LivingEntity e) { return ExplosionDamage.explosionKbRes(e); }

    private boolean dbp() { return kbRes >= 0.99f; }

    private boolean doubleTaps() { return style.is("Double tap") || (style.is("Auto") && !dbp()); }

    /**
     * Immunity length in your ticks: 10, plus a tick of margin when the timing wobbles (very high
     * ping, or the flashes of your hits arriving at uneven delays), so a blast never lands a tick
     * early and gets swallowed.
     */
    private int immunityLength() { return BlastMath.IMMUNITY + (pingTicks >= 3 || theirs.jitter() >= 2 ? 1 : 0); }

    private static boolean weak(ClientPlayerEntity p) {
        return p.hasStatusEffect(StatusEffects.WEAKNESS) && !p.hasStatusEffect(StatusEffects.STRENGTH);
    }

    /** Everything about the fight the decisions need, once a tick (before anything else, so no flash is missed). */
    private void read(ClientPlayerEntity p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        pingTicks = Combat.pingTicks();
        var nh = mc.getNetworkHandler();
        var me = nh == null ? null : nh.getPlayerListEntry(p.getUuid());
        latencyTicks = me == null ? 1 : MathHelper.clamp(me.getLatency() / 50, 0, 20);
        var them = nh == null ? null : nh.getPlayerListEntry(target.getUuid());
        // (servers that hide other players' ping report 0: take theirs as yours then)
        theirLatency = them == null || them.getLatency() <= 0 ? latencyTicks : MathHelper.clamp(them.getLatency() / 50, 0, 20);
        trackCrystals(mc.world, p);
        trackServerMotion();
        trackPearl(mc.world);
        int len = immunityLength();
        theirs.observe(botTick, target.hurtTime, latencyTicks, len, () -> sourceRaw(target, false));
        // yours is counted a tick short and its hit on the low side: it only ever decides which
        // blasts can't hurt you, so every doubt goes the safe way
        mine.observe(botTick, p.hurtTime, latencyTicks, len - 1, () -> sourceRaw(p, true));
        kbRes = ExplosionDamage.explosionKbRes(target);
        theirHp = ExplosionDamage.health(target);
        myHp = ExplosionDamage.health(p);
        theirTotem = ExplosionDamage.holdsTotem(target);
        myTotem = ExplosionDamage.holdsTotem(p);
        int home = Totems.hotbarSlot();
        mySpares = Totems.spares(true).size() + (home >= 0 && home <= 8 && InvUtil.isTotem(p.getInventory().getStack(home)) ? 1 : 0);
        // the model: the shared read of the fight (intent, the chain window learned from their
        // re-totems, the lean) and how this model plays it
        mind = dev.wraith.model.Sense.mind();
        doc = mind.doctrine();
        intent = mind.intent();
        modelOn = dev.wraith.model.Sense.active();
        dev.wraith.model.Sense.focus(target);
        FightMath.chainScale = doc.chainValue;
        popChain = doublePop.get() && botTick - popTick <= mind.chainTicks();
        punish = window();
        if (botTick - threatTick >= 4) {
            threat = threatAt(p, p.getPos());
            threatTick = botTick;
        }
        dev.wraith.model.Sense.crystalThreat(threat);
        int play = playstyle.is("Aggressive") ? 2 : playstyle.is("Safe") ? 0 : 1;
        agg = FightMath.aggression(play, theirHp, aggroHealth.tuned(), theirTotem, popChain, myHp, safeHealth.tuned(),
                myTotem, mySpares, threat >= myHp - 0.5f, pops.getOrDefault(target.getUuid(), 0));
        agg = Math.max(0, Math.min(1, agg + mind.lean())); // the model's lean, from its intent and the exchange
        senseAdjust(p);
        careful = agg < 0.35 || (modelOn && intent.defensive());
        aggroMode = agg > 0.65 || (modelOn && intent.committed());
        // real danger: their next blast could finish you, or nearly, while you're low or have no totem in hand
        float sh = doc.shelter; // Sentinel sees danger sooner, Oblivion later
        danger = threat >= myHp - 1f * sh || (careful && threat >= myHp * 0.6f / sh) || (!myTotem && threat >= 4f / sh)
                || (modelOn && intent == dev.wraith.model.Intent.SURVIVE);
        // what an ordinary crystal does to them (a couple of blocks off, mostly in view): a blast that
        // leaves them under this has set up the next one to finish them
        typicalBlast = ExplosionDamage.armour(target, ExplosionDamage.scaled(BlastMath.raw(2.5, 0.8f, BlastMath.CRYSTAL)));
        stance = FightMath.stance(theirHp, theirTotem, myHp, myTotem, mySpares, agg, effMin, maxSelf.tuned(),
                effRatio, keepHealth.tuned(), lethal.get(), popChain, punish, typicalBlast);
    }

    /**
     * Their window: no totem in hand, standing still without swinging (re-toteming in their
     * inventory), just popped, or eating a golden apple / drinking (slowed to a crawl for it).
     */
    private boolean window() {
        Vec3d pos = Combat.serverPos(target);
        boolean still = lastTargetPos != null && Math.hypot(pos.x - lastTargetPos.x, pos.z - lastTargetPos.z) < 0.03 && !target.handSwinging;
        idle = still ? idle + 1 : 0;
        lastTargetPos = pos;
        var using = target.isUsingItem() ? target.getActiveItem() : null;
        boolean eating = using != null && (using.isOf(Items.GOLDEN_APPLE) || using.isOf(Items.ENCHANTED_GOLDEN_APPLE) || using.isOf(Items.POTION));
        windowOpen = !theirTotem || idle >= idleTicks.tunedInt() || System.currentTimeMillis() < popWindow || eating;
        return windowOpen;
    }

    /**
     * Their ender pearl, if one is in the air: flown on with vanilla's gravity (0.03) and drag
     * (0.99) until it meets a block. They appear where it lands, so their path jumps there, and
     * the bot can have a crystal waiting for them.
     */
    private void trackPearl(ClientWorld w) {
        pearlLanding = null;
        for (Entity e : w.getEntities()) {
            if (!(e instanceof EnderPearlEntity pe) || !pe.isAlive()) continue;
            Object thrown = pe; // projectiles are Ownable: whose pearl it is
            if (!(thrown instanceof net.minecraft.entity.Ownable o) || o.getOwner() != target) continue;
            Vec3d pos = pe.getPos(), v = pe.getVelocity();
            for (int t = 1; t <= 60; t++) {
                v = new Vec3d(v.x, v.y - 0.03, v.z).multiply(0.99);
                Vec3d next = pos.add(v);
                BlockHitResult r = w.raycast(new RaycastContext(pos, next, RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, pe));
                if (r.getType() == HitResult.Type.BLOCK) {
                    pearlLanding = r.getPos();
                    pearlLandIdx = t + latencyTicks / 2 + 1; // its flight on your screen, then the server's word of where they are
                    break;
                }
                pos = next;
                if (pos.y < w.getBottomY()) break;
            }
            break;
        }
    }

    /** Crystals as of this tick; the ones that vanished since last tick are remembered for a moment. */
    private void trackCrystals(ClientWorld w, ClientPlayerEntity p) {
        Map<Integer, Vec3d> now = new HashMap<>();
        for (Entity e : w.getEntities()) {
            if (e instanceof EndCrystalEntity c && c.squaredDistanceTo(p) < 576) now.put(c.getId(), c.getPos());
        }
        for (var en : crystalsLastTick.entrySet()) if (!now.containsKey(en.getKey())) gone.add(new Gone(en.getValue(), botTick));
        crystalsLastTick.clear();
        crystalsLastTick.putAll(now);
        gone.removeIf(g -> botTick - g.tick() > 10);
    }

    /**
     * Their velocity from the positions the server sends (every other tick for players). Faster
     * than a sprint is a launch, which friction eats: that part is treated as knockback.
     */
    private void trackServerMotion() {
        Vec3d now = Combat.serverPos(target);
        if (srvNow == null || srvOf != target) {
            srvNow = now;
            srvAt = botTick;
            srvVel = Vec3d.ZERO;
            srvOf = target;
            kick = Vec3d.ZERO;
            return;
        }
        if (now.squaredDistanceTo(srvNow) > 1.0e-8) {
            int dt = MathHelper.clamp(botTick - srvAt, 1, 4);
            Vec3d v = now.subtract(srvNow).multiply(1.0 / dt);
            srvVel = v.lengthSquared() > 16 ? Vec3d.ZERO : v; // a teleport (pearl): no velocity to carry on
            srvNow = now;
            srvAt = botTick;
            if (kick.lengthSquared() > 0 && srvVel.dotProduct(kick) > 0.5 * kick.lengthSquared()) {
                kick = Vec3d.ZERO; // it showed up: from here their movement carries it
                kickShownTick = botTick;
            }
        } else if (botTick - srvAt > 3) {
            srvVel = Vec3d.ZERO;
        }
        if (kick.lengthSquared() > 0 && botTick - kickTick > latencyTicks + theirLatency + 4) kick = Vec3d.ZERO;
    }

    /**
     * Their path, tick by tick from the position you see now (index i = i ticks after it, on the
     * server). The knockback your last blast or hit gave them only moves them once their side has
     * it and answers: a round trip of yours and of theirs after you sent it.
     */
    private Vec3d[] path() {
        if (pathTick == botTick && pathCache != null) return pathCache;
        final int n = 30;
        Vec3d start = Combat.serverPos(target);
        Vec3d steady = srvVel, launch = Vec3d.ZERO;
        double h = Math.hypot(steady.x, steady.z);
        if (botTick - kickShownTick < 15 && !target.isOnGround()) {
            // flying from your knockback: their sideways speed is the launch, and friction eats it
            launch = new Vec3d(steady.x, 0, steady.z);
            steady = new Vec3d(0, steady.y, 0);
        } else if (h > 0.3) {
            // faster than a sprint: the extra is a launch that friction eats
            double keep = 0.28 / h;
            launch = new Vec3d(steady.x * (1 - keep), 0, steady.z * (1 - keep));
            steady = new Vec3d(steady.x * keep, steady.y, steady.z * keep);
        }
        boolean ground = target.isOnGround();
        Vec3d[] out;
        if (kick.lengthSquared() > 0) {
            int s0 = MathHelper.clamp(kickTick - botTick + latencyTicks + theirLatency + 1, 0, n);
            Vec3d[] before = feetPath(start, steady, launch, ground, s0);
            boolean groundThen = s0 == 0 ? ground : ground && Math.abs(before[s0].y - before[s0 - 1].y) < 1.0e-6;
            Vec3d[] after = feetPath(before[s0], new Vec3d(steady.x, 0, steady.z), kick.add(launch), groundThen, n - s0);
            out = new Vec3d[n + 1];
            System.arraycopy(before, 0, out, 0, s0 + 1);
            System.arraycopy(after, 1, out, s0 + 1, n - s0);
        } else {
            out = feetPath(start, steady, launch, ground, n);
        }
        if (pearlLanding != null && pearlLandIdx <= n) {
            for (int i = Math.max(0, pearlLandIdx); i <= n; i++) out[i] = pearlLanding; // they arrive where it lands
        }
        pathCache = out;
        pathTick = botTick;
        return out;
    }

    /** Their path with a steady part (their own keys keep it up) and a launch part (friction eats it). */
    private static Vec3d[] feetPath(Vec3d start, Vec3d steady, Vec3d launch, boolean ground, int ticks) {
        return Trajectory.feet(start, steady, launch, ground, ticks);
    }

    /** Where their feet will be on the server when an action you send at {@code sendTick} lands. */
    private Vec3d feetAt(int sendTick) {
        int ahead = MathHelper.clamp(sendTick - botTick + latencyTicks, 0, 30);
        return path()[ahead];
    }

    /**
     * The hit that just started someone's window, before armour: the blast's position if the game
     * kept it (anchors), else the crystal that vanished then, else a melee hit or a middling guess.
     * For your own window ({@code mineSide}) an unknown hit counts as nothing and a known one a
     * little low, since it decides which blasts can't hurt you.
     */
    private float sourceRaw(LivingEntity e, boolean mineSide) {
        Vec3d feet = Combat.serverPos(e);
        DamageSource src = e.getRecentDamageSource();
        float vanished = goneRaw(e, feet);
        float known = vanished;
        float guess;
        if (src != null) {
            String name = src.getName();
            Vec3d at = src.getPosition();
            if ("badRespawnPoint".equals(name) && at != null) {
                known = Math.max(known, ExplosionDamage.rawAt(e, feet, at, BlastMath.ANCHOR, BlockPos.ofFloored(at)));
                guess = 30f;
            } else if (name != null && name.startsWith("explosion")) {
                if (at != null) known = Math.max(known, ExplosionDamage.rawAt(e, feet, at, BlastMath.CRYSTAL, null));
                guess = 40f;
            } else if (src.getAttacker() instanceof PlayerEntity) {
                guess = 10f; // a sword hit with a crit, about
            } else {
                guess = 6f;
            }
        } else {
            guess = 6f;
        }
        if (mineSide) return known > 0f ? known * 0.95f : 0f;
        return known > 0f ? known : guess;
    }

    private float goneRaw(LivingEntity e, Vec3d feet) {
        float best = 0f;
        for (Gone g : gone) {
            if (botTick - g.tick() <= latencyTicks + 4 && g.pos().squaredDistanceTo(feet) < 144) {
                best = Math.max(best, ExplosionDamage.rawAt(e, feet, g.pos(), BlastMath.CRYSTAL, null));
            }
        }
        return best;
    }

    private boolean busyElsewhere(MinecraftClient mc) {
        var mods = WraithClient.get().modules();
        return mc.currentScreen != null || Combat.retreating() || InvUtil.handsBusy() || mods.get(AutoTotem.class).isBusy()
                || mods.get(AutoPearlCrystal.class).isBusy() || mods.get(AutoAirPlace.class).isBusy() || mc.player.isUsingItem();
    }

    // ------------------------------------------------------------------ targets

    private PlayerEntity pickTarget(ClientPlayerEntity p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean keep = target != null && targets.valid(target) && target.isAlive()
                && target.squaredDistanceTo(p) <= Math.pow(range.get() + 12, 2); // the blasts throw them: that's what pearls are for
        PlayerEntity best = null;
        double bestScore = Double.MAX_VALUE, curScore = Double.MAX_VALUE;
        for (PlayerEntity e : mc.world.getPlayers()) {
            if (e == p || !targets.valid(e) || !e.isAlive()) continue;
            double d = Math.sqrt(e.squaredDistanceTo(p));
            if (d > range.get() && (e != target || !keep)) continue;
            double s = targetScore(mc.world, e, d);
            if (e == target) curScore = s;
            if (s < bestScore) {
                bestScore = s;
                best = e;
            }
        }
        if (keep) {
            // stay on them unless someone is clearly easier, and has been for half a second
            if (best != null && best != target && bestScore < curScore - 6) {
                if (++switchTicks < 10) return target;
            } else {
                switchTicks = 0;
                return target;
            }
        }
        switchTicks = 0;
        if (best != target) newTarget();
        return best;
    }

    /** Lower is easier: close, low, little armour, no totem in hand, out in the open. */
    private double targetScore(ClientWorld w, PlayerEntity e, double d) {
        float hp = ExplosionDamage.health(e);
        if (targeting.is("Closest")) return d;
        if (targeting.is("Weakest")) return hp + d * 0.1;
        float through = ExplosionDamage.armour(e, 40f) / 40f; // the share of a strong blast their armour lets through
        double s = d * 0.8 + hp * (0.35 + through);
        s += ExplosionDamage.holdsTotem(e) ? 4 : -6;
        if (inHole(w, BlockPos.ofFloored(Combat.serverPos(e)))) s += 3;
        if (e.isBlocking()) s += 1;
        return s + dev.wraith.model.Priority.bias(e); // who the model goes for first
    }

    private void newTarget() {
        theirs.reset();
        comboBase = null;
        hcOpen = false;
        clearFollow();
        seekSpot = null;
        srvNow = null;
        srvOf = null;
        kick = Vec3d.ZERO;
        popTick = -100;
        idle = 0;
        lastTargetPos = null;
    }

    /** In a hole: blast-proof blocks on all four sides of their feet, so crystals can't reach well. */
    private static boolean inHole(ClientWorld w, BlockPos feet) {
        for (Direction d : SIDES) {
            if (w.getBlockState(feet.offset(d)).getBlock().getBlastResistance() < 600f) return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ what blasts do

    /** A blast's damage before armour to them (at {@code tFeet}) and to you (where you are, and where your walk takes you). */
    private Blast blast(ClientPlayerEntity p, Vec3d center, float power, BlockPos ignore, BlockPos solid, Vec3d tFeet) {
        double r = power * 2.0;
        if (center.squaredDistanceTo(tFeet) > r * r) return new Blast(0f, 0f);
        float raw = ExplosionDamage.rawAt(target, tFeet, center, power, ignore, solid);
        float est = ExplosionDamage.armour(target, raw);
        if (est < stance.minDamage() * 0.4f && est < theirHp) return new Blast(raw, NOT_WORTH); // not worth the second calculation
        float self = ExplosionDamage.rawAt(p, p.getPos(), center, power, ignore, solid);
        Vec3d v = p.getVelocity();
        if (v.horizontalLengthSquared() > 1.0e-3) {
            Vec3d later = p.getPos().add(v.x * (latencyTicks + 2), 0, v.z * (latencyTicks + 2));
            self = Math.max(self, ExplosionDamage.rawAt(p, later, center, power, ignore, solid));
        }
        return new Blast(raw, self);
    }

    /** What a blast of {@code raw} does to them when sent at {@code sendTick}: immunity, shield, armour. */
    private float applied(float raw, int sendTick, Vec3d center) {
        if (raw <= 0f || ExplosionDamage.shielded(target, center)) return 0f;
        float r = immunityTiming.get() ? theirs.applied(raw, sendTick) : raw;
        return ExplosionDamage.armour(target, r);
    }

    /** What it does to you: your own immunity (if Self defense is on), your shield, your armour. */
    private float selfApplied(ClientPlayerEntity p, float selfRaw, int sendTick, Vec3d center) {
        if (selfRaw >= NOT_WORTH) return NOT_WORTH;
        if (selfRaw <= 0f || ExplosionDamage.shielded(p, center)) return 0f;
        float r = selfDefense.get() ? mine.applied(selfRaw, sendTick) : selfRaw;
        return ExplosionDamage.armour(p, r);
    }

    /** Raw damage of a hit with what's in hand (with Weakness the bot hits with its sword). */
    private static float handHitRaw(ClientPlayerEntity p) {
        float cd = Combat.cooldown();
        float base = (float) p.getAttributeValue(EntityAttributes.ATTACK_DAMAGE);
        if (weak(p) && !Combat.isWeapon(p.getMainHandStack())) base = 3f;
        return Math.max(0.05f, base * (0.2f + cd * cd * 0.8f)); // even a light hit starts their immunity
    }

    /** Raw damage of a sword hit (the swap keeps the held item's attack value, plus the sword's Sharpness). */
    private static float hitRaw(ClientPlayerEntity p, boolean swordSwap) {
        float cd = Combat.cooldown();
        float f = (float) p.getAttributeValue(EntityAttributes.ATTACK_DAMAGE) * (0.2f + cd * cd * 0.8f);
        return Math.max(0.05f, f + (swordSwap ? 3f : 0f));
    }

    /** Book-keeping after anything of yours that damages them: their window counts from now. */
    private void dealt(float raw) { dealt(raw, botTick); }

    private void dealt(float raw, int tick) {
        if (raw > 0f) theirs.own(tick, raw, immunityLength());
        if (raw > 0f) lastDealtTick = tick;
    }

    // ------------------------------------------------------------------ Nitro: the fight read

    private int lastDealtTick = -100, lastPrepTick = -100;
    private float effMin;
    private double effRatio;
    /** What the Nitro read is playing for right now (readout and module list), or "". */
    private String nitroMode = "";

    /** The lowest durability left on any armour piece they wear (0..1), or 1 with none worn. */
    private static float armourLeft(LivingEntity e) {
        float least = 1f;
        for (ItemStack s : e.getArmorItems()) {
            if (s.isEmpty() || !s.isDamageable()) continue;
            least = Math.min(least, 1f - s.getDamage() / (float) Math.max(1, s.getMaxDamage()));
        }
        return least;
    }

    /**
     * The Nitro read, every tick, before the stance is set: leans on what the fight shows beyond
     * health, and loosens the damage floor where a small blast is still the right play. Never
     * touches your own limits (max self damage, keep health): only what's worth doing to them.
     */
    private void senseAdjust(ClientPlayerEntity p) {
        effMin = minDamage.tuned();
        effRatio = ratio.tunedD();
        nitroMode = "";
        float wear = armourLeft(target);
        int theirPops = pops.getOrDefault(target.getUuid(), 0);
        if (gameSense.get()) {
            if (wear < 0.2f) { agg += 0.12; nitroMode = "armour breaking"; }     // every blast now also strips armour
            if (theirPops >= 4 && !theirTotem) { agg += 0.10; nitroMode = "out of totems?"; }
            if (target.getAbsorptionAmount() <= 0f && theirHp <= 12f) agg += 0.05; // their gapple's hearts are gone (absorption is synced; their effects aren't)
            if (mySpares <= 1 && myHp <= 10f) agg -= 0.15;                         // your own stock is the clock now
            agg = Math.max(0, Math.min(1, agg));
        }
        if (facePlace.get() && inHole(MinecraftClient.getInstance().world, BlockPos.ofFloored(Combat.serverPos(target)))
                && (theirHp <= facePlaceHp.tuned() || wear < 0.25f)) {
            effMin = Math.min(effMin, 1.5f);
            effRatio = Math.max(1.0, effRatio - 0.4);
            nitroMode = "face place";
        }
        if (pressure.get() && botTick - lastDealtTick > stalemateAfter.get() * 20 && !danger) {
            effMin = Math.max(1.5f, effMin * 0.65f);
            effRatio = Math.max(1.0, effRatio - 0.35);
            if (nitroMode.isEmpty()) nitroMode = "pressure";
        }
    }

    /**
     * Never idle: nothing worth doing this tick, so put obsidian where the next crystal will hurt
     * them most (when fewer than two good bases are ready around them). Never a cell whose blast
     * would leave you under your keep-health line.
     */
    private Option prepBase(ClientPlayerEntity p, ClientWorld w) {
        if (!prepBases.get() || target == null || noOptionTicks < 3 || botTick - lastPrepTick < 14 || danger) return null;
        if (InvUtil.findHotbar(Items.OBSIDIAN, -1) < 0 || !obsidian.get() || !target.isOnGround()) return null;
        Vec3d eye = p.getEyePos();
        double reach = Interact.reach() - 0.25;
        BlockPos feet = BlockPos.ofFloored(Combat.serverPos(target));
        int ready = 0;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -1; dy <= 0; dy++) {
            BlockPos b = feet.add(dx, dy, dz);
            if (!isBase(w.getBlockState(b)) || !roomForCrystal(w, b, null)) continue;
            if (eye.distanceTo(Interact.facePoint(b, Direction.UP, false)) <= reach) ready++;
        }
        if (ready >= 2) return null;
        int land = botTick + latencyTicks + 2;
        Vec3d at = feetAt(land);
        Option best = null;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (dx == 0 && dz == 0) continue;
            BlockPos b = feet.add(dx, 0, dz);
            if (avoided(b) || !obsidianCellOk(w, p, b) || !roomForCrystal(w, b, null)) continue;
            Box cell = new Box(b);
            if (p.getBoundingBox().intersects(cell)) continue;
            boolean taken = false;
            for (Box tb : targetBoxes()) if (tb.intersects(cell)) taken = true;
            if (taken || !breakable(p, crystalBox(b))) continue;
            Placements.Plan plan = Placements.plan(b, Blocks.OBSIDIAN, null, false, false);
            if (plan == null) continue;
            Vec3d top = Interact.facePoint(b, Direction.UP, false);
            if (eye.distanceTo(top) > reach || eye.y < top.y + 0.05) continue;
            Vec3d center = ExplosionDamage.crystalCenter(b);
            Blast d = blast(p, center, BlastMath.CRYSTAL, null, b, at);
            float self = selfApplied(p, d.selfRaw(), land, center);
            if (myHp - self < keepHealth.tuned()) continue;
            double s = ExplosionDamage.armour(target, d.raw()) - self * 0.7 - focusCost(eye, plan.aim());
            if (s <= 1.0) continue;
            best = better(best, new Option(Kind.OBSIDIAN, s, b, null, plan, plan.aim(), false, d.raw(), false));
        }
        return best;
    }

    /** The worst blast they could set off on you standing at {@code at}: crystals they can hit, and bases near you they could crystal. */
    private float threatAt(ClientPlayerEntity p, Vec3d at) {
        if (target == null) return 0f;
        ClientWorld w = MinecraftClient.getInstance().world;
        Vec3d theirEye = Combat.serverPos(target).add(0, target.getStandingEyeHeight(), 0);
        float worst = 0f;
        for (Entity e : w.getEntities()) {
            if (!(e instanceof EndCrystalEntity c) || !c.isAlive() || c.squaredDistanceTo(at) > 144) continue;
            Box cb = c.getBoundingBox();
            if (theirEye.distanceTo(Combat.closestPoint(cb, theirEye)) > 3.6) continue; // out of their hand
            worst = Math.max(worst, ExplosionDamage.damageFast(p, at, c.getPos(), BlastMath.CRYSTAL));
        }
        for (BlockPos b : enemyBases(w, p)) worst = Math.max(worst, ExplosionDamage.damageFast(p, at, ExplosionDamage.crystalCenter(b), BlastMath.CRYSTAL));
        return worst;
    }

    /** Obsidian and bedrock near you that they can reach and crystal (the six closest to you). */
    private List<BlockPos> enemyBases(ClientWorld w, ClientPlayerEntity p) {
        if (botTick - enemyBasesTick < 4) return enemyBases;
        enemyBasesTick = botTick;
        Vec3d theirEye = Combat.serverPos(target).add(0, target.getStandingEyeHeight(), 0);
        BlockPos at = p.getBlockPos();
        record B(BlockPos b, double d) {}
        List<B> list = new ArrayList<>();
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = -2; dy <= 1; dy++) {
            BlockPos b = at.add(dx, dy, dz);
            if (!isBase(w.getBlockState(b)) || !w.getBlockState(b.up()).isAir()) continue;
            Vec3d top = ExplosionDamage.crystalCenter(b);
            if (theirEye.distanceTo(top) > 4.8) continue;
            double d = top.squaredDistanceTo(p.getPos());
            if (d > 30) continue;
            list.add(new B(b.toImmutable(), d));
        }
        list.sort((a, b2) -> Double.compare(a.d(), b2.d()));
        List<BlockPos> out = new ArrayList<>();
        for (int i = 0; i < Math.min(6, list.size()); i++) out.add(list.get(i).b());
        enemyBases = out;
        return out;
    }

    // ------------------------------------------------------------------ geometry and aim

    private static boolean isBase(BlockState s) { return s.isOf(Blocks.OBSIDIAN) || s.isOf(Blocks.BEDROCK); }

    /** The hitbox a crystal on {@code base} will have (2x2x2, centred on the block). */
    private static Box crystalBox(BlockPos base) {
        return new Box(base.getX() - 0.5, base.getY() + 1, base.getZ() - 0.5, base.getX() + 1.5, base.getY() + 3, base.getZ() + 1.5);
    }

    /** Crystals are hit within entity reach (3 blocks, to their hitbox), not block reach. */
    private static boolean breakable(ClientPlayerEntity p, Box box) {
        return Combat.reachTo(box) <= p.getEntityInteractionRange() - 0.12;
    }

    /** Their body in sword reach (where you see it and where the server has it). */
    private boolean meleeReach(ClientPlayerEntity p) {
        return Combat.reachTo(target.getBoundingBox()) <= p.getEntityInteractionRange() - 0.15
                && Combat.reachTo(Combat.serverBox(target)) <= p.getEntityInteractionRange() - 0.05;
    }

    /** Where the target's body is (now, where the server has it, and a tick ahead), slightly padded. */
    private List<Box> targetBoxes() {
        List<Box> l = new ArrayList<>(3);
        if (target == null) return l;
        Box now = target.getBoundingBox().expand(0.08);
        l.add(now);
        l.add(Combat.serverBox(target).expand(0.08));
        l.add(now.offset(Combat.motion(target)));
        return l;
    }

    /**
     * True if a click along eye -> {@code pt} would land on an entity (anyone's body, another
     * crystal) before reaching it. {@code allow} is the entity you mean to hit.
     */
    private boolean blocked(Vec3d eye, Vec3d pt, Entity allow) {
        for (Entity e : hittables) {
            if (e == allow) continue;
            Box b = e.getBoundingBox().expand(e.getTargetingMargin() + 0.04);
            if (b.contains(eye) || b.raycast(eye, pt).isPresent()) return true;
        }
        if (allow != target) {
            for (Box b : targetBoxes()) if (b.contains(eye) || b.raycast(eye, pt).isPresent()) return true;
            if (extraBodies != null) for (Box b : extraBodies) if (b.contains(eye) || b.raycast(eye, pt).isPresent()) return true;
        }
        return false;
    }

    /** No block in front of {@code pt} on the way from the eyes (outline shapes, like the crosshair). */
    private static boolean clearOfBlocks(ClientPlayerEntity p, Vec3d pt) {
        Vec3d eye = p.getEyePos();
        BlockHitResult r = MinecraftClient.getInstance().world.raycast(new RaycastContext(eye, pt,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
        return r.getType() == HitResult.Type.MISS;
    }

    /**
     * A point on the top face of {@code base} that your crosshair reaches directly (the block ray
     * meets that face, no entity in the way) and, with {@code alsoBreak}, whose line also passes
     * through the crystal that will sit there within entity reach: the same aim places the crystal
     * and then breaks it, no second flick. {@code crystal} is that crystal if it already exists.
     * Picks the point needing the smallest turn (a little bias to the middle of the face).
     */
    private Vec3d topAim(ClientPlayerEntity p, BlockPos base, boolean alsoBreak, Entity crystal) {
        long key = base.asLong() * 31 + (alsoBreak ? 1 : 0) + (crystal != null ? 2 : 0) + (extraBodies != null ? 4 : 0);
        Optional<Vec3d> cached = aimCache.get(key);
        if (cached != null) return cached.orElse(null);
        Vec3d eye = p.getEyePos();
        double y = base.getY() + 1.0;
        Vec3d best = null;
        if (eye.y > y + 0.05) {
            double reach = Interact.reach() - 0.12, eRange = p.getEntityInteractionRange() - 0.12;
            Box cbox = crystalBox(base);
            double bestS = Double.MAX_VALUE;
            for (int i = 0; i < 5; i++) {
                for (int j = 0; j < 5; j++) {
                    double u = 0.1 + 0.2 * i, v = 0.1 + 0.2 * j;
                    Vec3d pt = new Vec3d(base.getX() + u, y, base.getZ() + v);
                    if (eye.distanceTo(pt) > reach) continue;
                    if (!Interact.canSee(base, Direction.UP, pt)) continue;
                    if (blocked(eye, pt, crystal)) continue;
                    if (alsoBreak) {
                        Vec3d dir = pt.subtract(eye).normalize();
                        if (cbox.raycast(eye, eye.add(dir.multiply(eRange))).isEmpty()) continue;
                    }
                    double s = Rotator.angleTo(pt) + 2.0 * (Math.abs(u - 0.5) + Math.abs(v - 0.5));
                    if (s < bestS) {
                        bestS = s;
                        best = pt;
                    }
                }
            }
        }
        aimCache.put(key, Optional.ofNullable(best));
        return best;
    }

    /**
     * Where to click a crystal: through it at the block it stands on (so the next crystal needs no
     * flick) when that works, otherwise any point of its hitbox in entity reach, with no block or
     * body in front of it, needing the smallest turn.
     */
    private Vec3d crystalAim(ClientPlayerEntity p, EndCrystalEntity c) {
        ClientWorld w = MinecraftClient.getInstance().world;
        BlockPos under = BlockPos.ofFloored(c.getX(), c.getY() - 0.5, c.getZ());
        if (isBase(w.getBlockState(under))) {
            Vec3d a = topAim(p, under, true, c);
            if (a != null) return a;
        }
        Vec3d eye = p.getEyePos();
        double eRange = p.getEntityInteractionRange() - 0.12;
        Box box = c.getBoundingBox();
        Vec3d best = null;
        double bestS = Double.MAX_VALUE;
        double[] f = {0.2, 0.5, 0.8};
        for (Direction face : Direction.values()) {
            Vec3d n = Vec3d.of(face.getVector());
            for (double a : f) {
                for (double b : f) {
                    double x, y, z;
                    switch (face.getAxis()) {
                        case X -> { x = face.getOffsetX() > 0 ? box.maxX - 0.02 : box.minX + 0.02; y = MathHelper.lerp(a, box.minY, box.maxY); z = MathHelper.lerp(b, box.minZ, box.maxZ); }
                        case Y -> { y = face.getOffsetY() > 0 ? box.maxY - 0.02 : box.minY + 0.02; x = MathHelper.lerp(a, box.minX, box.maxX); z = MathHelper.lerp(b, box.minZ, box.maxZ); }
                        default -> { z = face.getOffsetZ() > 0 ? box.maxZ - 0.02 : box.minZ + 0.02; x = MathHelper.lerp(a, box.minX, box.maxX); y = MathHelper.lerp(b, box.minY, box.maxY); }
                    }
                    Vec3d pt = new Vec3d(x, y, z);
                    if (eye.subtract(pt).dotProduct(n) <= 0.02) continue; // face turned away
                    if (eye.distanceTo(pt) > eRange) continue;
                    if (!clearOfBlocks(p, pt) || blocked(eye, pt, c)) continue;
                    double s = Rotator.angleTo(pt);
                    if (s < bestS) {
                        bestS = s;
                        best = pt;
                    }
                }
            }
        }
        return best;
    }

    /** Could you click a face of an anchor at {@code cell} (with a glowstone shield in {@code shield}) to set it off? */
    private boolean canDetonate(ClientPlayerEntity p, BlockPos cell, BlockPos shield) {
        MinecraftClient mc = MinecraftClient.getInstance();
        Vec3d eye = p.getEyePos();
        double reach = Interact.reach() - 0.25;
        if (shield != null) {
            if (!mc.world.getBlockState(shield).isReplaceable()) return false;
            if (Placements.plan(shield, Blocks.GLOWSTONE, cell, false, false) == null) return false;
        }
        Box shieldBox = shield == null ? null : new Box(shield);
        for (Direction face : Direction.values()) {
            if (face == Direction.DOWN) continue;
            if (shield != null && cell.offset(face).equals(shield)) continue;
            Vec3d pt = Interact.facePoint(cell, face, false);
            Vec3d normal = Vec3d.of(face.getVector());
            if (eye.subtract(pt).dotProduct(normal) <= 0.05) continue;
            if (eye.distanceTo(pt) > reach) continue;
            BlockHitResult r = mc.world.raycast(new RaycastContext(eye, pt, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
            if (r.getType() != HitResult.Type.MISS && !r.getBlockPos().equals(cell)) continue;
            if (shieldBox != null && shieldBox.raycast(eye, pt).isPresent()) continue;
            return true;
        }
        return false;
    }

    /** Anchors are set off with your totem's usual hotbar slot (any item but glowstone or an anchor works). */
    private static int detonateSlot(ClientPlayerEntity p) {
        int home = Totems.hotbarSlot();
        if (home >= 0 && home <= 8) {
            var st = p.getInventory().getStack(home);
            if (!st.isOf(Items.GLOWSTONE) && !st.isOf(Items.RESPAWN_ANCHOR)) return home;
        }
        int totem = InvUtil.findHotbar(Items.TOTEM_OF_UNDYING, -1);
        return totem >= 0 ? totem : Combat.findSword();
    }

    /** Two anchors and two glowstone in the hotbar, and something to set the last one off with. */
    private static boolean airPlaceReady(ClientPlayerEntity p) {
        int anchorsN = 0, glow = 0;
        for (int i = 0; i < 9; i++) {
            var st = p.getInventory().getStack(i);
            if (st.isOf(Items.RESPAWN_ANCHOR)) anchorsN += st.getCount();
            if (st.isOf(Items.GLOWSTONE)) glow += st.getCount();
        }
        return anchorsN >= 2 && glow >= 2 && detonateSlot(p) >= 0;
    }

    private static boolean anchorReady(ClientPlayerEntity p) {
        return !AnchorController.isRunning() && InvUtil.findHotbar(Items.RESPAWN_ANCHOR, -1) >= 0
                && InvUtil.findHotbar(Items.GLOWSTONE, -1) >= 0 && detonateSlot(p) >= 0;
    }

    /** An anchor can go in {@code c}: replaceable, and no hitbox in it now or where the target is heading. */
    private boolean anchorCellFree(ClientWorld w, ClientPlayerEntity p, BlockPos c) {
        if (!w.getBlockState(c).isReplaceable()) return false;
        Box cell = new Box(c);
        if (p.getBoundingBox().expand(0.05).intersects(cell)) return false;
        for (Box b : targetBoxes()) if (b.expand(0.04).intersects(cell)) return false;
        if (target != null && Trajectory.box(feetAt(botTick + 1)).intersects(cell)) return false;
        return w.getOtherEntities(null, cell.expand(0.02), e -> e.isAlive() && !e.isSpectator() && e != p).isEmpty();
    }

    /**
     * Room for a crystal on {@code base}: air above, and no entity in the 1x2 column it needs (the
     * game refuses the placement otherwise), including where the target is per the server and a
     * tick ahead, and any {@code extra} boxes (their body during a hit crystal).
     */
    private boolean roomForCrystal(ClientWorld w, BlockPos base, List<Box> extra) {
        BlockPos up = base.up();
        if (!w.getBlockState(up).isAir()) return false;
        Box space = new Box(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
        for (Box b : targetBoxes()) if (b.intersects(space)) return false;
        if (extra != null) for (Box b : extra) if (b.intersects(space)) return false;
        return w.getOtherEntities(null, space, e -> e.isAlive() && !e.isSpectator() && !justBroken(e)).isEmpty();
    }

    /** The crystal you just hit, until the server's answer could have arrived (then it's real again: the hit didn't take). */
    private boolean justBroken(Entity e) { return e.getId() == lastBroken && botTick - lastBrokenTick <= latencyTicks + 4; }

    private boolean avoided(BlockPos pos) {
        Integer until = avoid.get(pos);
        return until != null && until > botTick;
    }

    private void fail(Option o, int ticks) {
        if (o == null) return;
        if (o.kind() == Kind.BREAK && o.entity() != null) {
            avoidIds.put(o.entity().getId(), botTick + 20); // that crystal, not the spot under it
            return;
        }
        if (o.kind() == Kind.HIT || o.kind() == Kind.AXE) {
            hitFailUntil = botTick + (o.pos() == null ? 20 : 8);
            return;
        }
        if (o.pos() != null) avoid.put(o.pos().toImmutable(), botTick + ticks);
    }

    private static Option better(Option a, Option b) {
        if (b == null) return a;
        return a == null || b.score() > a.score() ? b : a;
    }

    // ------------------------------------------------------------------ choosing

    private Option choose(ClientPlayerEntity p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld w = mc.world;
        restAim = null;
        extraBodies = null;
        plannedHit = null;
        boolean timing = immunityTiming.get();
        boolean immune = timing && theirs.immuneAt(botTick);
        int left = immune ? theirs.left(botTick) : 0;
        int until = immune ? theirs.until() : botTick;
        Vec3d tNow = feetAt(botTick);                  // where they are when something sent now lands
        Vec3d tEnd = immune ? feetAt(until) : tNow;    // where they'll be when their immunity ends
        BlockPos tPos = BlockPos.ofFloored(tNow);
        boolean dtap = doubleTaps();
        boolean nether = w.getRegistryKey().equals(World.NETHER);
        boolean haveCrystals = crystals.get() && InvUtil.findHotbar(Items.END_CRYSTAL, -1) >= 0;
        // pressing models count smaller blasts too (they keep the windows running)
        boolean pressing = modelOn && doc.pokes && (intent == dev.wraith.model.Intent.PRESSURE || intent.committed());
        boolean follow = punish || popChain || pressing;
        Vec3d eye = p.getEyePos();
        double reach = Interact.reach() - 0.25;
        Option best = null;

        // a crystal you placed is on its way (one round trip): it counts as loaded, nothing else gets placed
        if (pendingBase != null && botTick - pendingTick > latencyTicks + 5) {
            avoid.put(pendingBase, botTick + 10); // it never came: that spot didn't take
            pendingBase = null;
        }
        if (comboBase != null && botTick - comboTick > 14 + pingTicks) comboBase = null;
        if (followKind != Follow.NONE && botTick > followUntil) clearFollow();

        // 1. crystals on the field: break now if it counts now; inside their immunity only if the
        //    excess is worth it and there's time to load another before it ends, otherwise hold it
        //    with the crosshair on it and break it the tick the immunity ends
        boolean loaded = pendingBase != null;
        loadedGood = false;
        double heldScore = -Double.MAX_VALUE;
        if (crystals.get()) {
            for (Entity e : w.getEntities()) {
                if (!(e instanceof EndCrystalEntity c) || !c.isAlive() || justBroken(c) || c.squaredDistanceTo(p) > 49) continue;
                Integer skipUntil = avoidIds.get(c.getId());
                if (skipUntil != null && skipUntil > botTick) continue;
                BlockPos under = BlockPos.ofFloored(c.getX(), c.getY() - 0.5, c.getZ());
                if (under.equals(pendingBase)) pendingBase = null; // it's here
                if (!breakable(p, c.getBoundingBox())) continue;
                boolean combo = under.equals(comboBase);
                if (combo) extraBodies = followBodies; // the hit crystal's crystal: clicked past their body on the way up
                Vec3d aim = crystalAim(p, c);
                extraBodies = null;
                if (aim == null) continue;
                Vec3d center = c.getPos();
                Blast b = blast(p, center, BlastMath.CRYSTAL, null, null, tNow);
                float hit = applied(b.raw(), botTick, center);
                float self = selfApplied(p, b.selfRaw(), botTick, center);
                boolean lethalNow = hit >= theirHp;
                if (outOfFocus(eye, aim, lethalNow || combo)) continue; // behind you: not worth a flick off them
                Double v = FightMath.value(stance, hit, self, 0, follow || combo);
                if (v == null && combo && self < myHp - 1f && (self <= stance.maxSelf() + 2f || hit >= theirHp)) {
                    v = (double) Math.max(1f, hit); // the hit crystal's own crystal goes off even for less: they're in the air now, not later
                }
                if (v == null && combo) followWhy = "its crystal would have hurt you too much";
                if (v != null && immune && !lethalNow && !combo && left <= latencyTicks + 2) v = null; // the full blast at the end beats the excess now
                if (v != null) {
                    double s = v + 3 - focusCost(eye, aim) + (combo ? 100 : 0);
                    loaded = true;
                    loadedGood = true;
                    best = better(best, new Option(Kind.BREAK, s, under, c, null, aim, false, b.raw(), false));
                    continue;
                }
                if (immune) {
                    Blast bl = blast(p, center, BlastMath.CRYSTAL, null, null, tEnd);
                    Double vl = FightMath.value(stance, applied(bl.raw(), until, center), selfApplied(p, bl.selfRaw(), until, center), left, true);
                    if (vl != null) {
                        loaded = true;
                        if (vl > heldScore) {
                            heldScore = vl;
                            restAim = aim; // the break goes out the moment the window closes
                        }
                    }
                }
            }
        }
        if (pendingBase != null) {
            loaded = true;
            if (restAim == null) restAim = topAim(p, pendingBase, true, null);
        }

        // 2. what follows your hit: the crystal on the planned base, the tick its column is clear of
        //    their body on the server (worked out from their flight), or the air place
        if (followKind == Follow.CRYSTAL && comboBase != null && pendingBase == null && haveCrystals) {
            if (!isBase(w.getBlockState(comboBase)) || avoided(comboBase)) {
                clearFollow();
            } else {
                extraBodies = followBodies;
                Vec3d aim = topAim(p, comboBase, true, null);
                if (aim == null) aim = topAim(p, comboBase, false, null);
                extraBodies = null;
                boolean free = columnFreeOfOthers(w, comboBase) && !Combat.serverBox(target).expand(0.02).intersects(columnBox(comboBase));
                if (botTick >= followAt && aim != null && free) {
                    best = better(best, new Option(Kind.PLACE, 150, comboBase, null, null, aim, false, followRaw, true));
                } else if (botTick >= followAt + 1) {
                    // the planned spot can't be clicked (their body is in the way) or is taken: the best
                    // other base around them that can, straight away, rather than standing there
                    Option r = rescuePlace(p, w);
                    if (r != null) {
                        comboBase = r.pos().toImmutable();
                        best = better(best, r);
                    } else {
                        followWhy = aim == null ? "no clear click on the spot (their body was in the way)" : "the spot was taken by their body";
                        if (botTick > followAt + 3) clearFollow();
                        else if (restAim == null) restAim = aim != null ? aim : Interact.facePoint(comboBase, Direction.UP, false);
                    }
                } else if (restAim == null) {
                    restAim = aim != null ? aim : Interact.facePoint(comboBase, Direction.UP, false); // on the spot already
                }
            }
        }
        if (followKind == Follow.AIRPLACE && !AnchorController.isRunning()) {
            Option a = airPlaceReady(p) && anchors.get() && !nether ? bestAirPlace(w, p) : null;
            if (a != null) best = better(best, new Option(Kind.AIRPLACE, Math.max(0, a.score()) + 200, a.pos(), null, a.plan(), a.aim(), false, a.raw(), true));
            else clearFollow();
        }

        // 3. a hit to open with: their immunity is over and they're on the ground in reach. The hit
        //    knocks them up and starts their window with almost nothing, so what follows lands inside
        //    it in full: the crystal already there, a crystal on the base their flight frees first,
        //    placed the tick it frees up, or an air place timed to the window's end.
        boolean inSword = meleeReach(p);
        boolean hitOpen = hitFirst.get() && target.isOnGround() && !target.isBlocking() && !theirs.immuneAt(botTick)
                && followKind == Follow.NONE && pendingBase == null && botTick - openerTick > 4 && botTick >= hitFailUntil
                && botTick >= hcSuspendUntil && botTick >= spaceUntil;
        boolean canHit = hitOpen && inSword;
        HitPlan hitPlan = canHit && haveCrystals ? planHit(p, w) : null;
        // just pearled in beside them: straight into a hit crystal (and the spike after it) or an air place
        boolean pearledIn = botTick < pearlInUntil && p.isOnGround() && target.squaredDistanceTo(p) < 25;
        if (hitPlan != null) lastHcTick = botTick;
        // with hit crystals on, stand where the sword reaches them
        // (not while hit crystals are resting after misses, or while it backs off to break a sword-only stalemate)
        wantHit = hitFirst.get() && haveCrystals && botTick >= hcSuspendUntil && botTick >= spaceUntil
                && (!modelOn || !doc.hitOnOpenings || intent.ordinal() >= dev.wraith.model.Intent.PUNISH.ordinal());

        // 4. place: only where you can also break it from here, and one at a time. It lands in full
        //    when their immunity is over (held until then), or inside it when the excess does more.
        List<BlockPos> bases = new ArrayList<>();
        int placeLand = botTick + latencyTicks + 1;
        int holdLand = Math.max(placeLand, until);
        Vec3d holdFeet = feetAt(holdLand);
        BlockPos pPos = BlockPos.ofFloored(holdFeet);
        if (!immune) windowPlaced = 0;
        boolean capped = immune && windowPlaced >= doc.windowCrystals; // while they're immune: two crystals at most (the model's count), no spam
        boolean anchorsHere = anchors.get() && !nether && anchorReady(p);
        // a spike will take this window's end: a crystal held for the same tick would only add its excess
        boolean spikeComing = spikes.get() && timing && anchorsHere && immune && followKind == Follow.NONE && botTick - lastCrystalTick <= 12;
        if (spikeComing && placeLand < until) capped = true;
        if (haveCrystals && followKind == Follow.NONE && (best == null || best.kind() != Kind.PLACE)) {
            for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = -3; dy <= 2; dy++) {
                BlockPos b = pPos.add(dx, dy, dz);
                if (avoided(b) || !isBase(w.getBlockState(b))) continue;
                if (tooClose(p, b)) continue;
                Vec3d top = Interact.facePoint(b, Direction.UP, false);
                if (eye.distanceTo(top) > reach || eye.y < top.y + 0.05) continue;
                if (!roomForCrystal(w, b, null) || !breakable(p, crystalBox(b))) continue;
                bases.add(b);
            }
            if (!loaded && !capped) {
                record Cand(BlockPos b, double s, float raw) {}
                List<Cand> cands = new ArrayList<>();
                bases.sort((a, b2) -> Double.compare(ExplosionDamage.crystalCenter(a).squaredDistanceTo(holdFeet), ExplosionDamage.crystalCenter(b2).squaredDistanceTo(holdFeet)));
                int n = 0;
                for (BlockPos b : bases) {
                    if (n++ >= 20) break;
                    Vec3d center = ExplosionDamage.crystalCenter(b);
                    Blast bh = blast(p, center, BlastMath.CRYSTAL, null, null, holdFeet);
                    Double v = FightMath.value(stance, applied(bh.raw(), holdLand, center), selfApplied(p, bh.selfRaw(), holdLand, center), holdLand - botTick, follow);
                    float raw = bh.raw();
                    if (immune && placeLand < until) {
                        Blast be = blast(p, center, BlastMath.CRYSTAL, null, null, feetAt(placeLand));
                        Double ve = FightMath.value(stance, applied(be.raw(), placeLand, center), selfApplied(p, be.selfRaw(), placeLand, center), placeLand - botTick, follow);
                        if (ve != null && (v == null || ve > v)) {
                            v = ve;
                            raw = be.raw();
                        }
                    }
                    if (v == null) continue;
                    double s = v;
                    if (b.equals(chainBase)) s += 2;                 // the same spot again: no flick at all
                    if (target.getY() > p.getY() + 0.5) s += 1;      // above you: crystals reach them best
                    if (immune && dtap) s += 1;                      // load the next crystal while their immunity runs
                    cands.add(new Cand(b, s, raw));
                }
                cands.sort((a, b2) -> Double.compare(b2.s(), a.s()));
                int tries = 0;
                for (Cand c : cands) {
                    if (tries++ >= 6) break;
                    Vec3d aim = topAim(p, c.b(), true, null);
                    double sc = c.s();
                    if (aim == null) {
                        aim = topAim(p, c.b(), false, null); // placeable, the break just needs its own flick
                        sc -= 1.5;
                    }
                    if (aim == null || outOfFocus(eye, aim, c.s() >= FightMath.POP)) continue;
                    sc -= focusCost(eye, aim);
                    best = better(best, new Option(Kind.PLACE, sc, c.b(), null, null, aim, false, c.raw(), false));
                    break;
                }
            }
        }

        // 3b. the hit goes first, unless something kills or pops right now or does far more
        double hitScore = hitPlan == null ? 0 : hitPlan.score() * doc.openerHit + (pearledIn ? 10 : 0);
        if (hitPlan != null && (best == null || (best.score() < FightMath.POP && hitScore >= best.score() * 0.7 - 1))) {
            double s = best == null ? hitScore : Math.max(hitScore, best.score() + 1);
            if (hitPlan.obsidian()) {
                // the base it needs goes down first; the hit follows next tick
                best = new Option(Kind.OBSIDIAN, s, hitPlan.pos(), null, hitPlan.plan(), hitPlan.plan().aim(), false, hitPlan.raw(), true);
            } else {
                best = new Option(Kind.HIT, s, hitPlan.pos(), target, null, Combat.innerPoint(target), false, hitPlan.hitRaw(), false);
                plannedHit = hitPlan;
            }
        } else if (hitOpen && haveCrystals && !inSword && restAim == null) {
            restAim = Combat.innerPoint(target); // walking in for one: be on them already
        }

        // 5. crystal spike: right after your crystal, an anchor next to them, placed and charged and set
        //    off the tick their immunity ends (their next pop comes only ticks after the last). Started
        //    as late as still makes that tick (place, charge, shield if safe, set off): no standing about.
        if (spikeComing && left <= 4 && !loadedGood) {
            Option spike = bestAnchor(w, p, Kind.SPIKE, true);
            double ss = spike == null ? 0 : (spike.score() + 15) * doc.openerSpike;
            if (spike != null && left <= (spike.safe() ? 4 : 3)
                    && (best == null || best.kind() == Kind.PLACE || ss > best.score())) {
                best = new Option(Kind.SPIKE, ss, spike.pos(), null, spike.plan(), spike.aim(), spike.safe(), spike.raw(), false);
            }
        }

        // 6. nothing to crystal on in reach: obsidian next to them (at most two every three seconds)
        if (best == null && haveCrystals && obsidian.get() && bases.isEmpty() && !loaded && followKind == Follow.NONE
                && botTick - lastObsidianTick > 10 && InvUtil.findHotbar(Items.OBSIDIAN, -1) >= 0) {
            Option ob = obsidianOption(p, w, follow);
            if (ob != null && botTick - obsidianWindowStart > 60) {
                obsidianWindowStart = botTick;
                obsidianInWindow = 0;
            }
            if (ob != null && obsidianInWindow >= doc.obsidianRate) ob = null;
            if (ob != null) best = ob;
        }

        // 7. anchors when crystals can't do the job: they're in a hole, nothing to crystal on, a pop
        //    to follow up, or in the window with no crystal worth it. Every one waits for the immunity.
        boolean outOfCrystalRange = bases.isEmpty() && !loaded;
        boolean hole = inHole(w, tPos);
        boolean crystalGood = best != null && (best.kind() == Kind.BREAK || best.kind() == Kind.PLACE || best.kind() == Kind.HIT)
                && best.score() >= stance.minDamage();
        boolean anchorFirst = !dtap || hole || outOfCrystalRange; // against single BP double taps come first
        // (an anchor takes three ticks: started early in their immunity it would only stand there waiting)
        if (anchorsHere && followKind == Follow.NONE && (anchorFirst || popChain) && (!immune || left <= 4)
                && (hole || outOfCrystalRange || (punish && !crystalGood) || (popChain && !loaded))) {
            Option a = bestAnchor(w, p, Kind.ANCHOR, follow);
            if (a != null) {
                double s = (a.score() + (hole ? 6 : 0) + (outOfCrystalRange ? 3 : 0)) * doc.openerAnchor;
                best = better(best, new Option(Kind.ANCHOR, s, a.pos(), null, a.plan(), a.aim(), a.safe(), a.raw(), false));
            }
        }
        // 7b. an anchor already standing next to them (a leftover, or theirs): the fastest anchor there is
        if (anchors.get() && !nether && followKind == Follow.NONE && InvUtil.findHotbar(Items.GLOWSTONE, -1) >= 0
                && !AnchorController.isRunning() && (!immune || left <= 3)) {
            int land = Math.max(botTick + 1, until);
            Vec3d at = feetAt(land);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -1; dy <= 2; dy++) {
                BlockPos c = tPos.add(dx, dy, dz);
                if (avoided(c) || !w.getBlockState(c).isOf(Blocks.RESPAWN_ANCHOR) || AnchorController.isGhost(c)) continue;
                Vec3d center = Vec3d.ofCenter(c);
                if (!canDetonate(p, c, null) || detonateSlot(p) < 0 || outOfFocus(eye, center, false)) continue;
                Blast d = blast(p, center, BlastMath.ANCHOR, c, null, at);
                Double s = FightMath.value(stance, applied(d.raw(), land, center), selfApplied(p, d.selfRaw(), land, center), land - botTick, true);
                if (s == null) continue;
                best = better(best, new Option(Kind.ANCHOR_EXISTING, s + 2, c, null, null, center, false, d.raw(), false));
            }
        }
        // 7c. air place double pop: two anchors back to back (the second air placed into the first's
        //     spot). With a hit first their window is nearly empty: the first anchor lands late in it
        //     and the second the tick it ends, two ticks apart, too quick for anyone to re-totem.
        if (airPlace.get() && anchors.get() && !nether && followKind == Follow.NONE && !AnchorController.isRunning() && airPlaceReady(p)
                && (!immune || theirs.raw() <= LIGHT_HIT || left <= 4)
                && (punish || aggroMode || hole || pearledIn || popChain || theirHp <= typicalBlast * 2f
                    || (modelOn && doc.airPlaceAnytime && intent.ordinal() >= dev.wraith.model.Intent.PRESSURE.ordinal()))
                && (!modelOn || doc.openerAir >= 1f || intent.committed() || hole)) { // Sentinel: only to finish a chain
            Option a = bestAirPlace(w, p);
            if (a != null) {
                double s = (a.score() + (pearledIn ? 10 : 0) + (hole ? 6 : 0)) * doc.openerAir;
                boolean preHit = hitFirst.get() && inSword && target.isOnGround() && !target.isBlocking() && !theirs.immuneAt(botTick)
                        && botTick >= hitFailUntil && botTick - openerTick > 4 && botTick >= hcSuspendUntil && botTick >= spaceUntil;
                if (preHit && (best == null || s + 5 > best.score())) {
                    float hr = swordHitRaw(p);
                    plannedHit = new HitPlan(Follow.AIRPLACE, a.pos(), null, botTick + 1, a.plan(), a.raw(), s + 5, false, hr, null);
                    best = new Option(Kind.HIT, s + 5, a.pos(), target, null, Combat.innerPoint(target), false, hr, false);
                } else if (!preHit) {
                    best = better(best, new Option(Kind.AIRPLACE, s, a.pos(), null, a.plan(), a.aim(), false, a.raw(), false));
                }
            }
        }
        if (pearledIn && best != null && (best.kind() == Kind.AIRPLACE || best.kind() == Kind.HIT || best.kind() == Kind.SPIKE)) pearlInUntil = -100;
        preferAnchors = hole || outOfCrystalRange;

        // 8. pearls: in beside them when they're out of reach (never on or above them), and back down
        //    beside them when a blast has thrown you up
        Option pe = pearlOption(p, best == null ? -1 : best.score());
        if (pe != null && (best == null || pe.score() > best.score())) best = pe;

        // 8b. self defense: right after you were hit, crystals they could set off on you that your
        //     own immunity makes harmless right now get broken first
        if (selfDefense.get() && crystals.get() && mine.immuneAt(botTick) && (best == null || best.score() < doc.selfDefense)) {
            best = better(best, defenseBreak(p, w, eye, tNow));
        }

        // 8c. a crystal of yours that isn't worth much any more is still broken (never left lying
        //     around for them to use, or to block your next spot), as long as it's safe for you
        if (best == null && crystals.get() && !immune) {
            for (Entity e : w.getEntities()) {
                if (!(e instanceof EndCrystalEntity c) || !c.isAlive() || justBroken(c)) continue;
                Integer skip = avoidIds.get(c.getId());
                if (skip != null && skip > botTick) continue;
                BlockPos under = BlockPos.ofFloored(c.getX(), c.getY() - 0.5, c.getZ());
                Integer at = placedBases.get(under);
                if (at == null || botTick - at > 200 || !breakable(p, c.getBoundingBox())) continue;
                float self = selfApplied(p, ExplosionDamage.rawAt(p, p.getPos(), c.getPos(), BlastMath.CRYSTAL, null), botTick, c.getPos());
                if (self >= myHp - 1f || (self > 0.5f && myHp - self < stance.keepHealth())) continue;
                Vec3d aim = crystalAim(p, c);
                if (aim == null || offFocus(eye, aim) > focusCone.tunedD() * 0.7) continue; // never a flick just to tidy up
                float raw = ExplosionDamage.rawAt(target, tNow, c.getPos(), BlastMath.CRYSTAL, null);
                best = new Option(Kind.BREAK, 0.5, under, c, null, aim, false, raw, false);
                break;
            }
        }

        // 9. their raised shield stops blasts in front of it: an axe hit disables it (it works
        //    even inside their immunity), and then everything lands again
        if (shieldBreak.get() && target.isBlocking() && inSword && botTick - axeTick > 10 && botTick >= hitFailUntil
                && (best == null || best.score() < 30) && Mace.findAxe() >= 0 && !blocked(eye, Combat.innerPoint(target), target)) {
            best = new Option(Kind.AXE, 20, null, target, null, Combat.innerPoint(target), false, 0f, false);
            plannedHit = null;
        }

        // 10. a plain sword hit when nothing explodes well
        if (swordHits.get() && best == null && inSword && !theirs.immuneAt(botTick) && botTick >= hitFailUntil && botTick >= spaceUntil && Combat.findSword() >= 0
                && Combat.cooldown() >= 0.9f && !target.isBlocking() && !blocked(eye, Combat.innerPoint(target), target)) {
            best = new Option(Kind.HIT, 1, null, target, null, Combat.innerPoint(target), false, hitRaw(p, true), false);
        }
        if (best == null || best.kind() != Kind.HIT) plannedHit = null;

        // where the camera waits when there's nothing to click this tick: never wandering. When the
        // next thing is a hit (their window ends soon, they're in reach), it waits on them, not on the
        // crystal it's holding: the hit goes out the first tick it can, and the crystal is one flick away.
        boolean hitNext = hitFirst.get() && inSword && immune && target.isOnGround() && !target.isBlocking() && followKind == Follow.NONE;
        if (best == null && hitNext) restAim = Combat.innerPoint(target);
        if (restAim == null && target.squaredDistanceTo(p) < 144) restAim = Combat.innerPoint(target);
        return best;
    }

    /**
     * Plans a hit crystal. The sword hit's knock-up is simulated tick by tick (vanilla's knockback
     * with their netherite's resistance, gravity, drag, blocks), and their body only starts moving on
     * the server once their side has the knockback and answers (their round trip). For every base
     * around them, including the one under their feet, it finds the first tick its crystal column is
     * clear of their body on the server, so the crystal goes down exactly then; the crystal is broken
     * the tick it shows up, past their body as you'll see it, inside the window the hit started (it
     * counts for its excess over the hit, nearly all of it). The crystal already standing next to
     * them is the quickest follow-up of all (broken the tick after the hit). Picks the follow-up
     * worth the most; obsidian goes down first when the best base needs it.
     */
    private HitPlan planHit(ClientPlayerEntity p, ClientWorld w) {
        final int n = 16;
        Vec3d tNow = Combat.serverPos(target);
        BlockPos tPos = BlockPos.ofFloored(tNow);
        float hitR = swordHitRaw(p);
        Vec3d knock = Trajectory.meleeKnock(p.getPos(), tNow, true, ExplosionDamage.meleeKbRes(target), sprintKnockYaw(p));
        Vec3d[] flight = Trajectory.feet(tNow, knock, true, n); // the first tick still has ground friction
        int react = theirLatency + 1;
        int hitTick = botTick;
        int len = immunityLength();
        Vec3d eye = p.getEyePos();
        double reach = Interact.reach() - 0.25;
        Vec3d onTarget = Combat.innerPoint(target);
        float hitPart = ExplosionDamage.armour(target, hitR);
        boolean followUp = popChain || punish;
        record Cand(Follow kind, BlockPos b, Entity c, int placeAt, int brk, float raw, double s, boolean ready) {}
        List<Cand> cands = new ArrayList<>();

        // the crystal already there: broken the tick after the hit (they haven't moved on the server yet)
        for (Entity e : w.getEntities()) {
            if (!(e instanceof EndCrystalEntity c) || !c.isAlive() || justBroken(c) || c.squaredDistanceTo(tNow) > 20) continue;
            Integer skip = avoidIds.get(c.getId());
            if (skip != null && skip > botTick) continue;
            if (!breakable(p, c.getBoundingBox())) continue;
            int brk = hitTick + 1;
            Vec3d at = serverAt(flight, tNow, hitTick, react, brk);
            float raw = ExplosionDamage.rawAt(target, at, c.getPos(), BlastMath.CRYSTAL, null);
            float total = hitPart + ExplosionDamage.armour(target, BlastMath.excess(raw, hitR));
            float self = selfApplied(p, ExplosionDamage.rawAt(p, p.getPos(), c.getPos(), BlastMath.CRYSTAL, null), brk, c.getPos());
            Double v = FightMath.value(stance, total, self, brk - hitTick, followUp);
            if (v == null) continue;
            BlockPos under = BlockPos.ofFloored(c.getX(), c.getY() - 0.5, c.getZ());
            cands.add(new Cand(Follow.BREAK, under, c, brk, brk, raw, v + 7, true));
        }

        // a crystal on the base their flight frees first, placed the tick it frees up
        if (botTick - obsidianWindowStart > 60) {
            obsidianWindowStart = botTick;
            obsidianInWindow = 0;
        }
        boolean canObsidian = obsidian.get() && InvUtil.findHotbar(Items.OBSIDIAN, -1) >= 0 && botTick - lastObsidianTick > 6
                && obsidianInWindow < 2; // the same two-per-three-seconds cap as ordinary obsidian
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -3; dy <= 0; dy++) {
            BlockPos b = tPos.add(dx, dy, dz);
            if (avoided(b)) continue;
            boolean ready = isBase(w.getBlockState(b));
            if (!ready && !(canObsidian && dy == 0 && (dx != 0 || dz != 0) && obsidianCellOk(w, p, b))) continue;
            if (tooClose(p, b)) continue;
            Vec3d top = Interact.facePoint(b, Direction.UP, false);
            if (eye.distanceTo(top) > reach || eye.y < top.y + 0.05) continue;
            if (!breakable(p, crystalBox(b)) || !columnFreeOfOthers(w, b)) continue;
            if (!ready) {
                Box cell = new Box(b);
                if (p.getBoundingBox().intersects(cell)) continue;
                boolean taken = false;
                for (Box tb : targetBoxes()) if (tb.intersects(cell)) taken = true;
                if (taken) continue;
            }
            double turn = angleBetween(eye, onTarget, top);
            if (turn > focusCone.tunedD()) continue; // a small flick from them to the spot keeps it fast
            Box column = columnBox(b);
            int placeAt = -1;
            for (int s = hitTick + (ready ? 1 : 2); s <= hitTick + 9; s++) {
                // clear then and for two ticks after: the flick to the spot can take that long, and their
                // flight must not carry them into the column meanwhile (the server would refuse it)
                boolean clear = true;
                for (int k = 0; k <= 2 && clear; k++) {
                    if (Trajectory.box(serverAt(flight, tNow, hitTick, react, s + k)).expand(0.02).intersects(column)) clear = false;
                }
                if (clear) {
                    placeAt = s;
                    break;
                }
            }
            if (placeAt < 0) continue;
            int brk = placeAt + latencyTicks + 1; // it shows up a round trip later and goes off straight away
            Vec3d at = serverAt(flight, tNow, hitTick, react, brk);
            Vec3d center = ExplosionDamage.crystalCenter(b);
            BlockPos solid = ready ? null : b;
            float raw = ExplosionDamage.rawAt(target, at, center, BlastMath.CRYSTAL, null, solid);
            float total = hitPart + ExplosionDamage.armour(target, brk < hitTick + len ? BlastMath.excess(raw, hitR) : raw);
            float self = selfApplied(p, ExplosionDamage.rawAt(p, p.getPos(), center, BlastMath.CRYSTAL, null, solid), brk, center);
            Double v = FightMath.value(stance, total, self, brk - hitTick, followUp);
            if (v == null) continue;
            cands.add(new Cand(Follow.CRYSTAL, b.toImmutable(), null, placeAt, brk, raw, v + 6 - turn * 0.06 - (ready ? 0 : 2), ready));
        }
        if (cands.isEmpty()) return null;
        cands.sort((a, b2) -> Double.compare(b2.s(), a.s()));
        int tries = 0;
        for (Cand c : cands) {
            if (tries++ >= 6) break;
            List<Box> bodies = bodiesSeen(flight, hitTick, react, c.placeAt(), c.brk());
            extraBodies = bodies;
            try {
                if (c.kind() == Follow.BREAK) {
                    if (crystalAim(p, (EndCrystalEntity) c.c()) == null) continue;
                    return new HitPlan(Follow.BREAK, c.b(), c.c(), c.placeAt(), null, c.raw(), c.s(), false, hitR, bodies);
                }
                if (c.ready()) {
                    if (topAim(p, c.b(), true, null) == null) continue;
                    return new HitPlan(Follow.CRYSTAL, c.b(), null, c.placeAt(), null, c.raw(), c.s(), false, hitR, bodies);
                }
                Placements.Plan plan = Placements.plan(c.b(), Blocks.OBSIDIAN, null, false, false);
                if (plan == null || plan.aim() == null) continue;
                return new HitPlan(Follow.CRYSTAL, c.b(), null, c.placeAt(), plan, c.raw(), c.s() + 8, true, hitR, bodies);
            } finally {
                extraBodies = null;
            }
        }
        return null;
    }

    /** Their feet on the server when an action sent at {@code tick} lands, after a hit at {@code hitTick}. */
    private static Vec3d serverAt(Vec3d[] flight, Vec3d before, int hitTick, int react, int tick) {
        int i = tick - hitTick - react;
        return i < 0 ? before : flight[Math.min(i, flight.length - 1)];
    }

    /**
     * Their body as you'll see it while the crystal is placed and broken: your screen shows the
     * server's positions half a trip late, smoothed over a couple of ticks.
     */
    private List<Box> bodiesSeen(Vec3d[] flight, int hitTick, int react, int from, int to) {
        List<Box> out = new ArrayList<>(targetBoxes());
        int lag = latencyTicks / 2 + 2;
        int i0 = Math.max(0, from - hitTick - react - lag), i1 = MathHelper.clamp(to - hitTick - react, 0, flight.length - 1);
        for (int i = i0; i <= i1; i++) out.add(Trajectory.box(flight[i]).expand(0.06));
        return out;
    }

    /** The 1x2 column a crystal on {@code base} needs (vanilla refuses the placement with anything in it). */
    private static Box columnBox(BlockPos base) {
        BlockPos up = base.up();
        return new Box(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
    }

    /** Air above {@code base} and nothing in its column but (maybe) the target, whose body is judged on its own. */
    private boolean columnFreeOfOthers(ClientWorld w, BlockPos base) {
        if (!w.getBlockState(base.up()).isAir()) return false;
        return w.getOtherEntities(null, columnBox(base), e -> e.isAlive() && !e.isSpectator() && e != target && !justBroken(e)).isEmpty();
    }

    /**
     * Raw damage of the opening hit, as the server works it out. The sword's number key and the
     * attack go out in the same tick, and the server only moves your attributes over to the new
     * item at the end of its tick: the hit has the attack damage of what you swapped from (a crystal,
     * an anchor or obsidian has none: the fist's 1) plus the sword's Sharpness, charged as far as your
     * swing is. Already on the sword, it's the sword's whole damage. Strength and Weakness count
     * either way. A light hit is the point: the window it starts swallows almost none of the blast
     * that follows.
     */
    private static float swordHitRaw(ClientPlayerEntity p) {
        int slot = Combat.findSword();
        ItemStack held = p.getMainHandStack();
        float h = Combat.cooldown();
        float base = Combat.isWeapon(held) ? weaponDamage(held) : 1f;
        float bonus = 0f;
        if (slot >= 0) {
            int sharp = Mace.level(p.getInventory().getStack(slot), Enchantments.SHARPNESS);
            if (sharp > 0) bonus = 0.5f * sharp + 0.5f;
        } else {
            int sharp = Mace.level(held, Enchantments.SHARPNESS);
            if (sharp > 0) bonus = 0.5f * sharp + 0.5f;
        }
        var str = p.getStatusEffect(StatusEffects.STRENGTH);
        if (str != null) base += 3f * (str.getAmplifier() + 1);
        var wk = p.getStatusEffect(StatusEffects.WEAKNESS);
        if (wk != null) base -= 4f * (wk.getAmplifier() + 1);
        float f = Math.max(0f, base) * (0.2f + h * h * 0.8f);
        return Math.max(0.05f, f + bonus * h); // even the lightest hit starts their immunity
    }

    /** A weapon's attack damage by its tier (the fist's 1 plus the weapon's own). */
    private static float weaponDamage(ItemStack s) {
        if (s.isOf(Items.NETHERITE_SWORD)) return 8f;
        if (s.isOf(Items.DIAMOND_SWORD)) return 7f;
        if (s.isOf(Items.IRON_SWORD)) return 6f;
        if (s.isOf(Items.STONE_SWORD)) return 5f;
        if (s.isOf(Items.NETHERITE_AXE)) return 10f;
        if (s.isOf(Items.DIAMOND_AXE) || s.isOf(Items.IRON_AXE)) return 9f;
        if (s.isOf(Items.STONE_AXE)) return 9f;
        if (s.isOf(Items.WOODEN_AXE) || s.isOf(Items.GOLDEN_AXE)) return 7f;
        return 4f; // wooden and golden swords
    }

    /** Your yaw if this hit gets sprint knockback (sprinting, swing charged past 90%), else NaN. */
    private static double sprintKnockYaw(ClientPlayerEntity p) {
        return p.isSprinting() && Combat.cooldown() > 0.9f ? p.getYaw() : Double.NaN;
    }

    /** A hit crystal's follow-up ended without its crystal going off. */
    private void followMissed(String why) {
        if (!hcOpen) return;
        hcOpen = false;
        hcLastMiss = why;
        meleeHit();
        if (++hcMissRun >= 2) {
            hcSuspendUntil = botTick + 80; // two in a row: plain crystals and anchors for four seconds
            hcMissRun = 0;
        }
    }

    /** A sword hit with no crystal after it: three in a row and it backs off to crystal distance for a while. */
    private void meleeHit() {
        if (++meleeRun >= 3) {
            spaceUntil = botTick + 60;
            meleeRun = 0;
        }
    }

    /** Something exploded (or was placed to): the fight is moving, not a sword stalemate. */
    private void crystalled() { meleeRun = 0; }

    /** For Diagnostics: how the hit crystals are going. */
    public String hitCrystalReport() {
        if (hcHits == 0) return null;
        String s = "Hit crystals: " + hcHits + " hits, " + hcPlaced + " crystals placed, " + hcBlown + " went off";
        if (!hcLastMiss.isEmpty()) s += "; last miss: " + hcLastMiss;
        if (botTick < hcSuspendUntil) s += " (resting them a moment after two misses)";
        if (botTick < spaceUntil) s += " (backing off: it was only sword hitting)";
        return s;
    }

    /**
     * The hit crystal's planned spot didn't work out: the best other base around them that can be
     * clicked now (past their body as you'll see it), with room for the crystal, worth the most
     * where they'll be when it goes off.
     */
    private Option rescuePlace(ClientPlayerEntity p, ClientWorld w) {
        if (target == null) return null;
        Vec3d eye = p.getEyePos();
        int land = botTick + latencyTicks + 1;
        Vec3d at = feetAt(land);
        BlockPos tp = BlockPos.ofFloored(at);
        double reach = Interact.reach() - 0.25;
        Option best = null;
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -3; dy <= 0; dy++) {
            BlockPos b = tp.add(dx, dy, dz);
            if (avoided(b) || !isBase(w.getBlockState(b)) || tooClose(p, b)) continue;
            Vec3d top = Interact.facePoint(b, Direction.UP, false);
            if (eye.distanceTo(top) > reach || eye.y < top.y + 0.05) continue;
            if (!roomForCrystal(w, b, followBodies) || !breakable(p, crystalBox(b))) continue;
            Vec3d center = ExplosionDamage.crystalCenter(b);
            Blast bl = blast(p, center, BlastMath.CRYSTAL, null, null, at);
            float hit = applied(bl.raw(), land, center), self = selfApplied(p, bl.selfRaw(), land, center);
            if (hit < 2f || self >= myHp - 1f) continue;
            Double v = FightMath.value(stance, hit, self, land - botTick, true);
            double sc = v != null ? v : hit - self;
            if (best != null && sc + 140 <= best.score()) continue;
            extraBodies = followBodies;
            Vec3d aim = topAim(p, b, true, null);
            if (aim == null) aim = topAim(p, b, false, null);
            extraBodies = null;
            if (aim == null) continue;
            best = better(best, new Option(Kind.PLACE, 140 + sc, b, null, null, aim, false, bl.raw(), true));
        }
        return best;
    }

    private void clearFollow() {
        if (hcOpen) followMissed(followWhy);
        followKind = Follow.NONE;
        followBodies = null;
        followAt = -100;
        followUntil = -100;
    }

    /**
     * Your hit landed: what follows it is set up. The hit's knock-up goes into their predicted path
     * at once, and the camera heads for the follow-up's spot this same frame.
     */
    private void startFollow(ClientPlayerEntity p, HitPlan plan) {
        openerTick = botTick;
        kick = Trajectory.meleeKnock(p.getPos(), Combat.serverPos(target), target.isOnGround(), ExplosionDamage.meleeKbRes(target), sprintKnockYaw(p));
        kickTick = botTick;
        pathTick = -1;
        comboTick = botTick;
        clearFollow();
        hcHits++;
        hcOpen = true;
        followWhy = "the follow-up timed out";
        switch (plan.kind()) {
            case CRYSTAL -> {
                comboBase = plan.pos().toImmutable();
                followKind = Follow.CRYSTAL;
                followAt = plan.placeAt();
                followUntil = plan.placeAt() + latencyTicks + 8;
                followBodies = plan.bodies();
                followRaw = plan.raw();
                extraBodies = followBodies;
                Vec3d next = topAim(p, comboBase, true, null);
                extraBodies = null;
                Rotator.aimAtExact(next != null ? next : Interact.facePoint(comboBase, Direction.UP, false));
            }
            case BREAK -> {
                comboBase = plan.pos().toImmutable();
                followBodies = plan.bodies();
                followUntil = botTick + latencyTicks + 6;
                if (plan.crystal() instanceof EndCrystalEntity c) {
                    extraBodies = followBodies;
                    Vec3d a = crystalAim(p, c);
                    extraBodies = null;
                    if (a != null) Rotator.aimAtExact(a);
                }
            }
            case AIRPLACE -> {
                comboBase = null;
                followKind = Follow.AIRPLACE;
                followUntil = botTick + 8;
                followWhy = "no air place spot";
            }
            default -> { }
        }
    }

    /** A crystal on {@code b} would go off right against you. */
    private static boolean tooClose(ClientPlayerEntity p, BlockPos b) {
        return ExplosionDamage.crystalCenter(b).distanceTo(p.getPos()) < 2.6;
    }

    /**
     * Obsidian may go in {@code b}: standing on solid ground (never stacked into pillars or
     * floating at someone's knocked-up feet), free, and not next to you.
     */
    private static boolean obsidianCellOk(ClientWorld w, ClientPlayerEntity p, BlockPos b) {
        if (!w.getBlockState(b).isReplaceable() || !w.getBlockState(b.up()).isAir()) return false;
        BlockPos under = b.down();
        BlockState us = w.getBlockState(under);
        if (us.isOf(Blocks.OBSIDIAN) || us.isOf(Blocks.CRYING_OBSIDIAN)) return false; // that's a pillar starting
        if (!us.isSideSolidFullSquare(w, under, Direction.UP)) return false;
        return !tooClose(p, b) && !p.getBoundingBox().expand(0.6, 0, 0.6).intersects(new Box(b));
    }

    /** Angle between where the target is and {@code aim}, seen from your eyes. */
    private double offFocus(Vec3d eye, Vec3d aim) {
        return angleBetween(eye, target.getBoundingBox().getCenter(), aim);
    }

    /** Too far off the target to click without a give-away flick (a kill is always worth it). */
    private boolean outOfFocus(Vec3d eye, Vec3d aim, boolean kills) {
        return !kills && aim != null && offFocus(eye, aim) > focusCone.tunedD();
    }

    /** Small cost for clicks away from the target: of two similar options, the one in front of them wins. */
    private double focusCost(Vec3d eye, Vec3d aim) {
        if (aim == null) return 0;
        double a = offFocus(eye, aim);
        return a <= 20 ? 0 : (a - 20) * 0.12;
    }

    private static double angleBetween(Vec3d eye, Vec3d a, Vec3d b) {
        Vec3d u = a.subtract(eye).normalize(), v = b.subtract(eye).normalize();
        return Math.toDegrees(Math.acos(MathHelper.clamp(u.dotProduct(v), -1.0, 1.0)));
    }

    /** Obsidian next to them where a crystal on it would be worth it (the new block counted in the blast). */
    private Option obsidianOption(ClientPlayerEntity p, ClientWorld w, boolean followUp) {
        Vec3d eye = p.getEyePos();
        double reach = Interact.reach() - 0.25;
        Option best = null;
        if (!target.isOnGround()) return null; // knocked up or jumping: where they'll land isn't known yet
        BlockPos feet = BlockPos.ofFloored(Combat.serverPos(target));
        int land = Math.max(botTick + latencyTicks + 2, immunityTiming.get() ? theirs.until() : 0); // obsidian, crystal, break
        Vec3d at = feetAt(land);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (dx == 0 && dz == 0) continue;
            BlockPos b = feet.add(dx, 0, dz); // on the ground beside them; the crystal goes on top
            if (avoided(b) || !obsidianCellOk(w, p, b)) continue;
            if (!roomForCrystal(w, b, null)) continue;
            Box cell = new Box(b);
            if (p.getBoundingBox().intersects(cell)) continue;
            boolean taken = false;
            for (Box tb : targetBoxes()) if (tb.intersects(cell)) taken = true;
            if (taken || !breakable(p, crystalBox(b))) continue;
            Placements.Plan plan = Placements.plan(b, Blocks.OBSIDIAN, null, false, false);
            if (plan == null) continue;
            Vec3d top = Interact.facePoint(b, Direction.UP, false);
            if (eye.distanceTo(top) > reach || eye.y < top.y + 0.05) continue;
            if (outOfFocus(eye, plan.aim(), false)) continue;
            Vec3d center = ExplosionDamage.crystalCenter(b);
            Blast d = blast(p, center, BlastMath.CRYSTAL, null, b, at);
            Double s = FightMath.value(stance, applied(d.raw(), land, center), selfApplied(p, d.selfRaw(), land, center), land - botTick, followUp);
            if (s == null) continue;
            s -= 2 + focusCost(eye, plan.aim()); // an extra step
            best = better(best, new Option(Kind.OBSIDIAN, s, b, null, plan, plan.aim(), false, d.raw(), false));
        }
        return best;
    }

    /**
     * Best anchor cell next to them that can be placed, charged and set off from where you stand.
     * Safe anchors are decided on the real numbers: the blast to you is worked out with the
     * glowstone shield in place, and the shield goes up when it saves you real damage (Auto).
     * Every anchor lands no earlier than the end of their immunity (its detonation waits for it).
     */
    private Option bestAnchor(ClientWorld w, ClientPlayerEntity p, Kind kind, boolean followUp) {
        boolean timing = immunityTiming.get();
        Vec3d eye = p.getEyePos();
        double reach = Interact.reach() - 0.3;
        BlockPos around = BlockPos.ofFloored(feetAt(botTick + 2));
        Option best = null;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = 0; dy <= 2; dy++) {
            if (dx == 0 && dz == 0 && dy < 2) continue;
            BlockPos c = around.add(dx, dy, dz);
            if (avoided(c) || !anchorCellFree(w, p, c)) continue;
            Placements.Plan plan = Placements.plan(c, Blocks.RESPAWN_ANCHOR, null, false, false);
            if (plan == null || plan.aim() == null || eye.distanceTo(plan.aim()) > reach) continue;
            if (outOfFocus(eye, plan.aim(), false)) continue;
            Vec3d center = Vec3d.ofCenter(c);
            int openLand = botTick + 2, safeLand = botTick + 3; // place, charge, (shield), set off
            if (timing) {
                openLand = Math.max(openLand, theirs.until());
                safeLand = Math.max(safeLand, theirs.until());
            }
            Blast open = blast(p, center, BlastMath.ANCHOR, c, null, feetAt(openLand));
            float openSelf = selfApplied(p, open.selfRaw(), openLand, center);
            BlockPos shieldCell = AnchorController.shieldCellFor(c);
            boolean shieldable = !safeAnchors.is("Off") && w.getBlockState(shieldCell).isReplaceable() && canDetonate(p, c, shieldCell);
            Blast shut = null;
            float shutSelf = openSelf;
            if (shieldable) {
                shut = blast(p, center, BlastMath.ANCHOR, c, shieldCell, feetAt(safeLand));
                shutSelf = selfApplied(p, shut.selfRaw(), safeLand, center);
            }
            boolean safe;
            if (safeAnchors.is("Always")) {
                if (!shieldable) continue;
                safe = true;
            } else {
                // Auto: the shield when it really saves you something (more when it matters more)
                safe = shieldable && openSelf - shutSelf >= 1.0f && (openSelf > 2.5f || careful || !myTotem);
            }
            if (!safe && !canDetonate(p, c, null)) continue;
            Blast use = safe ? shut : open;
            int land = safe ? safeLand : openLand;
            float self = safe ? shutSelf : openSelf;
            Double v = FightMath.value(stance, applied(use.raw(), land, center), self, land - botTick, followUp);
            if (v == null) continue;
            v -= 1.5 + focusCost(eye, plan.aim()); // an anchor and glowstone
            best = better(best, new Option(kind, v, c, null, plan, plan.aim(), safe, use.raw(), false));
        }
        return best;
    }

    /**
     * Air place double pop: two anchors in one spot, the second air placed into the first's. Worth
     * both blasts: after the first they're popped (1 health + 8 absorption, re-toteming) or that
     * much lower, and the second lands on that. When they land is {@link #airTimes}.
     */
    private Option bestAirPlace(ClientWorld w, ClientPlayerEntity p) {
        Vec3d eye = p.getEyePos();
        double reach = Interact.reach() - 0.4;
        int[] times = airTimes();
        int d1 = times[0], d2 = times[1];
        BlockPos around = BlockPos.ofFloored(feetAt(d1));
        Option best = null;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = 0; dy <= 2; dy++) {
            if (dx == 0 && dz == 0 && dy < 2) continue;
            BlockPos c = around.add(dx, dy, dz);
            if (avoided(c) || !anchorCellFree(w, p, c)) continue;
            Placements.Plan plan = Placements.plan(c, Blocks.RESPAWN_ANCHOR, null, false, false);
            Vec3d center = Vec3d.ofCenter(c);
            if (plan == null || plan.aim() == null || eye.distanceTo(center) > reach) continue;
            if (outOfFocus(eye, plan.aim(), false) || !canDetonate(p, c, null)) continue;
            Blast b1 = blast(p, center, BlastMath.ANCHOR, c, null, feetAt(d1));
            float a1 = applied(b1.raw(), d1, center), s1 = selfApplied(p, b1.selfRaw(), d1, center);
            Double v1 = FightMath.value(stance, a1, s1, d1 - botTick, true);
            if (v1 == null) continue;
            double v = v1;
            if (!(a1 >= theirHp && !theirTotem)) { // the first one doesn't already kill
                boolean popped = a1 >= theirHp;
                float hp2 = popped ? BlastMath.afterPop() + 1f : Math.max(0.5f, theirHp - a1); // a pop's first regeneration heal by then
                Blast b2 = blast(p, center, BlastMath.ANCHOR, c, null, feetAt(d2));
                float a2 = ExplosionDamage.shielded(target, center) ? 0f : ExplosionDamage.armour(target, b2.raw()); // a fresh window by then
                float s2 = b2.selfRaw() >= NOT_WORTH ? NOT_WORTH : ExplosionDamage.armour(p, b2.selfRaw());
                FightMath.Stance after = new FightMath.Stance(stance.theirHp(), stance.theirTotem(), Math.max(0.5f, myHp - s1), stance.myTotem(),
                        stance.mySpares(), stance.minDamage(), stance.maxSelf(), stance.ratio(), stance.keepHealth(), stance.selfWeight(),
                        stance.goForKills(), true, stance.finisher());
                // two ticks apart is too quick to re-totem in between; a whole window apart is not
                boolean quick = d2 - d1 <= 3;
                Double v2 = FightMath.value(after, a2, s2, d2 - botTick, true, hp2, !popped ? theirTotem : !quick && theirTotem);
                if (v2 != null) v += v2 * 0.8;
            }
            v -= 3 + focusCost(eye, plan.aim()); // two anchors and two glowstone
            best = better(best, new Option(Kind.AIRPLACE, v, c, null, plan, plan.aim(), false, b1.raw(), false));
        }
        return best;
    }

    /**
     * When an air place's two blasts land, as {first, second}. Inside a light hit's window (yours
     * just before it, or anyone's) the first lands as late in it as leaves the second room to land the
     * tick it ends: both count in full (the first for its excess over the hit), two ticks apart.
     * Inside a big hit's window the first waits for it to end and the second comes one window later;
     * with no window running the first starts one and the second lands as it ends.
     */
    private int[] airTimes() {
        return FightMath.airTimes(botTick, immunityTiming.get(), theirs.immuneAt(botTick + 3), theirs.until(), theirs.raw(), LIGHT_HIT, immunityLength());
    }

    /**
     * The air place's first click (between ticks, so it lands like the next tick's actions): see
     * {@link #airTimes}. Its second waits for {@link #immunityOverAt} as usual.
     */
    private boolean det1Ready() {
        PlayerEntity t = target;
        if (t == null || !t.isAlive() || !isEnabled()) return true;
        int at = botTick + 1;
        return FightMath.det1Open(at, immunityTiming.get(), theirs.immuneAt(at), theirs.until(), theirs.raw(), LIGHT_HIT);
    }

    /**
     * Right after a hit on you, your own immunity makes weaker blasts harmless for a few ticks:
     * crystals they could set off on you (in their reach, a real threat to you) that it covers get
     * broken now, with whatever they do to them as a bonus.
     */
    private Option defenseBreak(ClientPlayerEntity p, ClientWorld w, Vec3d eye, Vec3d tNow) {
        Vec3d theirEye = Combat.serverPos(target).add(0, target.getStandingEyeHeight(), 0);
        Option best = null;
        for (Entity e : w.getEntities()) {
            if (!(e instanceof EndCrystalEntity c) || !c.isAlive() || justBroken(c) || c.squaredDistanceTo(p) > 36) continue;
            Integer skip = avoidIds.get(c.getId());
            if (skip != null && skip > botTick) continue;
            if (!breakable(p, c.getBoundingBox())) continue;
            Box cb = c.getBoundingBox();
            if (theirEye.distanceTo(Combat.closestPoint(cb, theirEye)) > 3.8) continue; // they couldn't use it anyway
            float selfRaw = ExplosionDamage.rawAt(p, p.getPos(), c.getPos(), BlastMath.CRYSTAL, null);
            if (selfRaw > mine.raw() - 0.5f) continue; // it would still hurt you now
            float threatToYou = ExplosionDamage.armour(p, selfRaw);
            if (threatToYou < 3f) continue;
            Vec3d aim = crystalAim(p, c);
            if (aim == null || offFocus(eye, aim) > Math.max(90, focusCone.tunedD())) continue;
            float raw = ExplosionDamage.rawAt(target, tNow, c.getPos(), BlastMath.CRYSTAL, null);
            double v = 2 + threatToYou * 0.5 + applied(raw, botTick, c.getPos()) * 0.5 - focusCost(eye, aim);
            BlockPos under = BlockPos.ofFloored(c.getX(), c.getY() - 0.5, c.getZ());
            best = better(best, new Option(Kind.BREAK, v, under, c, null, aim, false, raw, false));
        }
        return best;
    }

    // ------------------------------------------------------------------ pearls

    /**
     * Pearls, used a lot:
     * <ul>
     *   <li><b>Recovery</b>: a blast threw you up (high above the ground, or still rising fast): a
     *   pearl back down beside them. You're on the ground again at once (a pearl landing cancels
     *   the fall too), not hanging in the air over their crystals.</li>
     *   <li><b>In</b>: they're out of reach, or on a ledge or pillar above or below you: a pearl in
     *   beside them, and straight into a hit crystal or a spike on landing.</li>
     * </ul>
     * Landing spots are always beside them (about crystal distance), on solid ground at their height
     * or lower: never on them, never above them, where their crystals would have you.
     */
    private Option pearlOption(ClientPlayerEntity p, double bestScore) {
        if (botTick - lastPearlTick < 25) return null;
        int slot = InvUtil.findHotbar(Items.ENDER_PEARL, -1);
        if (slot < 0 || p.getItemCooldownManager().isCoolingDown(p.getInventory().getStack(slot))) return null;
        ClientWorld w = MinecraftClient.getInstance().world;
        boolean airborne = !p.isOnGround() && !p.isTouchingWater() && !p.isClimbing() && !p.isGliding();
        double h = Math.hypot(target.getX() - p.getX(), target.getZ() - p.getZ());
        double dy = target.getY() - p.getY();
        double height = airborne ? heightAboveGround(w, p) : 0;
        boolean recover = pearlRecover.get() && airborne && (height >= 4.0 || (p.getVelocity().y > 0.35 && height >= 1.5)) && h < 30;
        boolean ledge = (dy > 2.5 || dy < -3.5) && h < 14; // up on a ledge or pillar, or down below: nothing reaches from here
        boolean allIn = modelOn && intent == dev.wraith.model.Intent.ALL_IN;
        boolean gap = pearlIn.get() && !airborne && (h > pearlRange.tunedD() || ledge || (allIn && h > 4.5)) && h < 26
                && bestScore < (allIn ? 20 : 12) && myHp >= stance.keepHealth() + 2 && !(careful && !aggroMode);
        boolean runner = modelOn && mind.running() && doc.intentGain >= 1f; // Revenant and Oblivion go straight after a runner
        boolean chase = pearlChase.get() && !airborne && h > pearlRange.tunedD() + (runner ? 0 : 4) && h < 30 && bestScore < 6 && !careful;
        // Sentinel: one blast from gone and no hole close: a pearl away, out of their reach (Auto
        // Retreat does it, healing after, when it's on)
        boolean escape = modelOn && doc.escapePearl && intent == dev.wraith.model.Intent.SURVIVE && !recover && h < 7
                && holeIn.get() && findHole(w, p) == null && !p.getBlockPos().equals(hole);
        if (escape && doc.retreatOnSurvive) {
            AutoRetreat ar = WraithClient.get().modules().get(AutoRetreat.class);
            if (ar.isEnabled()) {
                if (!ar.isRetreating()) ar.trigger();
                return null;
            }
        }
        if (!recover && !gap && !chase && !escape) return null;
        boolean far = recover && danger; // thrown up and in danger: back down a little further from them
        int every = recover ? 3 : 5;      // flying, the throw goes stale fast
        if (pearl == null || botTick - pearlSolvedTick > every || pearlForRecovery != recover || pearlFar != far || pearlEscape != escape) {
            pearlForRecovery = recover;
            pearlFar = far;
            pearlEscape = escape;
            pearlSolvedTick = botTick;
            pearl = null;
            Vec3d them = feetAt(botTick + 10); // about when a pearl lands
            int solved = 0;
            if (escape) {
                for (Vec3d spot : escapeSpots(w, p, them)) {
                    if (solved++ >= 3) break;
                    PearlAim.Throw t = PearlAim.solve(p, spot, target, 1.5, -40f, 30f);
                    if (t != null && escapeSafe(t.landing(), them)) {
                        pearl = t;
                        break;
                    }
                }
                return pearl == null ? null : new Option(Kind.PEARL, 45, null, null, null, null, false, 0f, false);
            }
            for (Vec3d spot : pearlSpots(w, p, them, far)) {
                if (solved++ >= (recover ? 2 : 3)) break; // each throw is worked out with vanilla's pearl physics: only the best few
                // coming down, a quick throw (no lob): every tick in the air is a tick over their crystals
                PearlAim.Throw t = recover ? PearlAim.solve(p, spot, target, 1.3, -15f, 85f) : PearlAim.solve(p, spot, target, 1.3);
                if (t != null && pearlLandingOk(t.landing(), them, far)) {
                    pearl = t;
                    break;
                }
            }
            if (pearl == null && recover) pearl = groundPearl(w, p, them); // nowhere beside them: straight back down, toward them
        }
        if (pearl == null) return null;
        return new Option(Kind.PEARL, escape ? 45 : recover ? 40 : allIn && gap ? 22 : 14, null, null, null, null, false, 0f, false);
    }

    /** An escape pearl may come down here: well away from them (out of their crystal reach), safe to stand on. */
    private static boolean escapeSafe(Vec3d land, Vec3d them) {
        return Math.hypot(land.x - them.x, land.z - them.z) >= 6.5 && PearlAim.safeLanding(land);
    }

    /**
     * Where an escape pearl should come down, best first: solid ground 7 to 11 blocks from you on
     * the far side from them, no higher than a few blocks above you, preferring further from them
     * and spots with a wall between (their crystals can't see you there).
     */
    private List<Vec3d> escapeSpots(ClientWorld w, ClientPlayerEntity p, Vec3d them) {
        record S(Vec3d at, double score) {}
        List<S> spots = new ArrayList<>();
        Vec3d away = Move.dir(them, p.getPos());
        Vec3d theirEye = them.add(0, 1.62, 0);
        for (int i = 0; i < 16; i++) {
            double ang = i * Math.PI / 8;
            Vec3d dir = new Vec3d(Math.cos(ang), 0, Math.sin(ang));
            if (dir.dotProduct(away) < 0.2) continue; // never back past them
            for (double r : new double[]{7.0, 9.0, 11.0}) {
                Vec3d ground = groundAt(w, p.getX() + dir.x * r, p.getY() + 3.0, p.getZ() + dir.z * r, 8);
                if (ground == null || !PearlAim.safeLanding(ground)) continue;
                double fromThem = Math.hypot(ground.x - them.x, ground.z - them.z);
                if (fromThem < 6.5) continue;
                BlockHitResult cover = w.raycast(new RaycastContext(theirEye, ground.add(0, 1.0, 0), RaycastContext.ShapeType.COLLIDER,
                        RaycastContext.FluidHandling.NONE, p));
                boolean hidden = cover.getType() == HitResult.Type.BLOCK;
                spots.add(new S(ground, -fromThem - (hidden ? 4 : 0) + Math.abs(ground.y - p.getY()) * 0.5));
            }
        }
        spots.sort((a, b) -> Double.compare(a.score(), b.score()));
        List<Vec3d> out = new ArrayList<>();
        for (S s : spots) out.add(s.at());
        return out;
    }

    /** A pearl may come down here: beside them (not on them), no higher than their feet, safe to stand on. */
    private static boolean pearlLandingOk(Vec3d land, Vec3d them, boolean far) {
        double hd = Math.hypot(land.x - them.x, land.z - them.z);
        return hd >= (far ? 3.4 : 1.9) && hd <= (far ? 5.6 : 4.6) && pearlSafe(land, them);
    }

    /** The rule every pearl keeps: never on them, never above them, never into lava or the void. */
    private static boolean pearlSafe(Vec3d land, Vec3d them) {
        double hd = Math.hypot(land.x - them.x, land.z - them.z);
        return hd >= 1.9 && land.y <= them.y + 0.7 && land.y >= them.y - 4.5 && PearlAim.safeLanding(land);
    }

    /**
     * A recovery pearl for when nothing beside them works: onto the ground under you, a little
     * toward them (still never on them or above them).
     */
    private PearlAim.Throw groundPearl(ClientWorld w, ClientPlayerEntity p, Vec3d them) {
        Vec3d toward = Move.dir(p.getPos(), them);
        for (double step : new double[]{2.5, 0.0}) {
            Vec3d g = groundAt(w, p.getX() + toward.x * step, p.getY(), p.getZ() + toward.z * step, 24);
            if (g == null || g.y > them.y + 0.7 || Math.hypot(g.x - them.x, g.z - them.z) < 1.9 || !PearlAim.safeLanding(g)) continue;
            PearlAim.Throw t = PearlAim.solve(p, g, target, 1.5, -15f, 89f);
            if (t != null && t.landing().y <= them.y + 0.7 && Math.hypot(t.landing().x - them.x, t.landing().z - them.z) >= 1.9
                    && PearlAim.safeLanding(t.landing())) return t;
        }
        return null;
    }

    /**
     * Where a pearl should come down, best first: on solid ground around them at crystal distance
     * (in sword reach when hit crystals are on, a little further when you're in danger), at their
     * height or lower, on your side of them rather than behind them, and not much lower than them.
     */
    private List<Vec3d> pearlSpots(ClientWorld w, ClientPlayerEntity p, Vec3d them, boolean far) {
        record S(Vec3d at, double score) {}
        List<S> spots = new ArrayList<>();
        Vec3d toMe = Move.dir(them, p.getPos());
        double[] radii = far ? new double[]{4.2, 4.8} : new double[]{2.6, 3.0, 3.4};
        double ideal = far ? 4.5 : hitFirst.get() ? 2.7 : 3.0;
        for (int i = 0; i < 12; i++) {
            double ang = i * Math.PI / 6;
            Vec3d dir = new Vec3d(Math.cos(ang), 0, Math.sin(ang));
            for (double r : radii) {
                Vec3d ground = groundAt(w, them.x + dir.x * r, them.y + 0.6, them.z + dir.z * r, 4);
                if (ground == null || ground.y > them.y + 0.6) continue; // never above them
                if (!PearlAim.safeLanding(ground)) continue;
                double side = 1.0 - dir.dotProduct(toMe); // 0 on your side, 2 behind them
                spots.add(new S(ground, Math.abs(r - ideal) + (them.y - ground.y) * 0.35 + side * 0.8));
            }
        }
        spots.sort((a, b) -> Double.compare(a.score(), b.score()));
        List<Vec3d> out = new ArrayList<>();
        for (S s : spots) out.add(s.at());
        return out;
    }

    /**
     * Standing spot under ({@code x}, {@code fromY}, {@code z}): falling straight down through open
     * space at most {@code depth} blocks to the first floor with room for a player. Null if the start
     * is inside a wall, there's no floor in range, or the floor is lava or fire.
     */
    private static Vec3d groundAt(ClientWorld w, double x, double fromY, double z, int depth) {
        BlockPos start = BlockPos.ofFloored(x, fromY, z);
        for (int i = 0; i <= depth; i++) {
            BlockPos feet = start.down(i);
            BlockState fs = w.getBlockState(feet);
            if (!fs.getCollisionShape(w, feet).isEmpty()) return null; // a wall (or the ground) where you'd be
            if (fs.isOf(Blocks.LAVA) || fs.isOf(Blocks.FIRE)) return null;
            if (!w.getBlockState(feet.up()).getCollisionShape(w, feet.up()).isEmpty()) continue; // no headroom here
            BlockPos below = feet.down();
            BlockState bs = w.getBlockState(below);
            var shape = bs.getCollisionShape(w, below);
            if (shape.isEmpty()) continue; // keep falling
            if (bs.isOf(Blocks.LAVA) || bs.isOf(Blocks.MAGMA_BLOCK)) return null;
            return new Vec3d(x, below.getY() + shape.getMax(Direction.Axis.Y), z);
        }
        return null;
    }

    /** How far you are above the ground under you (20 if it's further than that). */
    private static double heightAboveGround(ClientWorld w, ClientPlayerEntity p) {
        Vec3d from = p.getPos();
        BlockHitResult r = w.raycast(new RaycastContext(from, from.add(0, -20, 0), RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.ANY, p));
        return r.getType() == HitResult.Type.MISS ? 20 : from.y - r.getPos().y;
    }

    // ------------------------------------------------------------------ doing it

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || mc.world == null) return;
        botTick++;
        if (botTick % 40 == 0) {
            avoid.values().removeIf(t -> t <= botTick);
            avoidIds.values().removeIf(t -> t <= botTick);
            placedBases.values().removeIf(t -> botTick - t > 200);
        }
        AutoAirPlace ap = WraithClient.get().modules().get(AutoAirPlace.class);
        if (ap.isBusy() && !ap.isEnabled()) ap.drive(); // our air place, with its module off: we run it
        // the target stays put while one of our anchors or air places is half-way (their timing is theirs)
        boolean committed = (ownJob && AnchorController.isJobRunning()) || ap.isBusy();
        if (!committed || target == null || !target.isAlive()) target = pickTarget(p);
        fightTick(target);
        if (target == null) {
            if (current != null) Rotator.stop();
            current = null;
            pendingBase = null;
            comboBase = null;
            stopDriving();
            return;
        }
        read(p); // every tick, busy or not: no hurt flash may be missed
        if (busyElsewhere(mc)) {
            if (driving && ap.isBusy() && Move.claim(this)) Move.drive(Vec3d.ZERO, false); // stand still for its clicks
            else stopDriving();
            return;
        }
        if (AnchorController.isRunning()) {
            // an anchor is mid-way: stand still so its flicks land
            if (driving && Move.claim(this)) Move.drive(Vec3d.ZERO, false);
            return;
        }
        aimCache.clear();
        hittables = mc.world.getOtherEntities(p, p.getBoundingBox().expand(7), e -> e.canHit() && !e.isSpectator() && e.isAlive());
        Rotator.configure(aimSpeed.tuned(), 0f, true);

        Option o = choose(p);
        // the same move as last tick: keep count; a move whose aim never lands is dropped quickly
        // (and that spot skipped for a moment), and the next best one goes this same tick
        if (o != null && current != null && same(o, current)) currentTicks++;
        else currentTicks = 0;
        if (o != null && currentTicks > patience(o)) {
            fail(o, 30);
            if (o.kind() == Kind.HIT) openerTick = botTick;
            o = choose(p);
            currentTicks = 0;
        }
        if (o == null) {
            o = prepBase(p, mc.world); // never idle: get the next window ready
            if (o != null) lastPrepTick = botTick;
        }
        current = o;
        if (o == null || o.kind() != Kind.PEARL) {
            pearlAimTicks = 0;
            aimedPearl = null;
        }
        noOptionTicks = o == null ? noOptionTicks + 1 : 0;
        position(mc, p);

        if (o == null) {
            if (restAim != null) Rotator.aimAtExact(restAim);
            else Rotator.stop();
            return;
        }
        switch (o.kind()) {
            case ANCHOR, ANCHOR_EXISTING, SPIKE, AIRPLACE -> { } // the anchor engine / air place do their own flicks
            case HIT, AXE -> Rotator.aimAtExact(Combat.innerPoint(target)); // they move: keep the flick on them
            case PEARL -> {
                if (pearl != aimedPearl || !Rotator.isActive()) Rotator.aimAngles(pearl.yaw(), pearl.pitch());
                aimedPearl = pearl;
            }
            default -> Rotator.aimAtExact(o.aim());
        }
        act(mc, p, o);
    }

    private static boolean same(Option a, Option b) {
        if (a.kind() != b.kind()) return false;
        if (a.entity() != null || b.entity() != null) return a.entity() == b.entity();
        return a.pos() == null ? b.pos() == null : a.pos().equals(b.pos());
    }

    /** Ticks a move may wait for its aim before it's dropped for another. */
    private static int patience(Option o) {
        return switch (o.kind()) {
            case BREAK, PLACE -> 4;
            case OBSIDIAN -> 5;
            case HIT, AXE -> 6;
            case PEARL -> 20;
            default -> 3;
        };
    }

    /** The anchor gate: set it off once their damage immunity is over (or they're gone). */
    private boolean immunityOver() { return immunityOverAt(botTick); }

    /** Same, for a click that lands like an action sent at {@code tick} (a click between ticks counts as the next one). */
    private boolean immunityOverAt(int tick) {
        PlayerEntity t = target;
        return t == null || !t.isAlive() || !isEnabled() || !immunityTiming.get() || !theirs.immuneAt(tick);
    }

    /** One of your anchors went off at {@code cell}: their window starts, and the blast throws them. */
    private void anchorBlast(BlockPos cell, float raw, int tick) {
        dealt(raw, tick);
        crystalled();
        if (target == null || !target.isAlive()) return;
        Vec3d k = ExplosionDamage.knockback(target, feetAt(tick), Vec3d.ofCenter(cell), BlastMath.ANCHOR, cell);
        if (k.lengthSquared() > 0.0025) {
            kick = k;
            kickTick = tick;
            pathTick = -1;
        }
    }

    private void act(MinecraftClient mc, ClientPlayerEntity p, Option o) {
        switch (o.kind()) {
            case BREAK -> {
                Entity c = o.entity();
                if (!Input.aimingAt(c)) return; // clicked the moment the crosshair is on it
                if (weak(p) && !Combat.isWeapon(p.getMainHandStack())) {
                    int sword = Combat.findSword();
                    if (sword < 0 || !Mace.swapAttack(sword, c, p.getInventory().selectedSlot)) return;
                } else if (!Combat.attackRaw(c)) {
                    return;
                }
                lastBroken = c.getId();
                lastBrokenTick = botTick;
                dealt(o.raw());
                // it hits you too: your own window counts from now (a little low, it only decides what can't hurt you)
                float selfRaw = ExplosionDamage.rawAt(p, p.getPos(), c.getPos(), BlastMath.CRYSTAL, null);
                if (selfRaw > 0f) mine.own(botTick, selfRaw * 0.95f, immunityLength() - 1);
                // the blast throws them (unless their blast protection stops it): their path bends now,
                // a round trip before it shows in their movement
                Vec3d k = ExplosionDamage.knockback(target, feetAt(botTick), c.getPos(), BlastMath.CRYSTAL, null);
                if (k.lengthSquared() > 0.0025) {
                    kick = k;
                    kickTick = botTick;
                    pathTick = -1;
                }
                lastCrystalTick = botTick;
                fightBreaks++;
                fightDealt += o.raw();
                crystalled();
                if (o.pos() != null && o.pos().equals(comboBase)) {
                    comboBase = null; // hit crystal done: straight on to the spike or the next hit
                    if (hcOpen) {
                        hcBlown++;
                        hcMissRun = 0;
                        hcOpen = false;
                    }
                    clearFollow();
                }
                current = null;
                // the next crystal goes on the same spot: the aim through the old one already serves it
            }
            case PLACE -> {
                if (!Input.aimingAt(o.pos(), Direction.UP)) return;
                int slot = InvUtil.findHotbar(Items.END_CRYSTAL, -1);
                if (slot < 0 || !InvUtil.canSwitch(slot)) return;
                if (!Interact.use(slot, (BlockHitResult) mc.crosshairTarget)) return;
                chainBase = o.pos();
                pendingBase = o.pos().toImmutable();
                pendingTick = botTick;
                placedBases.put(pendingBase, botTick);
                fightPlaces++;
                crystalled();
                if (o.combo() && hcOpen) {
                    hcPlaced++;
                    followWhy = "the crystal never showed up (the server refused the spot) or never went off";
                    followUntil = Math.max(followUntil, botTick + latencyTicks + 6);
                }
                if (theirs.immuneAt(botTick)) windowPlaced++;
                current = null;
            }
            case OBSIDIAN -> {
                BlockHitResult hit = o.plan().hit();
                if (hit == null || !Input.aimingAt(hit.getBlockPos(), hit.getSide())) return;
                int slot = InvUtil.findHotbar(Items.OBSIDIAN, -1);
                if (slot < 0 || !InvUtil.canSwitch(slot)) return;
                if (!Interact.use(slot, hit)) return;
                lastObsidianTick = botTick;
                obsidianInWindow++;
                chainBase = o.pos();
                current = null;
                // a hit crystal's obsidian: on to the hit (the camera turns to them now);
                // otherwise the crystal goes straight on it
                Rotator.aimAtExact(o.combo() ? Combat.innerPoint(target) : Interact.facePoint(o.pos(), Direction.UP, false));
            }
            case HIT -> {
                if (!Input.aimingAt(target)) return;
                HitPlan plan = plannedHit;
                int cur = p.getInventory().selectedSlot;
                // Always the sword: its number key and the attack key go out together this tick, and the
                // switch back (to what the follow-up needs: crystals, or the anchor for an air place) is
                // first thing next tick, one number key a tick.
                int back = cur;
                if (plan != null) {
                    int need = InvUtil.findHotbar(plan.kind() == Follow.AIRPLACE ? Items.RESPAWN_ANCHOR : Items.END_CRYSTAL, -1);
                    if (need >= 0) back = need;
                }
                int sword = Combat.findSword();
                boolean ok;
                if (sword >= 0 && sword != cur) {
                    ok = Mace.swapAttack(sword, target, back);
                } else {
                    ok = Combat.attackRaw(target); // already on the sword (or no sword at all: the hand still knocks them up)
                    if (ok && back != cur) InvUtil.selectBack(back);
                }
                if (!ok) return;
                dealt(o.raw());
                fightHits++;
                current = null;
                if (plan != null) startFollow(p, plan);
                else meleeHit(); // a plain sword hit
            }
            case AXE -> {
                if (!Input.aimingAt(target)) return;
                int axe = Mace.findAxe();
                if (axe < 0) return;
                int cur = p.getInventory().selectedSlot;
                int crystalSlot = InvUtil.findHotbar(Items.END_CRYSTAL, -1);
                int back = crystalSlot >= 0 ? crystalSlot : cur;
                boolean ok = axe == cur ? Combat.attackRaw(target) : Mace.swapAttack(axe, target, back);
                if (!ok) return;
                axeTick = botTick;
                current = null;
            }
            case ANCHOR, SPIKE -> {
                int trigger = detonateSlot(p);
                if (trigger < 0 || !anchorCellFree(mc.world, p, o.pos())) {
                    fail(o, 40);
                    current = null;
                    return;
                }
                float raw = o.raw();
                AnchorController.jobAimSpeed = aimSpeed.tuned();
                BlockPos cell = o.pos();
                if (AnchorController.startJob(o.plan(), trigger, 1, 1, o.safe(), this::immunityOver, ok -> {
                    ownJob = false;
                    if (ok) fightAnchors++;
                    if (ok) anchorBlast(cell, raw, botTick);
                    else fail(o, 40);
                })) {
                    ownJob = true;
                } else {
                    AnchorController.jobAimSpeed = 0;
                    fail(o, 40);
                }
                current = null;
            }
            case AIRPLACE -> {
                AutoAirPlace ap = WraithClient.get().modules().get(AutoAirPlace.class);
                float raw = o.raw();
                BlockPos cell = o.pos();
                boolean timed = immunityTiming.get() && doublePop.get();
                // the first blast late in a light hit's window (or once a big one is over), the second the
                // tick the window ends; the first click goes out between ticks, landing like the next tick's
                boolean started = ap.startAt(cell, timed ? this::det1Ready : null, timed ? () -> immunityOverAt(botTick) : null,
                        n -> anchorBlast(cell, raw, n == 1 ? botTick + 1 : botTick));
                if (!started) fail(o, 40);
                if (o.combo()) {
                    if (started && hcOpen) {
                        hcBlown++;
                        hcMissRun = 0;
                        hcOpen = false;
                    }
                    clearFollow();
                }
                current = null;
            }
            case ANCHOR_EXISTING -> {
                int trigger = detonateSlot(p);
                float raw = o.raw();
                AnchorController.jobAimSpeed = aimSpeed.tuned();
                BlockPos cell = o.pos();
                if (trigger >= 0 && AnchorController.startExistingJob(cell, trigger, 1, false, this::immunityOver, ok -> {
                    ownJob = false;
                    if (ok) anchorBlast(cell, raw, botTick);
                    else fail(o, 40);
                })) {
                    ownJob = true;
                } else {
                    AnchorController.jobAimSpeed = 0;
                    fail(o, 40);
                }
                current = null;
            }
            case PEARL -> {
                if (pearl == null || ++pearlAimTicks > 20) {
                    pearl = null;
                    pearlAimTicks = 0;
                    current = null;
                    return;
                }
                if (Math.abs(MathHelper.wrapDegrees(p.getYaw() - pearl.yaw())) > 0.6f || Math.abs(p.getPitch() - pearl.pitch()) > 0.6f) return;
                if (!safeToUse(mc)) return; // right click would open or set off whatever you're looking at
                // the throw as it stands this instant (where you are, how you last moved, where you
                // look) must come down where it was meant to: beside them, never on or above them
                int[] flight = new int[1];
                Vec3d land = PearlAim.simulate(p, p.getYaw(), p.getPitch(), target, flight);
                Vec3d themThen = feetAt(botTick + Math.max(1, flight[0]));
                if (land == null || land.distanceTo(pearl.landing()) > 1.5 || !(pearlEscape ? escapeSafe(land, themThen) : pearlSafe(land, themThen))) {
                    pearlSolvedTick = -100; // gone stale: worked out again next tick
                    return;
                }
                int slot = InvUtil.findHotbar(Items.ENDER_PEARL, -1);
                if (slot < 0 || !InvUtil.canSwitch(slot)) return;
                int prev = p.getInventory().selectedSlot;
                if (!Interact.useItem(slot)) return;
                InvUtil.selectBack(prev);
                lastPearlTick = botTick;
                if (!pearlEscape) pearlInUntil = botTick + flight[0] + 30; // on landing: straight into a hit crystal, spike or air place
                pearl = null;
                pearlAimTicks = 0;
                current = null;
            }
        }
    }

    /** Right clicking now won't open, ring or set off the block under your crosshair. */
    private static boolean safeToUse(MinecraftClient mc) {
        if (!(mc.crosshairTarget instanceof BlockHitResult bhr) || mc.crosshairTarget.getType() != HitResult.Type.BLOCK) return true;
        BlockState s = mc.world.getBlockState(bhr.getBlockPos());
        if (s.isOf(Blocks.RESPAWN_ANCHOR) || s.hasBlockEntity() || s.createScreenHandlerFactory(mc.world, bhr.getBlockPos()) != null) return false;
        var b = s.getBlock();
        return !(b instanceof BedBlock || b instanceof DoorBlock || b instanceof TrapdoorBlock || b instanceof FenceGateBlock
                || b instanceof ButtonBlock || b instanceof LeverBlock);
    }

    // ------------------------------------------------------------------ positioning

    private void stopDriving() {
        if (driving) Move.releaseMovement();
        driving = false;
    }

    /**
     * Where to stand: in reach of them when a hit crystal is due, otherwise at crystal distance
     * (closer when anchoring, never on top of them), on a slow strafe, closing in when nothing
     * reaches, and stepping away from blasts that could hurt you: crystals and charged anchors
     * already down, and bases near you they could crystal. When another spot nearby lets your
     * crystals do clearly more (they're up on a ledge, behind cover, or the bases near them can't
     * be clicked from here), it walks there, stepping up a block when it has to. In danger, into a
     * hole if one is close. Never walks off drops.
     */
    private void position(MinecraftClient mc, ClientPlayerEntity p) {
        if (positioning.is("Off") || !Move.claim(this)) {
            stopDriving();
            return;
        }
        driving = true;
        Vec3d me = p.getPos(), them = target.getPos();
        if (current != null && current.kind() == Kind.PEARL && p.isOnGround()) {
            Move.drive(Vec3d.ZERO, false); // still for the throw: your movement goes into the pearl
            return;
        }
        // when to shelter: in real danger (Oblivion only without a totem in hand; Sentinel already
        // when it's careful or regrouping, and it fights on from the hole)
        boolean shelter = danger;
        if (modelOn && doc.holeLate) shelter = danger && !myTotem;
        if (modelOn && doc.holeEarly) shelter |= careful || intent.defensive();
        if (holeIn.get() && shelter) {
            BlockPos h = findHole(mc.world, p);
            if (h != null) {
                Vec3d c = Vec3d.ofBottomCenter(h);
                double d = Math.hypot(c.x - me.x, c.z - me.z);
                if (!h.equals(holeHeading)) {
                    holeHeading = h;
                    holeHeadingSince = botTick;
                    holeHeadingDist = d;
                } else if (botTick - holeHeadingSince > 30 && d > holeHeadingDist - 0.5 && !p.getBlockPos().equals(h)) {
                    badHoles.put(h, botTick + 200); // no closer after a second and a half: something's in the way
                    hole = null;
                    holeTick = -100;
                    holeHeading = null;
                    h = null;
                }
                if (h != null) {
                    if (p.getBlockPos().equals(h) && d < 0.25) Move.drive(Vec3d.ZERO, false); // in it: stay
                    else Move.drive(Move.dir(me, c), false);
                    return;
                }
            }
        }
        Vec3d seek = findSeekSpot(mc.world, p);
        if (seek != null) {
            Vec3d d = Move.dir(me, seek);
            if (Math.hypot(seek.x - me.x, seek.z - me.z) > 0.35 && !Move.unsafe(d, 1.0, 3)) {
                Move.drive(d, false);
                // a block up on the way: jump onto it
                if (seek.y > me.y + 0.5 && p.isOnGround() && p.horizontalCollision) Move.jump();
                return;
            }
        }
        double dist = Math.hypot(them.x - me.x, them.z - me.z);
        Vec3d toward = Move.dir(me, them);
        double want = wantHit ? 3.0 : preferAnchors ? anchorDist.tunedD() : crystalDist.tunedD();
        if (!wantHit) want += doc.standOff; // the model's distance: Sentinel further back, Oblivion right on them
        if (botTick < spaceUntil) want = Math.max(want, crystalDist.tunedD() + 0.3); // out of a sword-only stalemate: crystal distance
        if (careful && !wantHit) want += 0.6; // a little further from their blasts
        else if (aggroMode && !wantHit) want -= 0.3; // leaning in: more spots reach them
        if (noOptionTicks > doc.closeInAfter) want = Math.max(2.6, want - 0.9); // nothing reaches them from here: close in
        if (modelOn) want = Math.max(2.6, want); // never on top of them (their crystals would hit you as hard)
        int forward = dist > want + 0.3 ? 1 : dist < want - 0.45 ? -1 : 0;
        if (--strafeLeft <= 0) {
            strafeSide = -strafeSide;
            strafeLeft = Math.max(6, Math.round((15 + java.util.concurrent.ThreadLocalRandom.current().nextInt(22)) * doc.strafeScale));
        }
        if (botTick % 3 == 0 || stepWish == null) stepWish = pickStep(mc, p, me, them, toward, want);
        Move.drive(stepWish, forward > 0 && dist > want + 2);
    }

    /**
     * A spot within a few steps where your crystals would do clearly more to them than from where
     * you stand (null if here is as good). Each obsidian or bedrock base around them is weighed once
     * (what a crystal on it does to them where they are); a spot counts what the best base you could
     * place on and break from there does, plus a little for being in sword reach (hit crystals), minus
     * what they could do to you there and the walk. Rechecked every few ticks.
     */
    private Vec3d findSeekSpot(ClientWorld w, ClientPlayerEntity p) {
        if (botTick - seekTick < 5) return seekSpot;
        seekTick = botTick;
        seekSpot = null;
        if (!crystals.get() || InvUtil.findHotbar(Items.END_CRYSTAL, -1) < 0) return null;
        Vec3d them = Combat.serverPos(target);
        BlockPos tPos = BlockPos.ofFloored(them);
        List<SeekBase> bases = new ArrayList<>();
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -3; dy <= 1; dy++) {
            BlockPos b = tPos.add(dx, dy, dz);
            if (!isBase(w.getBlockState(b)) || !w.getBlockState(b.up()).isAir()) continue;
            float dmg = ExplosionDamage.armour(target, ExplosionDamage.rawAt(target, them, ExplosionDamage.crystalCenter(b), BlastMath.CRYSTAL, null));
            if (dmg < 2f) continue;
            bases.add(new SeekBase(b, Interact.facePoint(b, Direction.UP, false), crystalBox(b), dmg));
        }
        if (bases.isEmpty()) return null;
        Vec3d me = p.getPos();
        List<BlockPos> theirBases = enemyBases(w, p);
        double here = spotValue(p, me, bases, them) - spotDanger(p, me, theirBases) * doc.dangerWeight;
        double bestScore = here + 2.0; // only for clearly more
        Vec3d best = null;
        for (int i = 0; i < 16; i++) {
            double ang = i * Math.PI / 8;
            for (double r : new double[]{2.5, 3.0, 3.5}) {
                double x = them.x + Math.cos(ang) * r, z = them.z + Math.sin(ang) * r;
                if (Math.hypot(x - me.x, z - me.z) > 5) continue;
                Vec3d ground = groundAt(w, x, me.y + 1.1, z, 4); // one block up at most, a few down
                if (ground == null || ground.y > me.y + 1.1 || ground.y < me.y - 3.0) continue;
                if (!walkable(w, me, ground)) continue;
                double s = spotValue(p, ground, bases, them) - spotDanger(p, ground, theirBases) * doc.dangerWeight - Math.hypot(ground.x - me.x, ground.z - me.z) * 0.35;
                if (s > bestScore) {
                    bestScore = s;
                    best = ground;
                }
            }
        }
        seekSpot = best;
        return best;
    }

    private record SeekBase(BlockPos b, Vec3d top, Box crystal, float dmg) {}

    /**
     * A straight walk from {@code from} to {@code to} that works: every half block of the way has a
     * floor with room to stand, at most a block up from the last (a jump) and a few down, no wall.
     */
    private static boolean walkable(ClientWorld w, Vec3d from, Vec3d to) {
        double dist = Math.hypot(to.x - from.x, to.z - from.z);
        int steps = Math.max(1, (int) Math.ceil(dist / 0.5));
        double y = from.y;
        for (int i = 1; i <= steps; i++) {
            double f = (double) i / steps;
            Vec3d g = groundAt(w, from.x + (to.x - from.x) * f, y + 1.1, from.z + (to.z - from.z) * f, 3);
            if (g == null || g.y > y + 1.1 || g.y < y - 3.0) return false;
            y = g.y;
        }
        return true;
    }

    /** What they could do to you standing at {@code feet}, weighed by how much it matters right now. */
    private double spotDanger(ClientPlayerEntity p, Vec3d feet, List<BlockPos> theirBases) {
        float worst = 0f;
        for (BlockPos b : theirBases) worst = Math.max(worst, ExplosionDamage.damageFast(p, feet, ExplosionDamage.crystalCenter(b), BlastMath.CRYSTAL));
        return worst / Math.max(1f, myHp) * (danger ? 6.0 : 2.5);
    }

    /** What standing at {@code feet} offers: the best crystal you could place and break on them from there, and sword reach. */
    private double spotValue(ClientPlayerEntity p, Vec3d feet, List<SeekBase> bases, Vec3d them) {
        Vec3d eye = feet.add(0, p.getStandingEyeHeight(), 0);
        double reach = Interact.reach() - 0.3, eRange = p.getEntityInteractionRange() - 0.15;
        float best = 0f;
        for (SeekBase b : bases) {
            if (eye.y < b.top().y + 0.05 || eye.distanceTo(b.top()) > reach) continue; // its top can't be clicked from here
            if (eye.distanceTo(Combat.closestPoint(b.crystal(), eye)) > eRange) continue; // nor its crystal broken
            if (ExplosionDamage.crystalCenter(b.b()).distanceTo(feet) < 2.6) continue; // right against you
            best = Math.max(best, b.dmg());
        }
        double s = best;
        Box body = Trajectory.box(them);
        if (hitFirst.get() && eye.distanceTo(Combat.closestPoint(body, eye)) <= p.getEntityInteractionRange() - 0.2) s += 3; // hit crystals from here
        return s;
    }

    /** A hole within a few steps (blast-proof on all four sides, solid floor), reachable without a fall. */
    private BlockPos findHole(ClientWorld w, ClientPlayerEntity p) {
        if (botTick - holeTick < 10) return hole;
        holeTick = botTick;
        BlockPos at = p.getBlockPos();
        BlockPos best = null;
        double bestD = 12;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = -1; dy <= 0; dy++) {
            BlockPos c = at.add(dx, dy, dz);
            Integer bad = badHoles.get(c);
            if (bad != null && bad > botTick) continue;
            if (!isHole(w, c)) continue;
            if (target != null && Combat.serverBox(target).intersects(new Box(c))) continue; // theirs
            Vec3d cc = Vec3d.ofBottomCenter(c);
            double d = Math.hypot(cc.x - p.getX(), cc.z - p.getZ());
            if (d > 0.6 && Move.unsafe(Move.dir(p.getPos(), cc), Math.min(d, 2.5), 2)) continue;
            if (d < bestD) {
                bestD = d;
                best = c.toImmutable();
            }
        }
        hole = best;
        return best;
    }

    private static boolean isHole(ClientWorld w, BlockPos c) {
        if (!w.getBlockState(c).getCollisionShape(w, c).isEmpty() || !w.getBlockState(c.up()).getCollisionShape(w, c.up()).isEmpty()) return false;
        if (!w.getBlockState(c.down()).isSideSolidFullSquare(w, c.down(), Direction.UP)) return false;
        for (Direction d : SIDES) {
            if (w.getBlockState(c.offset(d)).getBlock().getBlastResistance() < 600f) return false;
        }
        return true;
    }

    /**
     * Where to step next, reading the ground: the eight directions (and standing still) are scored on
     * keeping the right distance from them, never walking off a drop or into lava, staying out of
     * any loaded crystal's or charged anchor's blast and away from bases they could crystal you on,
     * and keeping a steady strafe.
     */
    private Vec3d pickStep(MinecraftClient mc, ClientPlayerEntity p, Vec3d me, Vec3d them, Vec3d toward, double want) {
        ClientWorld w = mc.world;
        float hp = Math.max(1f, myHp);
        List<Vec3d> blasts = new ArrayList<>();
        List<Float> powers = new ArrayList<>();
        for (Entity e : w.getEntities()) {
            if (e instanceof EndCrystalEntity c && c.squaredDistanceTo(p) < 64) {
                blasts.add(c.getPos());
                powers.add(BlastMath.CRYSTAL);
            }
        }
        BlockPos at = p.getBlockPos();
        for (int dx = -4; dx <= 4; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -4; dz <= 4; dz++) {
            BlockPos b = at.add(dx, dy, dz);
            BlockState st = w.getBlockState(b);
            if (st.isOf(Blocks.RESPAWN_ANCHOR) && st.get(RespawnAnchorBlock.CHARGES) > 0 && !AnchorController.isGhost(b)) {
                blasts.add(Vec3d.ofCenter(b));
                powers.add(BlastMath.ANCHOR);
            }
        }
        List<BlockPos> theirBases = enemyBases(w, p);
        double threatWeight = (danger ? 5.0 : 2.0) * doc.dangerWeight; // Sentinel keeps cover, Oblivion shrugs it off
        Vec3d side = Move.side(toward, strafeSide);
        Vec3d best = Vec3d.ZERO;
        double bestCost = Double.MAX_VALUE;
        for (int i = -1; i < 8; i++) {
            Vec3d d = i < 0 ? Vec3d.ZERO : new Vec3d(Math.cos(i * Math.PI / 4), 0, Math.sin(i * Math.PI / 4));
            if (i >= 0 && Move.unsafe(d, 1.2, 3)) continue;
            Vec3d c = me.add(d.multiply(1.2));
            double dist = Math.hypot(them.x - c.x, them.z - c.z);
            double cost = Math.abs(dist - want) * 1.5;
            for (int k = 0; k < blasts.size(); k++) {
                float dmg = ExplosionDamage.damageFast(p, c, blasts.get(k), powers.get(k));
                cost += dmg / hp * 6.0;
            }
            float worst = 0f;
            for (BlockPos b : theirBases) worst = Math.max(worst, ExplosionDamage.damageFast(p, c, ExplosionDamage.crystalCenter(b), BlastMath.CRYSTAL));
            cost += worst / hp * threatWeight;
            if (i >= 0 && d.dotProduct(side) > 0.5) cost -= 0.5; // keep the strafe going (beats standing still at the right distance)
            if (cost < bestCost) {
                bestCost = cost;
                best = d;
            }
        }
        return best;
    }

    @Override
    public String getSuffix() {
        if (target == null) return null;
        String armour = kbRes >= 0.99f ? "DBP" : kbRes > 0f ? "SBP" : "No BP";
        if (modelOn) return armour + " · " + intent.title.toLowerCase(java.util.Locale.ROOT); // what the model is doing
        String mood = !nitroMode.isEmpty() ? " " + nitroMode : popChain ? " pop" : windowOpen ? " punish" : careful ? " safe" : aggroMode ? " aggro" : "";
        return armour + mood;
    }

    @Override
    protected void onFrame(float dt) {
        AutoAirPlace ap = WraithClient.get().modules().get(AutoAirPlace.class);
        if (ap.isBusy() && !ap.isEnabled()) ap.frame(); // its double click goes out on frames
    }

    @Override
    public void onWorldChange() {
        fightWith = null; // a new world: whatever was going on is over (no report for a dimension change)
        avoid.clear();
        avoidIds.clear();
        placedBases.clear();
        badHoles.clear();
        crystalsLastTick.clear();
        gone.clear();
        pops.clear();
        reset();
        driving = false;
        ownJob = false;
    }
}
