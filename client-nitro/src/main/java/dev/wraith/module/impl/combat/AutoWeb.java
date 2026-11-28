package dev.wraith.module.impl.combat;

import dev.wraith.combat.AnchorController;
import dev.wraith.combat.Combat;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Placements;
import dev.wraith.combat.Rotator;
import dev.wraith.combat.TargetFilter;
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
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Box;

/**
 * Drops a cobweb on a target's feet: the camera flicks to a block face next to their feet,
 * the web is placed from your hotbar the moment the crosshair is on that face, and you're
 * switched back. Runs right after Shield Stun, or on its own for anyone close.
 */
public final class AutoWeb extends Module {
    public final TargetFilter targets = new TargetFilter(false);
    public final ModeSetting mode = add(new ModeSetting("Trigger", "After a shield stun only, or anyone in range", "After stun", "After stun", "Always"));
    public final NumberSetting range = add(new NumberSetting("Range", "Web targets this close", 4.0, 2.0, 5.0, 0.1).suffix(" blocks"));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How quick the flick to the web spot is (90 = a quick player)", 120, 40, 200, 5));
    public final BooleanSetting returnAim = add(new BooleanSetting("Return aim", "Look back at the target afterwards", true));
    public final NumberSetting cooldown = add(new NumberSetting("Cooldown", "Minimum time between webs", 800, 0, 3000, 50).suffix(" ms"));

    private LivingEntity target;
    private Placements.Plan plan;
    private int ticks, webSlot, back, returnTo = -1;
    private boolean combo;
    private long lastWeb;

    public final BooleanSetting lead = nitro(new BooleanSetting("Lead moving targets",
            "Web the cell they'll be standing in when the web lands (their movement over your ping and the flick), not the one they're leaving", true));

    /** Where a walking target's feet will be when the web lands: their movement carried over your ping and the flick. */
    private static BlockPos ledCell(LivingEntity t) {
        Vec3d m = Combat.motion(t);
        if (m.horizontalLengthSquared() < 0.004 || !t.isOnGround()) return t.getBlockPos();
        int ticks = Combat.pingTicks() + 3;
        Vec3d at = Combat.serverPos(t).add(m.x * ticks, 0, m.z * ticks);
        BlockPos led = BlockPos.ofFloored(at.x, t.getY() + 0.01, at.z);
        var w = MinecraftClient.getInstance().world;
        // only a cell on the same floor, open and walkable: otherwise their own cell
        if (!w.getBlockState(led).isReplaceable() || w.getBlockState(led.down()).isReplaceable()) return t.getBlockPos();
        return led;
    }

    public AutoWeb() {
        super("Auto Web", "Webs targets' feet, fast, after a stun or on sight", Category.COMBAT);
        icon(Icon.WEB);
        sections(Section.UHC);
        targets.settings().forEach(this::add);
    }

    /**
     * Request a web on {@code t}. {@code combo} comes from the Shield Stun web combo: it works
     * even if this module is off and aims at the spot they'll land in.
     */
    public void webTarget(LivingEntity t, boolean combo) { webTarget(t, combo, -1); }

    /** A web placement is in progress. */
    public boolean isWebbing() { return plan != null; }

    /** Same, ending on hotbar slot {@code returnTo} (your sword) instead of the slot you were on. */
    public void webTarget(LivingEntity t, boolean combo, int returnTo) {
        if ((!isEnabled() && !combo) || plan != null) return;
        begin(t, combo);
        if (plan != null && returnTo >= 0) this.returnTo = returnTo;
    }

    /**
     * A point on top of {@code support} that your line of sight reaches without passing through
     * {@code body}: the web goes where they're standing, and aiming through them puts your
     * crosshair on the player instead of the block, so the web could never go down. Picks the
     * clear point closest to where you're already looking; null if every point is behind them
     * this tick (they're rising from the knock-up, so one appears a tick or two later).
     */
    private static Vec3d clearTop(BlockPos support, LivingEntity body) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        Vec3d eye = p.getEyePos();
        Box hitbox = body.getBoundingBox().expand(0.08);
        if (hitbox.contains(eye)) return null;
        Vec3d best = null;
        double bestAngle = Double.MAX_VALUE;
        for (int i = 0; i < 5; i++) {
            for (int j = 0; j < 5; j++) {
                Vec3d pt = new Vec3d(support.getX() + 0.1 + 0.2 * i, support.getY() + 1.0, support.getZ() + 0.1 + 0.2 * j);
                if (eye.y <= pt.y + 0.05 || eye.distanceTo(pt) > dev.wraith.combat.Interact.reach() - 0.2) continue;
                if (hitbox.raycast(eye, pt).isPresent()) continue;
                BlockHitResult r = mc.world.raycast(new net.minecraft.world.RaycastContext(eye, pt.add(0, -0.02, 0),
                        net.minecraft.world.RaycastContext.ShapeType.OUTLINE, net.minecraft.world.RaycastContext.FluidHandling.NONE, p));
                if (r.getType() != net.minecraft.util.hit.HitResult.Type.BLOCK || !r.getBlockPos().equals(support) || r.getSide() != Direction.UP) continue;
                double a = Rotator.angleTo(pt);
                if (a < bestAngle) {
                    bestAngle = a;
                    best = pt;
                }
            }
        }
        return best;
    }

    /** The cell just above the ground beneath the target: where they'll land if knocked up. */
    private static BlockPos landingCell(LivingEntity t) {
        MinecraftClient mc = MinecraftClient.getInstance();
        BlockPos pos = t.getBlockPos();
        for (int i = 0; i < 4 && mc.world.getBlockState(pos.down()).isReplaceable(); i++) pos = pos.down();
        return pos;
    }

    private void begin(LivingEntity t) { begin(t, false); }

    private void begin(LivingEntity t, boolean combo) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (Combat.retreating()) return;
        if (p == null || AnchorController.isRunning() || (!combo && System.currentTimeMillis() - lastWeb < cooldown.getInt())) return;
        if (Combat.reachTo(t) > range.get()) return;
        webSlot = InvUtil.findHotbar(Items.COBWEB, -1);
        if (webSlot < 0) return;
        BlockPos feet = combo ? landingCell(t) : lead.get() ? ledCell(t) : t.getBlockPos();
        if (mc.world.getBlockState(feet).isOf(Blocks.COBWEB) || !mc.world.getBlockState(feet).isReplaceable()) return;
        BlockPos ground = feet.down();
        Placements.Plan pl = null;
        if (mc.world.getBlockState(ground).isSideSolidFullSquare(mc.world, ground, Direction.UP)) {
            // web where they stand: click the ground at a point you can see past their body
            Vec3d pt = clearTop(ground, t);
            pl = new Placements.Plan(feet, ground, Direction.UP, pt != null ? pt : Vec3d.ofCenter(ground).add(0, 0.5, 0));
        }
        if (pl == null) pl = Placements.plan(feet, Blocks.COBWEB, null, false, true);
        if (pl == null) return;
        this.combo = combo;
        returnTo = -1;
        target = t;
        plan = pl;
        ticks = 0;
        back = p.getInventory().selectedSlot;
        Rotator.configure(aimSpeed.getFloat(), 0.2f, true);
        Rotator.aimAt(pl.aim());
    }

    private void end() {
        if (plan != null && returnAim.get() && target != null && target.isAlive()) Rotator.aimAtOnce(Combat.aimPoint(target, "Chest"));
        else Rotator.stop();
        if (plan != null && returnTo >= 0) InvUtil.selectBack(returnTo);
        returnTo = -1;
        plan = null;
        target = null;
    }

    @Override
    protected void onDisable() {
        if (plan != null) Rotator.stop();
        plan = null;
    }

    @Override
    protected void onPreTick() { step(); }

    /** Runs the web placement; also driven by Shield Stun's combo while this module is off. */
    public void comboTick() {
        if (!isEnabled() && plan != null) step();
    }

    private void step() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null) {
            if (plan != null) end();
            return;
        }
        if (plan == null) {
            if (mode.is("Always")) {
                for (Entity e : mc.world.getEntities()) {
                    if (e instanceof LivingEntity le && targets.valid(le) && le.isOnGround() && Combat.reachTo(le) <= range.get()) {
                        begin(le);
                        if (plan != null) break;
                    }
                }
            }
            return;
        }
        if (++ticks > (combo ? 16 : 8) || target == null || !target.isAlive() || !mc.world.getBlockState(plan.cell()).isReplaceable()) {
            end();
            return;
        }
        if (plan.support() != null && plan.face() == Direction.UP && plan.cell().down().equals(plan.support())) {
            // they move (the knock-up): keep the aim on a point you can see past them
            Vec3d pt = clearTop(plan.support(), target);
            if (pt != null && plan.aim().distanceTo(pt) > 0.05 && target.getBoundingBox().expand(0.08).raycast(p.getEyePos(), plan.aim()).isPresent()) {
                plan = new Placements.Plan(plan.cell(), plan.support(), Direction.UP, pt);
            }
        }
        BlockHitResult hit = plan.hit();
        if (hit == null) {
            Rotator.aimAt(plan.aim());
            return;
        }
        if (!InvUtil.slotHas(webSlot, Items.COBWEB)) {
            end();
            return;
        }
        // clicked the moment your crosshair is on the ground under them (no waiting for the flick to finish)
        if (!InvUtil.canSwitch(webSlot) || !dev.wraith.combat.Interact.use(webSlot, hit)) return;
        if (returnTo < 0) InvUtil.selectBack(back);
        lastWeb = System.currentTimeMillis();
        end();
    }

    @Override
    public void onWorldChange() {
        plan = null;
        target = null;
    }
}
