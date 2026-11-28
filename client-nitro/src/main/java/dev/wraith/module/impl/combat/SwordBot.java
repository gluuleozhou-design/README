package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Crits;
import dev.wraith.combat.Duel;
import dev.wraith.combat.Input;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Mace;
import dev.wraith.combat.Move;
import dev.wraith.combat.Rotator;
import dev.wraith.combat.Rules;
import dev.wraith.combat.SwordMath;
import dev.wraith.combat.TargetFilter;
import dev.wraith.combat.Tracker;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Sword Bot: fights sword duels for you through your mouse and your movement keys, timing every
 * step from vanilla's own numbers ({@link SwordMath}).
 * <ul>
 *   <li><b>Spacing</b>: every tick it plans the next second of moving in and out (vanilla's
 *   acceleration and friction for both of you), so it's in reach the very tick its sword is
 *   charged, and out of their reach (with room for their ping) while theirs is charged and its own
 *   isn't. Charged first: it walks straight in. Both charged, face to face (hit select): it waits
 *   just outside their reach and hits the tick they step in.</li>
 *   <li><b>Combos</b>: after a hit it reads where the knockback throws them and chases so it's back
 *   in reach as the sword charges. Sprint knockback throws someone about five blocks in 12 ticks
 *   (out of reach by the next charge), a plain hit about three, so combos are kept with
 *   non-sprint hits and crits: the server already turned your sprint off with the first hit, and
 *   holding sprint keeps it off on the server while you stay fast.</li>
 *   <li><b>Knockback hits</b> when they're worth more: a W-tap tells the server you sprint again,
 *   so the next hit throws them, to knock them off a ledge, or to make room when they're
 *   comboing you and you're lower.</li>
 *   <li><b>Crits</b>: a jump lands its hit on the way down (ticks 7 to 11 after the jump), so it
 *   jumps when that lines up with the charge and they'll be in reach. Hit on the ground: it jump
 *   resets into them and crits on the way down at any charge over 90% (punish crits).</li>
 *   <li><b>Taps</b>: S-tap after a hit when they could trade (charged and facing you), W-tap
 *   before a knockback hit, nothing during a crit combo.</li>
 *   <li><b>Jump resets</b>: the tick a hit lands on the ground, a sprint jump straight at them (the
 *   jump's push towards them eats the knockback), never off a ledge.</li>
 *   <li><b>Being comboed</b>: strafes hard out of their crosshair and hits back the moment it can.</li>
 *   <li><b>Shields</b>: an axe swap takes a raised shield down; with a shield in your offhand it
 *   blocks while their weapon is charged and yours isn't.</li>
 *   <li><b>1.8 rules</b>: no charge to wait for, so it clicks at your CPS (never over 20, 30 ms
 *   apart) with the real hit landing the tick their damage immunity ends, W-taps every hit for
 *   knockback combos and block-hits if you like.</li>
 * </ul>
 * It aims like a hand, swings only when vanilla's crosshair is on them, and stands back for Auto
 * Retreat, eating, Auto Totem and Crystal Bot. Press a movement key yourself and it hands you the
 * keys for a moment.
 */
public final class SwordBot extends Module {
    public final TargetFilter targets = new TargetFilter(false);
    public final NumberSetting range = add(new NumberSetting("Range", "Engage players this close", 10, 4, 24, 0.5).suffix(" blocks"));
    public final ModeSetting style = add(new ModeSetting("Style",
            "Adaptive: crit combos while you have the upper hand, knockback hits to knock them off ledges or make room when they're winning. Crits: always crit. Knockback: sprint hits every time",
            "Adaptive", "Adaptive", "Crits", "Knockback"));
    public final BooleanSetting spacing = add(new BooleanSetting("Spacing",
            "Plan moving in and out: in reach the tick your sword is charged, out of their reach while theirs is and yours isn't", true));
    public final BooleanSetting hitSelect = add(new BooleanSetting("Hit select",
            "Both charged, face to face: wait just outside their reach and hit the tick they step in", true));
    public final ModeSetting critJumps = add(new ModeSetting("Crit jumps",
            "Smart: jump so the hit lands on the way down when it lines up with your charge and they can't answer it. Always: whenever it lines up",
            "Smart", "Off", "Smart", "Always"));
    public final BooleanSetting punish = add(new BooleanSetting("Punish crits", "Hit on the ground: jump reset into them, then crit on the way down (any charge over 90%)", true));
    public final BooleanSetting jumpReset = add(new BooleanSetting("Jump reset", "Sprint jump at them the tick a hit lands: less knockback", true));
    public final ModeSetting taps = add(new ModeSetting("Combo taps",
            "Smart: S-tap when they could trade, W-tap before a knockback hit, nothing during a crit combo",
            "Smart", "Off", "W-Tap", "S-Tap", "Smart"));
    public final BooleanSetting edgeKnock = add(new BooleanSetting("Knock off edges", "Knockback hits when there's a drop, lava or the void behind them", true));
    public final BooleanSetting strafe = add(new BooleanSetting("Strafe", "Circle out of their crosshair, switching sides", true));
    public final NumberSetting strafeMin = add(new NumberSetting("Strafe min", "Shortest time on one side", 8, 3, 40, 1).suffix(" ticks"));
    public final NumberSetting strafeMax = add(new NumberSetting("Strafe max", "Longest time on one side", 20, 3, 60, 1).suffix(" ticks"));
    public final BooleanSetting shields = add(new BooleanSetting("Break shields", "Axe swap on a raised shield, then back to the sword", true));
    public final BooleanSetting block = add(new BooleanSetting("Block with shield", "With a shield in your offhand: block while their weapon is charged and yours isn't (not against axes)", true));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How sharply the aim follows (14 sharp, 22 very fast)", 18, 6, 40, 0.5));
    public final NumberSetting hitRange = add(new NumberSetting("Hit range", "Swing within this distance (vanilla reach is 3)", 2.95, 2.0, 3.0, 0.05).suffix(" blocks"));
    public final BooleanSetting chaseJumps = add(new BooleanSetting("Sprint jumps", "Sprint-jump to close long gaps faster", true));
    public final BooleanSetting fightReport = nitro(new BooleanSetting("Fight report",
            "When a fight ends: hits landed, crits, your best combo, hits taken and how long it took", true));
    private final dev.wraith.combat.MeleeLog log = new dev.wraith.combat.MeleeLog();
    public final NumberSetting cpsMin = add(new NumberSetting("1.8 CPS min", "On 1.8 rules: slowest clicking", 10, 4, 20, 1));
    public final NumberSetting cpsMax = add(new NumberSetting("1.8 CPS max", "On 1.8 rules: fastest clicking (20 is the most a finger can)", 14, 4, 20, 1));
    public final BooleanSetting blockHit = add(new BooleanSetting("1.8 block hits", "On 1.8 rules: a quick sword block after each hit (halves the hit you take back)", false));

    private LivingEntity target;

    /** Who this module is fighting right now (ESP and Tracers mark them), or null. */
    public LivingEntity currentTarget() { return target; }
    private int strafeSide = 1, strafeLeft, jumpCool, standoff, blockHitHold;
    private boolean driving, blocking, wantKnock;
    private long nextFiller;
    private String doing = "";

    public SwordBot() {
        super("Sword Bot", "Fights sword duels: plans spacing, hit selects, crit combos, knockback hits, taps, jump resets", Category.COMBAT);
        icon(Icon.SWORD);
        sections(Section.SWORD, Section.UHC, Section.POT, Section.NETH_POT);
        inline(aimSpeed);
        targets.settings().forEach(this::add);
    }

    @Override
    protected void onDisable() {
        lowerShield();
        stopDriving();
        target = null;
        log.end(false, fightReport.get());
    }

    private void stopDriving() {
        if (driving) Move.releaseMovement();
        driving = false;
    }

    private void raiseShield() {
        Input.hold(MinecraftClient.getInstance().options.useKey, true); // hold right click (a real press): the offhand shield comes up
        blocking = true;
    }

    private void lowerShield() {
        if (!blocking) return;
        blocking = false;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        // something else took right click over (Auto Eat, a gapple): leave its hold alone
        if (p != null && p.isUsingItem() && !p.getActiveItem().isOf(Items.SHIELD)) return;
        Input.restore(mc.options.useKey);
    }

    private boolean standBack(MinecraftClient mc, ClientPlayerEntity p) {
        var mods = WraithClient.get().modules();
        boolean usingOther = p.isUsingItem() && !(blocking && p.getActiveItem().isOf(Items.SHIELD)) && blockHitHold <= 0;
        return mc.currentScreen != null || Combat.retreating() || InvUtil.handsBusy() || usingOther || mods.get(AutoTotem.class).isBusy()
                || (mods.get(CrystalBot.class).isEnabled() && Move.drivenBy(mods.get(CrystalBot.class)));
    }

    private LivingEntity pick(ClientPlayerEntity p) {
        if (target != null && targets.valid(target) && target.distanceTo(p) <= range.get() + 2) return target;
        MinecraftClient mc = MinecraftClient.getInstance();
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || !targets.valid(le)) continue;
            double d = le.distanceTo(p) + Rotator.angleTo(le.getBoundingBox().getCenter()) * 0.02 // close, and in front
                    + dev.wraith.model.Priority.bias(le); // and who the model goes for first
            if (le.distanceTo(p) <= range.get() && d < bestD) {
                bestD = d;
                best = le;
            }
        }
        return best;
    }

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || target == null || standBack(mc, p)) return;
        Tracker.onTarget(mc.targetedEntity == target);
        // aim at the box vanilla's click will be checked against, a touch ahead while they move
        Vec3d aim = Combat.innerPoint(target).add(Combat.motion(target).multiply(0.5));
        Tracker.request(aim, aimSpeed.tuned(), true, 12);
    }

    // ------------------------------------------------------------------ reading the fight

    /** Round trip to the server in ticks (from the player list). */
    private static int latencyTicks(PlayerEntity pl) {
        MinecraftClient mc = MinecraftClient.getInstance();
        var nh = mc.getNetworkHandler();
        var e = nh == null ? null : nh.getPlayerListEntry(pl.getUuid());
        return e == null || e.getLatency() <= 0 ? 1 : MathHelper.clamp(e.getLatency() / 50, 0, 20);
    }

    /** Their reach to you: their eyes to your hitbox. */
    private static double theirReach(ClientPlayerEntity p, LivingEntity t) {
        Vec3d eye = t.getEyePos();
        Box mine = p.getBoundingBox();
        return eye.distanceTo(Combat.closestPoint(mine, eye));
    }

    /** Which side keeps you out of their crosshair: away from where they're looking. */
    private int dodgeSide(ClientPlayerEntity p, Vec3d toward) {
        Vec3d look = target.getRotationVector();
        Vec3d fromThem = p.getPos().subtract(target.getPos());
        double cross = look.x * fromThem.z - look.z * fromThem.x; // which side of their aim you're on
        Vec3d right = Move.side(toward, 1);
        double rightAway = right.x * -look.z + right.z * look.x;
        return (cross > 0) == (rightAway > 0) ? 1 : -1;
    }

    /**
     * A fall, lava or the void just behind them (where your hit would throw them): within the
     * next three blocks along {@code push}, a drop of five or more.
     */
    private boolean dropBehind(LivingEntity t, Vec3d push) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (push.horizontalLengthSquared() < 1e-4 || !t.isOnGround()) return false;
        Vec3d d = new Vec3d(push.x, 0, push.z).normalize();
        for (double s = 1.0; s <= 3.0; s += 0.5) {
            Vec3d at = t.getPos().add(d.multiply(s));
            BlockPos feet = BlockPos.ofFloored(at.x, t.getY() + 0.2, at.z);
            if (!mc.world.getBlockState(feet).getCollisionShape(mc.world, feet).isEmpty()) return false; // a wall stops them first
            int fall = 0;
            for (int i = 1; i <= 6; i++) {
                var st = mc.world.getBlockState(feet.down(i));
                if (st.isOf(Blocks.LAVA)) return true;
                if (!st.getCollisionShape(mc.world, feet.down(i)).isEmpty()) break;
                fall++;
            }
            if (fall >= 5 || feet.getY() - 6 < mc.world.getBottomY()) return true;
        }
        return false;
    }

    /** Ticks until your next hit can count, by their damage immunity as the server will see it. */
    private static int immunityLeft(LivingEntity t, int lat) {
        return Math.max(0, t.hurtTime - lat); // their flash came a trip late, your hit lands a trip late
    }

    // ------------------------------------------------------------------ the fight

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        if (blockHitHold > 0 && --blockHitHold == 0) Input.restore(mc.options.useKey);
        if (standBack(mc, p)) {
            lowerShield();
            stopDriving();
            return;
        }
        target = pick(p);
        log.tick(p, fightReport.get());
        if (target != null) log.track(target);
        if (target == null) {
            lowerShield();
            stopDriving();
            doing = "";
            return;
        }
        if (!Move.claim(this)) {
            lowerShield();
            return;
        }
        driving = true;

        // sword in hand
        int sword = Combat.findSword();
        if (sword >= 0 && !Combat.isWeapon(p.getMainHandStack()) && InvUtil.canSwitch(sword)) InvUtil.select(sword);

        boolean legacy = Rules.legacy();
        boolean player = target instanceof PlayerEntity;
        Vec3d me = p.getPos(), them = target.getPos();
        Vec3d toward = Move.dir(me, them);
        double dist = Math.hypot(them.x - me.x, them.z - me.z);
        double reach = Combat.reachTo(target);
        double theirReach = theirReach(p, target);
        int lat = latencyTicks(p);
        int theirLat = player ? latencyTicks((PlayerEntity) target) : 0;
        float full = SwordMath.fullTicks(p.getAttributeValue(EntityAttributes.ATTACK_SPEED));
        float charge = Combat.cooldown();
        float theirCharge = player ? Duel.theirCharge(target) : 1f;
        int theirReady = legacy ? 0 : SwordMath.ticksUntil(theirCharge, 0.9f, Duel.chargeTicks(target));
        boolean theyFace = Duel.facingMe(target) || !player;
        boolean hurtNow = Duel.hitNow();
        boolean air = !p.isOnGround();
        boolean onThem = Duel.sinceOwnHit() < 16 && target.hurtTime > 0;                 // you're comboing them
        boolean comboed = Duel.comboTaken() >= 2;                                         // they're comboing you
        boolean punishing = punish.get() && air && Duel.sinceHit() < 20;                  // knocked up by their hit: crit on the way down
        int immune = immunityLeft(target, lat);
        int myReady = legacy ? immune : Math.max(SwordMath.ticksUntil(charge, 1f, full), immune);
        float myHp = p.getHealth() + p.getAbsorptionAmount(), theirHp = target.getHealth() + target.getAbsorptionAmount();

        // ---- the model: how careful it is right now, and whether it takes even trades
        dev.wraith.model.Sense.focus(target);
        dev.wraith.model.Mind mind = dev.wraith.model.Sense.mind();
        dev.wraith.model.Doctrine doc = mind.doctrine();
        dev.wraith.model.Intent intent = mind.intent();
        boolean modelOn = dev.wraith.model.Sense.active();
        double mood = !modelOn ? 1.0 : switch (intent) {
            case SURVIVE -> 1.8;
            case REGROUP -> 1.4;
            case ALL_IN -> 0.7;
            case CHAIN, PUNISH -> 0.85;
            default -> 1.0;
        };
        double caution = doc.caution * mood;
        boolean trades = modelOn && player && mind.tradeOk(myHp, theirHp);

        // ---- what the next hit should be: a crit (combo) or a knockback hit (space, ledges)
        Vec3d push = new Vec3d(toward.x, 0, toward.z);
        boolean ledge = edgeKnock.get() && dropBehind(target, push);
        boolean losing = comboed && myHp < theirHp;
        // Sentinel: a knockback hit to make room when they're charged and right on you and you're not ahead
        boolean space = modelOn && doc.knockSpace && player && theyFace && theirReady <= 1 && dist < 3.2 && myHp <= theirHp + 2f;
        wantKnock = style.is("Knockback") || ledge || (style.is("Adaptive") && (losing || space || (myHp <= 6f && theirReady <= 2 && theyFace)));
        boolean wantCrit = !legacy && !wantKnock && !style.is("Knockback");

        // ---- where to stand: the spacing plan
        // reach changes one-for-one with distance along the line: the centre distances where your
        // hit reaches and where theirs stops reaching (with room for what their screen lags behind)
        double hitDist = dist + (Math.min(hitRange.get(), p.getEntityInteractionRange()) - 0.05 - reach);
        double margin = (0.3 + 0.05 * (theirLat / 2.0 + 2)) * Math.sqrt(caution); // their screen shows you half their trip and a lerp late; Sentinel leaves more room
        double safeDist = dist + (3.0 + margin - theirReach);
        Vec3d myV = p.getVelocity(), theirV = Combat.motion(target);
        double myU = myV.x * toward.x + myV.z * toward.z;
        double theirU = -(theirV.x * toward.x + theirV.z * toward.z);
        boolean strafing = strafe.get() && dist < 6 && !punishing;
        int move;
        // (a model that takes even trades walks straight in instead: Oblivion, or anyone well ahead)
        boolean standoffNow = hitSelect.get() && player && !legacy && myReady == 0 && theirReady == 0 && theyFace && !air
                && target.hurtTime == 0 && Duel.sinceHit() > 12 && Duel.sinceOwnHit() > 12 && !trades;
        standoff = standoffNow ? standoff + 1 : 0;
        if (punishing) {
            move = SwordMath.IN; // in the air: keep drifting into them so the crit is in reach on the way down
            doing = "punish";
        } else if (standoffNow && standoff < Math.round(30 * doc.patience * (modelOn && intent.defensive() ? 1.5f : 1f)) && reach > hitRange.get()) {
            // hit select: just outside their reach, so they're the one who has to step in
            move = dist > safeDist + 0.1 ? SwordMath.IN : dist < safeDist - 0.15 ? SwordMath.BACK : SwordMath.HOLD;
            doing = "hit select";
        } else if (spacing.get()) {
            SwordMath.SpacingInput in = new SwordMath.SpacingInput();
            in.dist = dist;
            in.myU = myU;
            in.theirU = theirU;
            in.myGround = !air;
            in.theirSteady = onThem ? 0.12 : theyFace ? 0.2 : 0.05;
            in.sprint = true;
            in.radial = strafing ? 0.71 : 1.0;
            in.myReady = myReady;
            in.theirReady = theirReady;
            in.theyThreaten = theyFace && (player || dist < 4);
            in.hitDist = hitDist;
            in.safeDist = Math.max(hitDist + 0.05, safeDist);
            in.minDist = 1.4;
            in.horizon = 18;
            in.caution = caution;
            SwordMath.Spacing plan = SwordMath.plan(in);
            move = plan.move();
            doing = onThem ? "combo" : myReady > 0 && theirReady <= myReady && in.theyThreaten ? "spacing" : "closing in";
            if (comboed && move != SwordMath.BACK) doing = "breaking combo";
            // being comboed: Sentinel backs out of it (the shield comes up below); Revenant and
            // Oblivion hold their ground and hit back (jump reset into a punish crit)
            if (modelOn && comboed && !doc.counterHit && !onThem && !Move.unsafe(toward.multiply(-1), 1.0, 3)) {
                move = SwordMath.BACK;
                doing = "backing out";
            }
        } else {
            move = dist > hitDist - 0.2 ? SwordMath.IN : dist < hitDist - 1.0 ? SwordMath.BACK : SwordMath.HOLD;
            doing = "fighting";
        }

        // ---- strafing: out of their crosshair, harder when they're charged or comboing you
        if (--strafeLeft <= 0) {
            strafeSide = theyFace && theirReady <= 3 ? dodgeSide(p, toward) : -strafeSide;
            int lo = Math.min(strafeMin.tunedInt(), strafeMax.tunedInt()), hi = Math.max(strafeMin.tunedInt(), strafeMax.tunedInt());
            strafeLeft = lo + ThreadLocalRandom.current().nextInt(hi - lo + 1);
            if (comboed) strafeLeft = Math.max(3, strafeLeft / 2);
        }
        double side = strafing ? ((theyFace && theirReady <= 3) || comboed ? 1.0 : 0.6) : 0;
        Vec3d wish = toward.multiply(move).add(Move.side(toward, strafeSide).multiply(side));
        if (Move.unsafe(wish, 1.0, 3)) { // a drop that way: try the other side, then just the in/out part
            strafeSide = -strafeSide;
            wish = toward.multiply(move).add(Move.side(toward, strafeSide).multiply(side));
            if (Move.unsafe(wish, 1.0, 3)) wish = Move.unsafe(toward.multiply(move), 1.0, 3) ? Vec3d.ZERO : toward.multiply(move);
        }

        // ---- jumps
        if (jumpCool > 0) jumpCool--;
        boolean sprint = move > 0 && !Combat.sprintResetActive();
        boolean jumped = false;
        boolean canJump = p.isOnGround() && !p.isTouchingWater() && !p.isInLava() && !p.isClimbing()
                && !mc.world.getBlockState(p.getBlockPos()).isOf(Blocks.COBWEB);
        boolean roomAbove = mc.world.getBlockState(p.getBlockPos().up(2)).isAir();
        if ((jumpReset.get() || punish.get()) && hurtNow && canJump) {
            // jump reset: a sprint jump straight into them (its push towards them eats the knockback),
            // which also puts you in the air for the punish crit on the way down
            Move.jump();
            jumped = true;
            jumpCool = 6;
            if (!Move.unsafe(toward, 1.5, 3)) {
                wish = toward;
                sprint = true;
            }
            doing = "jump reset";
        } else if (jumpCool == 0 && canJump && roomAbove && wantCrit && !critJumps.is("Off") && critJumpLinesUp(myReady, theirReady, theyFace, modelOn && doc.critAlways)) {
            // the jump's falling ticks (7 to 11 after it) are when the sword is charged and they're in reach
            Move.jump();
            jumped = true;
            jumpCool = 10;
            doing = "crit jump";
        } else if (jumpCool == 0 && canJump && roomAbove && chaseJumps.get() && move > 0 && p.isSprinting() && !(modelOn && intent.defensive())
                && dist > (modelOn && mind.running() ? Math.min(doc.chaseJump, 3.8f) : doc.chaseJump)
                && !Move.unsafe(toward, 2.5, 3)) {
            Move.jump();
            jumped = true;
            jumpCool = 10;
            doing = "chasing";
        } else if (modelOn && doc.jumpStrafe && jumpCool == 0 && canJump && roomAbove && move > 0 && strafing && p.isSprinting()
                && dist > hitDist + 0.6 && myReady >= 7 && !onThem && !Move.unsafe(wish, 2.5, 3)) {
            // Oblivion: hop-strafes in while the sword charges: faster than running, and a moving
            // target in the air for their crosshair; lands back in reach as the charge comes up
            Move.jump();
            jumped = true;
            jumpCool = 9;
            doing = "hop strafe";
        }
        // a knockback hit needs the server to see you sprinting: if it doesn't (the last hit turned it
        // off), a short W-tap a couple of ticks before the hit turns it back on
        if (!legacy && wantKnock && !Combat.serverSprinting() && myReady >= 2 && myReady <= 4 && !Combat.sprintResetActive() && !Move.tapping()) {
            Move.tap(false, 1);
        }
        // a crit combo opens with a non-sprint hit (a sprint hit throws them five blocks, out of
        // reach by the next charge): sprint off on the server the tick before the first hit
        boolean openerReset = false;
        if (!legacy && wantCrit && !air && Combat.serverSprinting() && myReady <= 1 && reach <= hitRange.get() + 0.35
                && !Combat.sprintResetActive() && target.hurtTime == 0) {
            Combat.sprintReset(2);
            openerReset = true;
        }
        Move.drive(wish, sprint);

        // ---- shield: block while they're charged and you're not; lower a tick before your hit
        boolean haveShield = block.get() && !legacy && p.getOffHandStack().isOf(Items.SHIELD) && player
                && Combat.isWeapon(p.getMainHandStack()); // right click only ever reaches the shield
        if (haveShield) {
            boolean threat = theirReady == 0 && theyFace && theirReach <= 3.0 + margin && !Duel.holdsAxe(target);
            if (modelOn && !doc.counterHit && comboed && theirReady <= 1 && theirReach <= 3.4 + margin && !Duel.holdsAxe(target)) threat = true;
            boolean myTurn = myReady <= 1 && reach <= hitRange.get() + 0.3;
            // a right click on a block would open or flip it: only raise it with the crosshair on them or on nothing
            HitResult cross = mc.crosshairTarget;
            boolean clear = cross == null || cross.getType() == HitResult.Type.MISS
                    || (cross.getType() == HitResult.Type.ENTITY && mc.targetedEntity == target);
            if (threat && !myTurn && !air && !jumped && (blocking || clear)) raiseShield();
            else lowerShield();
        } else {
            lowerShield();
        }
        if (blocking || (p.isUsingItem() && blockHitHold <= 0)) return; // can't swing with the shield up

        // ---- their shield: axe it down first
        if (shields.get() && !legacy && target.isBlocking() && Input.aimingAt(target) && reach <= hitRange.get()) {
            int axe = Mace.findAxe();
            if (axe >= 0 && Mace.swapAttack(axe, target, -1)) {
                log.swing(p, target);
                if (sword >= 0) InvUtil.selectBack(sword);
                return;
            }
        }

        // ---- the hit
        if (!Input.aimingAt(target) || reach > Math.min(hitRange.get(), p.getEntityInteractionRange())) return;
        if (Combat.maceClaims(target)) return; // a mace smash is lined up: let it have the tick
        if (legacy) {
            legacyClick(p, myReady == 0, theyFace, dist);
            return;
        }
        boolean last = Crits.lastChance(target);
        if (immune > 0 && !(last && immune <= 2)) return; // inside their damage immunity: wait for the tick it ends
        if (jumped && !punishing) return; // the jump just went in: the hit comes on the way down
        if (openerReset) return;          // the server hears "not sprinting" with this tick's movement: hit next tick
        // a crit wants the fall (and no sprint on the server); a knockback hit goes the moment it's charged
        String mode = wantKnock ? "Off" : (punishing || wantCrit) ? "Smart" : "Off";
        if (!Crits.ready(target, mode, 1f)) return;
        if (standoffNow && reach > hitRange.get() - 0.05) return; // hit select: they haven't stepped in yet
        boolean wasSprinting = p.isSprinting();
        if (!Combat.attack(target)) return;
        log.swing(p, target);
        afterHit(wasSprinting, theirReady, theyFace, theirReach, margin, modelOn, doc, trades);
    }

    /**
     * Whether a jump now lands its fall on the hit: the crit window after a jump is ticks 7 to 11,
     * so the sword has to be charged by then (with a tick to spare either side). Smart only jumps
     * when they can't answer the slower hit: their own hit isn't ready first, they're being comboed,
     * or they're busy (eating, webbed, slowed, shield down).
     */
    private boolean critJumpLinesUp(int myReady, int theirReady, boolean theyFace, boolean always) {
        int[] w = SwordMath.critWindow(0);
        if (w == null || myReady < w[0] - 1 || myReady > w[1] - 2) return false;
        if (target == null) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        // they'll be in reach on the way down: you drifting on (air friction), them carrying on
        Vec3d myAt = Duel.myPosIn(mc.player, myReady).add(0, mc.player.getStandingEyeHeight(), 0);
        Box theirs = Combat.serverBox(target).offset(Combat.motion(target).multiply(Math.min(myReady, 6)));
        if (myAt.distanceTo(Combat.closestPoint(theirs, myAt)) > hitRange.get() + 0.6) return false;
        if (critJumps.is("Always") || always) return true;
        return theirReady > myReady - 1 || !theyFace || target.hurtTime > 0 || Crits.vulnerable(target);
    }

    /** After a hit went out: the tap that sets up the next one. */
    private void afterHit(boolean wasSprinting, int theirReady, boolean theyFace, double theirReach, double margin,
                          boolean modelOn, dev.wraith.model.Doctrine doc, boolean trades) {
        if (modelOn && ThreadLocalRandom.current().nextFloat() < doc.sideSwitch) strafeLeft = 0;
        if (taps.is("Off")) return;
        boolean trade = theyFace && theirReady <= 3 && theirReach <= 3.0 + margin + 0.4;
        if (modelOn && doc.caution > 1.2f) trade |= theyFace && theirReady <= 5 && theirReach <= 3.6 + margin; // Sentinel steps out sooner
        if (trades) trade = false; // happy to trade: stays in for the next exchange
        boolean sTap = taps.is("S-Tap") || (taps.is("Smart") && trade);
        boolean wTap = wasSprinting && (taps.is("W-Tap") || (taps.is("Smart") && !trade && wantKnock));
        if (sTap) Move.tap(true, 2);           // a step back out of their reach (and a sprint reset)
        else if (wTap) Move.tap(false, 1);     // sprint off and on: the server sees the next hit as a sprint hit
        // otherwise nothing: holding sprint keeps the server's sprint off, so the next falling hit crits
        if (!modelOn && ThreadLocalRandom.current().nextInt(3) == 0) strafeLeft = 0; // sometimes switch sides after a hit
    }

    /**
     * 1.8 rules: no charge, so the clicks go out at your CPS (filler clicks into their immunity
     * do nothing, like a player's), and the real hit lands the tick their immunity ends. Every
     * landed hit is followed by a W-tap (S-tap when they're facing you up close) so the next one
     * knocks back too, and a block hit if that's on.
     */
    private void legacyClick(ClientPlayerEntity p, boolean windowOpen, boolean theyFace, double dist) {
        long now = System.currentTimeMillis();
        if (!windowOpen && now < nextFiller) return;
        boolean wasSprinting = p.isSprinting();
        if (!Combat.attack(target)) return;
        if (windowOpen) log.swing(p, target); // filler clicks between real hits aren't swings that can land
        int lo = Math.min(cpsMin.getInt(), cpsMax.getInt()), hi = Math.max(cpsMin.getInt(), cpsMax.getInt());
        double cps = lo + ThreadLocalRandom.current().nextDouble() * (hi - lo);
        nextFiller = now + (long) (1000.0 / Math.max(1.0, cps));
        if (!windowOpen) return; // a filler click: nothing landed
        if (wasSprinting && !taps.is("Off")) {
            boolean sTap = taps.is("S-Tap") || (taps.is("Smart") && theyFace && dist < 2.6);
            Move.tap(sTap, sTap ? 2 : 1);
        }
        if (blockHit.get() && Combat.isWeapon(p.getMainHandStack())) {
            // a quick block right after the hit (ViaVersion turns it into a 1.8 sword block)
            Input.hold(MinecraftClient.getInstance().options.useKey, true);
            blockHitHold = 2;
        }
    }

    @Override
    public String getSuffix() {
        if (!(target instanceof PlayerEntity pl)) return null;
        String n = pl.getName().getString();
        if (dev.wraith.model.Sense.active()) n += " · " + dev.wraith.model.Sense.intent().title.toLowerCase(java.util.Locale.ROOT);
        return doing.isEmpty() ? n : n + " · " + doing;
    }

    @Override
    public void onWorldChange() {
        log.reset();
        target = null;
        driving = false;
        blocking = false;
        standoff = 0;
        blockHitHold = 0;
        doing = "";
    }
}
