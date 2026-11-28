package dev.wraith.module.impl.combat;

import dev.wraith.WraithClient;
import dev.wraith.combat.AnchorController;
import dev.wraith.combat.Combat;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Interact;
import dev.wraith.combat.Placements;
import dev.wraith.combat.Rotator;
import dev.wraith.combat.TargetFilter;
import dev.wraith.combat.Tracker;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.module.Triggerable;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.KeybindSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

import java.util.HashSet;
import java.util.Set;

/**
 * Pearl on or near a player and crystal them:
 * <ol>
 *   <li>switch to your sword (or axe) and hit them, knocking them up,</li>
 *   <li>flick to the best square around them (any side) and put obsidian down, or use obsidian
 *   or bedrock that's already there,</li>
 *   <li>crystal on top, break it, crystal again for the second pop.</li>
 * </ol>
 * Built not to fail: it waits a moment for a target after you land, looks for a spot all the
 * way around them (and between you and them when they're further away), never picks a square
 * they're overlapping, and if a spot doesn't work out it simply moves to the next best one.
 * Every step is aimed for real, sent at the start of a tick, one hotbar switch per tick.
 */
public final class AutoPearlCrystal extends Module implements Triggerable {
    public final TargetFilter targets = new TargetFilter(false);
    public final KeybindSetting trigger = add(new KeybindSetting("Trigger key", "Run the combo on the nearest target now", dev.wraith.keybind.Keybind.NONE));
    public final BooleanSetting onPearl = add(new BooleanSetting("On pearl landing", "Start when you land a pearl on or near a target", true));
    public final NumberSetting range = add(new NumberSetting("Range", "How far away the target may be when you land", 7.0, 2.0, 9.0, 0.1).suffix(" blocks"));
    public final BooleanSetting hitFirst = add(new BooleanSetting("Sword hit first", "Hit them with your sword or axe first for the knock-up", true));
    public final NumberSetting crystals = add(new NumberSetting("Crystals", "How many crystals to blow on the spot", 2, 1, 4, 1));
    public final BooleanSetting placeObsidian = add(new BooleanSetting("Place obsidian", "Put obsidian down when there's none around them", true));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How quick the flicks are (90 = a quick player)", 135, 40, 210, 5));
    public final BooleanSetting waitRetotem = add(new BooleanSetting("Wait for re-totem", "If you pop mid-combo, pause until you have a totem again", true));
    public final BooleanSetting damageScoring = nitro(new BooleanSetting("Damage scoring",
            "Choose the crystal spot by vanilla's blast maths where they'll be (their damage against yours), not just by distance; never a spot whose blast would kill you", true));
    public final BooleanSetting explain = add(new BooleanSetting("Explain failures", "Show a notification when the combo can't start or has to stop", true));

    private enum Phase { IDLE, ACQUIRE, HIT, FIND, OBSIDIAN, CRYSTAL, BREAK, RETOTEM }

    private Phase phase = Phase.IDLE, resume;
    private PlayerEntity target;
    private BlockPos base;
    private Placements.Plan obsidianPlan;
    private Vec3d aimPoint;
    private final Set<BlockPos> tried = new HashSet<>();
    private int crystalSlot, obsidianSlot, weaponSlot, done, ticks, phaseTicks, lastBroken = -1, placeTries;
    private long lastPearl, retotemSince;
    private Vec3d lastPos;

    public AutoPearlCrystal() {
        super("Auto Pearl Crystal", "Pearl onto a player: sword hit, obsidian, crystal, crystal", Category.COMBAT);
        icon(Icon.DOUBLE_POP);
        sections(Section.CRYSTAL);
        targets.settings().forEach(this::add);
    }

    @Override
    public KeybindSetting triggerKey() { return trigger; }

    @Override
    public void trigger() { begin(true); }

    public boolean isBusy() { return isEnabled() && phase != Phase.IDLE && phase != Phase.RETOTEM; }

    @Override
    protected void onDisable() { stop(null); }

    public void onPearlThrown() { lastPearl = System.currentTimeMillis(); }

    public void onSelfPop() {
        if (phase == Phase.IDLE || phase == Phase.RETOTEM || !waitRetotem.get()) return;
        var mods = WraithClient.get().modules();
        if (!mods.get(AutoTotem.class).isEnabled() && !mods.get(HoverTotem.class).isEnabled()) return;
        resume = phase;
        phase = Phase.RETOTEM;
        retotemSince = System.currentTimeMillis();
        Rotator.stop();
    }

    private void say(String why) {
        if (why != null && explain.get()) WraithClient.get().notifications().warn("Pearl Crystal", why);
    }

    private void stop(String why) {
        if (phase != Phase.IDLE) {
            say(why);
            Rotator.stop();
        }
        phase = Phase.IDLE;
        target = null;
        base = null;
        tried.clear();
    }

    private void go(Phase next) {
        phase = next;
        phaseTicks = 0;
    }

    private void aim(Vec3d point) {
        aimPoint = point;
        Rotator.configure(aimSpeed.getFloat(), 0f, true);
        Rotator.aimAt(point);
    }

    /** This spot didn't work out: try the next best one instead of giving up. */
    private void nextSpot(String why) {
        if (base != null) tried.add(base);
        base = null;
        if (tried.size() >= 5) {
            stop(why);
            return;
        }
        go(Phase.FIND);
    }

    // ------------------------------------------------------------------ starting

    private PlayerEntity findTarget() {
        MinecraftClient mc = MinecraftClient.getInstance();
        PlayerEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (PlayerEntity e : mc.world.getPlayers()) {
            if (!targets.valid(e)) continue;
            double d = Combat.reachTo(Combat.serverBox(e));
            if (d <= range.get() && d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    private void begin(boolean manual) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (phase != Phase.IDLE || p == null || mc.currentScreen != null || Combat.retreating()) return;
        if (AnchorController.isRunning()) {
            if (manual) say("An anchor macro is already running");
            return;
        }
        crystalSlot = InvUtil.findHotbar(Items.END_CRYSTAL, -1);
        obsidianSlot = InvUtil.findHotbar(Items.OBSIDIAN, -1);
        weaponSlot = Combat.findSword(); // your sword (an axe only if there's no sword), never the totem
        if (crystalSlot < 0) {
            say("Needs end crystals in your hotbar");
            return;
        }
        ticks = 0;
        done = 0;
        placeTries = 0;
        lastBroken = -1;
        tried.clear();
        base = null;
        target = null;
        go(Phase.ACQUIRE); // give a target a moment to be in range after you land
    }

    // ------------------------------------------------------------------ spot choice

    private static boolean crystalBase(BlockState s) { return s.isOf(Blocks.OBSIDIAN) || s.isOf(Blocks.BEDROCK); }

    /** Air above and nobody in the crystal's space (with a little margin for the target drifting). */
    private boolean roomAbove(ClientWorld w, BlockPos b) {
        BlockPos up = b.up();
        if (!w.getBlockState(up).isAir()) return false;
        Box space = new Box(up.getX() - 0.05, up.getY(), up.getZ() - 0.05, up.getX() + 1.05, up.getY() + 2, up.getZ() + 1.05);
        for (Entity e : w.getOtherEntities(null, space, e -> e.isAlive() && !(e instanceof EndCrystalEntity))) {
            if (e != null) return false;
        }
        if (target != null && Combat.serverBox(target).expand(0.1).intersects(space)) return false;
        return true;
    }

    /** Clear straight line from the eyes to {@code point} (blocks only), ignoring {@code self}. */
    private static boolean clearLine(ClientPlayerEntity p, Vec3d point, BlockPos self) {
        BlockHitResult r = MinecraftClient.getInstance().world.raycast(new RaycastContext(p.getEyePos(), point,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, p));
        return r.getType() == HitResult.Type.MISS || r.getBlockPos().equals(self);
    }

    private void consider(BlockPos b, ClientWorld w, ClientPlayerEntity p, Vec3d tc, double reach, double[] best, Object[] out) {
        if (tried.contains(b)) return;
        BlockState s = w.getBlockState(b);
        boolean existing = crystalBase(s);
        Placements.Plan plan = null;
        if (!existing) {
            if (!placeObsidian.get() || obsidianSlot < 0 || !s.isReplaceable()) return;
            plan = Placements.plan(b, Blocks.OBSIDIAN, null, false, true);
            if (plan == null) return;
        }
        if (!roomAbove(w, b)) return;
        Vec3d top = Interact.facePoint(b, Direction.UP, false);
        if (p.getEyePos().distanceTo(top) > reach) return;
        if (!clearLine(p, top, b)) return;
        if (p.getEyePos().y < top.y + 0.1) return; // must see the top face
        Vec3d crystal = Vec3d.ofCenter(b.up());
        double dT = crystal.distanceTo(tc), dSelf = crystal.distanceTo(p.getPos().add(0, 1, 0));
        if (dSelf < 1.5) return;
        double score = dT - Math.min(dSelf, 4) * 0.2 + (existing ? -0.8 : 0) + Rotator.angleTo(existing ? top : plan.aim()) * 0.004;
        if (damageScoring.get()) {
            Vec3d blast = new Vec3d(b.getX() + 0.5, b.getY() + 1, b.getZ() + 0.5); // where a crystal on this base goes off
            Vec3d feet = tc.subtract(0, target.getHeight() / 2, 0);
            float theirs = dev.wraith.combat.ExplosionDamage.damageAt(target, feet, blast, dev.wraith.combat.ExplosionDamage.CRYSTAL, null);
            float mine = dev.wraith.combat.ExplosionDamage.damage(p, blast, dev.wraith.combat.ExplosionDamage.CRYSTAL, null);
            if (theirs < 1.5f) return; // a blast that barely reaches them
            if (mine >= dev.wraith.combat.ExplosionDamage.health(p) && !InvUtil.isTotem(p.getOffHandStack())) return;
            // more of their health per blast, less of yours; distance only breaks ties
            score = -(theirs - mine * 0.6) + (existing ? -0.8 : 0) + Rotator.angleTo(existing ? top : plan.aim()) * 0.004 + dT * 0.05;
        }
        if (score < best[0]) {
            best[0] = score;
            out[0] = b;
            out[1] = plan;
        }
    }

    private boolean pickSpot() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        ClientWorld w = mc.world;
        Vec3d predicted = Combat.serverPos(target).add(Combat.motion(target).multiply(2));
        BlockPos feet = BlockPos.ofFloored(predicted);
        Vec3d tc = predicted.add(0, target.getHeight() / 2, 0);
        double reach = Interact.reach() - 0.3;
        double[] best = {Double.MAX_VALUE};
        Object[] out = new Object[2];
        // all the way around them
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = -2; dy <= 1; dy++) {
            consider(feet.add(dx, dy, dz), w, p, tc, reach, best, out);
        }
        // and between you and them, for when you landed a little way off
        if (out[0] == null) {
            Vec3d toward = tc.subtract(p.getEyePos());
            Vec3d mid = p.getEyePos().add(toward.normalize().multiply(Math.min(3.0, toward.length())));
            BlockPos m = BlockPos.ofFloored(mid);
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = -3; dy <= 0; dy++) {
                consider(m.add(dx, dy, dz), w, p, tc, reach, best, out);
            }
        }
        base = (BlockPos) out[0];
        obsidianPlan = (Placements.Plan) out[1];
        return base != null;
    }

    private EndCrystalEntity crystalOnBase() {
        MinecraftClient mc = MinecraftClient.getInstance();
        BlockPos up = base.up();
        Box space = new Box(up.getX(), up.getY(), up.getZ(), up.getX() + 1, up.getY() + 2, up.getZ() + 1);
        for (Entity e : mc.world.getOtherEntities(null, space, e -> e instanceof EndCrystalEntity && e.isAlive())) {
            if (e.getId() != lastBroken) return (EndCrystalEntity) e;
        }
        return null;
    }

    private boolean brokenStillThere() {
        if (lastBroken < 0) return false;
        Entity e = MinecraftClient.getInstance().world.getEntityById(lastBroken);
        return e != null && e.isAlive();
    }

    // ------------------------------------------------------------------ main loop

    @Override
    protected void onFrame(float dt) {
        if (phase == Phase.HIT && target != null && target.isAlive()) {
            Tracker.request(Combat.trackPoint(target, 1f, "Nearest", true), 22f, true, 50);
        }
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null) return;
        Vec3d pos = p.getPos();
        if (onPearl.get() && phase == Phase.IDLE && lastPos != null && !p.isGliding()) {
            double jump = pos.distanceTo(lastPos);
            boolean recentPearl = System.currentTimeMillis() - lastPearl < 8000;
            if ((recentPearl && jump > 2.0) || jump > 5.0) {
                lastPearl = 0;
                begin(false);
            }
        }
        lastPos = pos;
        if (phase == Phase.IDLE) return;
        if (phase == Phase.RETOTEM) {
            boolean back = InvUtil.isTotem(p.getOffHandStack()) || InvUtil.isTotem(p.getMainHandStack());
            if (back && mc.currentScreen == null && !WraithClient.get().modules().get(AutoTotem.class).isBusy()) {
                phase = resume;
                phaseTicks = 0;
                if (aimPoint != null && phase != Phase.HIT) Rotator.aimAt(aimPoint);
            } else if (System.currentTimeMillis() - retotemSince > 3000) {
                stop("Never got a totem back");
            }
            return;
        }
        if (mc.currentScreen != null || Combat.retreating()) {
            stop(null);
            return;
        }
        if (++ticks > 140) {
            stop("Took too long");
            return;
        }
        phaseTicks++;
        if (phase != Phase.ACQUIRE && (target == null || !target.isAlive() || target.isRemoved())) {
            stop(null);
            return;
        }
        ClientWorld w = mc.world;
        if (aimPoint != null && phase != Phase.HIT && phase != Phase.ACQUIRE) Rotator.aimAt(aimPoint);
        switch (phase) {
            case ACQUIRE -> {
                target = findTarget();
                if (target == null) {
                    if (phaseTicks > 12) stop("Nobody within " + range.get() + " blocks of where you landed");
                    return;
                }
                boolean inReach = Combat.reachTo(Combat.serverBox(target)) <= p.getEntityInteractionRange();
                if (weaponSlot >= 0 && !Combat.isWeapon(p.getInventory().getStack(weaponSlot))) weaponSlot = Combat.findSword(); // moved since
                if (hitFirst.get() && inReach && weaponSlot >= 0) {
                    go(Phase.HIT);
                    if (InvUtil.canSwitch(weaponSlot)) InvUtil.select(weaponSlot); // sword in hand while lining up
                } else {
                    go(Phase.FIND);
                }
            }
            case HIT -> {
                if (weaponSlot < 0 || !Combat.isWeapon(p.getInventory().getStack(weaponSlot))) weaponSlot = Combat.findSword(); // moved since
                if (weaponSlot < 0) {
                    go(Phase.FIND);
                    return;
                }
                if (p.getInventory().selectedSlot != weaponSlot) {
                    if (InvUtil.canSwitch(weaponSlot)) InvUtil.select(weaponSlot);
                    return;
                }
                double lim = p.getEntityInteractionRange();
                boolean on = Combat.rayHitsBox(Combat.serverBox(target), p.getRotationVector(), lim, false)
                        || Combat.rayHits(target, p.getRotationVector(), lim, false);
                if (on && Combat.attackRaw(target)) {
                    go(Phase.FIND);
                } else if (phaseTicks > 8 || Combat.reachTo(Combat.serverBox(target)) > lim + 0.5) {
                    go(Phase.FIND); // couldn't land the hit: crystal them anyway
                }
            }
            case FIND -> {
                if (!pickSpot()) {
                    if (phaseTicks > 6) stop("No square around them a crystal can go on");
                    return; // they may be moving: look again next tick
                }
                if (obsidianPlan != null) {
                    aim(obsidianPlan.aim());
                    go(Phase.OBSIDIAN);
                } else {
                    aim(Interact.facePoint(base, Direction.UP, true));
                    go(Phase.CRYSTAL);
                }
            }
            case OBSIDIAN -> {
                if (crystalBase(w.getBlockState(base))) {
                    aim(Interact.facePoint(base, Direction.UP, true));
                    go(Phase.CRYSTAL);
                    return;
                }
                if (!w.getBlockState(base).isReplaceable()) {
                    nextSpot("Every spot got blocked");
                    return;
                }
                BlockHitResult hit = obsidianPlan.hit();
                if (hit == null || !Rotator.settled()) {
                    if (phaseTicks > 10) nextSpot("Couldn't get onto any obsidian spot");
                    return;
                }
                if (!InvUtil.slotHas(obsidianSlot, Items.OBSIDIAN)) {
                    stop("Out of obsidian");
                    return;
                }
                if (!InvUtil.canSwitch(obsidianSlot)) return;
                if (!Interact.use(obsidianSlot, hit)) return;
                aim(Interact.facePoint(base, Direction.UP, true));
                go(Phase.CRYSTAL);
            }
            case CRYSTAL -> {
                if (!crystalBase(w.getBlockState(base))) {
                    if (phaseTicks > 5) nextSpot("The obsidian never appeared");
                    return;
                }
                if (crystalOnBase() != null) {
                    go(Phase.BREAK);
                    return;
                }
                if (brokenStillThere()) return; // waiting for the last one to clear
                if (!roomAbove(w, base)) {
                    if (phaseTicks > 4) nextSpot("They moved onto the spot");
                    return;
                }
                BlockHitResult hit = Interact.crosshairOn(base, Direction.UP);
                if (hit == null || !Rotator.settled()) {
                    if (phaseTicks > 10) nextSpot("Couldn't get onto the obsidian");
                    return;
                }
                if (!InvUtil.slotHas(crystalSlot, Items.END_CRYSTAL)) {
                    stop("Out of crystals");
                    return;
                }
                if (!InvUtil.canSwitch(crystalSlot)) return;
                if (!Interact.use(crystalSlot, hit)) return;
                placeTries++;
                go(Phase.BREAK);
            }
            case BREAK -> {
                EndCrystalEntity c = crystalOnBase();
                if (c == null) {
                    if (phaseTicks > 8) {
                        if (placeTries < crystals.getInt() + 3) go(Phase.CRYSTAL); // didn't spawn: place again
                        else nextSpot("The crystals never appeared");
                    }
                    return;
                }
                if (!Combat.rayHits(c, p.getRotationVector(), p.getEntityInteractionRange(), false)) {
                    if (phaseTicks > 8) nextSpot("Lost aim on the crystal");
                    return;
                }
                if (!Combat.attackRaw(c)) return;
                lastBroken = c.getId();
                done++;
                if (done >= crystals.getInt()) stop(null);
                else go(Phase.CRYSTAL);
            }
            default -> { }
        }
    }

    @Override
    public String getSuffix() { return phase == Phase.IDLE ? null : "Combo"; }

    @Override
    public void onWorldChange() {
        phase = Phase.IDLE;
        target = null;
        base = null;
        lastPos = null;
        tried.clear();
    }
}
