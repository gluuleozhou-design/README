package dev.wraith.model;

import dev.wraith.combat.BlastMath;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Duel;
import dev.wraith.combat.ExplosionDamage;
import dev.wraith.combat.Totems;
import net.minecraft.block.Blocks;
import net.minecraft.block.RespawnAnchorBlock;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * Feeds the models' {@link Mind} from the world once a tick (right after the duel tracker): who the
 * fight is with (whoever the fighting modules are on, else the nearest player), both players'
 * health and totems, what they could do to you right now (loaded crystals and anchors near you,
 * their weapon if it's charged and in reach, and Crystal Bot's own read when it runs), and what
 * they're doing (eating, standing still, blocking, webbed, in a hole, swinging).
 */
public final class Sense {
    private Sense() {}

    private static final Mind MIND = new Mind();
    private static final Mind.Read R = new Mind.Read();
    private static int tick;
    private static PlayerEntity focus, asked;
    private static int askedAt = -100, botThreatAt = -100, threatAt = -100, idle, lastSince = 1000;
    private static float botThreat, loadedThreat;
    private static double lastDist = -1, closing;
    private static Vec3d lastPos;

    /** The shared fight read, set to the active model's doctrine. */
    public static Mind mind() {
        MIND.use(Models.current().doctrine());
        return MIND;
    }

    public static Doctrine doc() { return Models.current().doctrine(); }

    public static Intent intent() { return MIND.intent(); }

    /** What they could do to you right now (the worst loaded blast or charged hit), after armour. */
    public static float threat() { return R.engaged ? R.threat : 0f; }

    /** Whether the model leans anything at all (Nexus only shows its read; it changes nothing). */
    public static boolean active() { return Models.current() != Model.NEXUS; }

    /** Who the fight is with (null when no one is near). */
    public static PlayerEntity focus() { return focus; }

    /** A fighting module is on {@code e}: that's who the fight is with. */
    public static void focus(LivingEntity e) {
        if (e instanceof PlayerEntity p && p != MinecraftClient.getInstance().player) {
            asked = p;
            askedAt = tick;
        }
    }

    /** Crystal Bot's read of the worst blast they could set off on you now (it sees bases they could use too). */
    public static void crystalThreat(float t) {
        botThreat = t;
        botThreatAt = tick;
    }

    public static void onPop(PlayerEntity p) { MIND.theyPopped(p.getUuid(), tick); }

    public static void onSelfPop() { MIND.iPopped(tick); }

    public static void reset() {
        MIND.reset();
        focus = asked = null;
        lastDist = -1;
        closing = 0;
        lastPos = null;
        idle = 0;
        lastSince = 1000;
    }

    // ------------------------------------------------------------------ the tick

    public static void tick() {
        tick++;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        Mind m = mind();
        R.tick = tick;
        if (p == null || mc.world == null || !p.isAlive()) {
            R.engaged = false;
            R.foe = null;
            m.tick(R);
            focus = null;
            return;
        }
        PlayerEntity f = pickFocus(mc, p);
        if (f != focus) {
            lastDist = -1;
            closing = 0;
            lastPos = null;
            idle = 0;
            lastSince = 1000;
        }
        focus = f;
        R.engaged = f != null;
        R.foe = f == null ? null : f.getUuid();
        R.myHp = ExplosionDamage.health(p);
        R.myMax = Math.max(1f, p.getMaxHealth());
        R.myTotem = ExplosionDamage.holdsTotem(p);
        int home = Totems.hotbarSlot();
        R.mySpares = Totems.spares(true).size() + (home >= 0 && home <= 8 && dev.wraith.combat.InvUtil.isTotem(p.getInventory().getStack(home)) ? 1 : 0);
        if (f == null) {
            m.tick(R);
            return;
        }
        R.theirHp = ExplosionDamage.health(f);
        R.theirTotem = ExplosionDamage.holdsTotem(f);
        double dist = Math.hypot(f.getX() - p.getX(), f.getZ() - p.getZ());
        if (lastDist >= 0) closing = closing * 0.7 + (lastDist - dist) * 0.3;
        lastDist = dist;
        R.dist = dist;
        R.closing = closing;

        // what they're doing
        Vec3d pos = Combat.serverPos(f);
        boolean still = lastPos != null && Math.hypot(pos.x - lastPos.x, pos.z - lastPos.z) < 0.03 && !f.handSwinging;
        idle = still ? idle + 1 : 0;
        lastPos = pos;
        R.theyIdle = idle >= 10;
        ItemStack using = f.isUsingItem() ? f.getActiveItem() : ItemStack.EMPTY;
        R.theyEat = !using.isEmpty() && (using.isOf(Items.GOLDEN_APPLE) || using.isOf(Items.ENCHANTED_GOLDEN_APPLE) || using.isOf(Items.POTION));
        R.theyBlock = f.isBlocking();
        R.theyStuck = mc.world.getBlockState(f.getBlockPos()).isOf(Blocks.COBWEB);
        R.theyInHole = hole(mc.world, f.getBlockPos());
        R.meInHole = hole(mc.world, p.getBlockPos());
        R.theirCharge = Duel.theirCharge(f);
        R.theyFace = Duel.facingMe(f);
        int since = Duel.sinceSwing(f);
        R.theySwung = since == 0 && lastSince < 1000;
        R.swingCharge = Math.min(1f, lastSince / Math.max(1f, Duel.chargeTicks(f)));
        lastSince = since;

        // what they could do to you right now
        if (tick - threatAt >= 4) {
            loadedThreat = loadedThreat(mc.world, p);
            threatAt = tick;
        }
        float threat = Math.max(loadedThreat, meleeThreat(p, f));
        if (tick - botThreatAt <= 6) threat = Math.max(threat, botThreat);
        R.threat = threat;
        m.tick(R);
    }

    private static PlayerEntity pickFocus(MinecraftClient mc, ClientPlayerEntity p) {
        if (asked != null && tick - askedAt <= 20 && asked.isAlive() && !asked.isRemoved() && asked.squaredDistanceTo(p) < 24 * 24) return asked;
        if (focus != null && fighter(p, focus) && focus.squaredDistanceTo(p) < 14 * 14) return focus; // stay on them
        PlayerEntity best = null;
        double bestD = 12 * 12;
        for (PlayerEntity e : mc.world.getPlayers()) {
            if (!fighter(p, e)) continue;
            double d = e.squaredDistanceTo(p);
            if (d < bestD) {
                bestD = d;
                best = e;
            }
        }
        return best;
    }

    /** Someone you could be fighting (quietly: no Diagnostics counts, unlike the modules' target filters). */
    private static boolean fighter(ClientPlayerEntity p, PlayerEntity e) {
        return e != p && e.isAlive() && !e.isRemoved() && !e.isSpectator() && !e.isCreative() && !e.isInvisible() && e.getWorld() == p.getWorld();
    }

    /** The worst blast already sitting near you: crystals and charged anchors (not ghosts). */
    private static float loadedThreat(ClientWorld w, ClientPlayerEntity p) {
        float worst = 0f;
        for (Entity e : w.getEntities()) {
            if (e instanceof EndCrystalEntity c && c.isAlive() && c.squaredDistanceTo(p) < 64) {
                worst = Math.max(worst, ExplosionDamage.damageFast(p, p.getPos(), c.getPos(), BlastMath.CRYSTAL));
            }
        }
        BlockPos at = p.getBlockPos();
        for (int dx = -4; dx <= 4; dx++) for (int dy = -2; dy <= 2; dy++) for (int dz = -4; dz <= 4; dz++) {
            BlockPos b = at.add(dx, dy, dz);
            BlockState st = w.getBlockState(b);
            if (st.isOf(Blocks.RESPAWN_ANCHOR) && st.get(RespawnAnchorBlock.CHARGES) > 0 && !dev.wraith.combat.AnchorController.isGhost(b)) {
                worst = Math.max(worst, ExplosionDamage.damageFast(p, p.getPos(), Vec3d.ofCenter(b), BlastMath.ANCHOR));
            }
        }
        return worst;
    }

    /** Their next hit if their weapon is (nearly) charged, they face you and you're in their reach; a crit if they're falling. */
    private static float meleeThreat(ClientPlayerEntity p, PlayerEntity f) {
        Vec3d eye = f.getEyePos();
        double reach = eye.distanceTo(Combat.closestPoint(p.getBoundingBox(), eye));
        if (reach > 3.6 || !Duel.facingMe(f)) return 0f;
        float c = Duel.theirCharge(f);
        if (c < 0.8f) return 0f;
        float raw = weapon(f.getMainHandStack()) * (0.2f + 0.8f * c * c);
        if (!f.isOnGround() && f.getVelocity().y < 0) raw *= 1.5f;
        return ExplosionDamage.armour(p, raw);
    }

    private static float weapon(ItemStack s) {
        if (s.isOf(Items.NETHERITE_SWORD)) return 9f;
        if (s.isOf(Items.DIAMOND_SWORD)) return 8f;
        if (s.isOf(Items.IRON_SWORD)) return 7f;
        if (s.isOf(Items.NETHERITE_AXE)) return 11f;
        if (s.isOf(Items.DIAMOND_AXE) || s.isOf(Items.IRON_AXE) || s.isOf(Items.STONE_AXE)) return 10f;
        if (s.isOf(Items.MACE)) return 7f;
        if (s.isOf(Items.STONE_SWORD)) return 6f;
        return Combat.isWeapon(s) ? 6f : 1f;
    }

    /** Blast-proof on all four sides with a floor: a hole. */
    private static boolean hole(ClientWorld w, BlockPos c) {
        if (!w.getBlockState(c.down()).isSideSolidFullSquare(w, c.down(), Direction.UP)) return false;
        for (Direction d : new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST}) {
            if (w.getBlockState(c.offset(d)).getBlock().getBlastResistance() < 600f) return false;
        }
        return true;
    }

    /** One line for Diagnostics and the HUD. */
    public static String summary() {
        Mind m = MIND;
        if (focus == null) return Models.current().title + ": no one near";
        Mind.Foe f = m.foe();
        return String.format("%s: %s (%s) | momentum %+.2f | lean %+.2f | their re-totem %.1ft (%d seen) | spam %.0f%% | chain %dt",
                Models.current().title, m.intent().title, m.why(), m.momentum(), m.lean(), f.retotem, f.retotemSamples, f.spam * 100, m.chainTicks());
    }
}
