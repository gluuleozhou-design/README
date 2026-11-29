package dev.wraith.module.impl.mace;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Input;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Mace;
import dev.wraith.combat.TargetFilter;
import dev.wraith.combat.Tracker;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

/**
 * Stun slam against a raised shield, as two back-to-back attribute swaps:
 * <ol>
 *   <li>tick 1: axe's number key + attack: the shield goes down (with your weapon's damage),</li>
 *   <li>tick 2: mace's number key + attack: the smash, with the axe's damage and the mace's
 *   smash bonus.</li>
 * </ol>
 * Vanilla handles all number keys of a tick before any attack, so "axe hit then mace hit" can't
 * happen inside one tick with real key presses. So the axe goes in as early as possible (the
 * moment they're in reach, as long as the smash will be on by the next tick), and the mace
 * follows on the first tick after that where it really lands, with a small extra delay when
 * you're both in the air. The shield stays disabled for seconds, so there's room.
 */
public final class StunSlam extends Module {
    public final TargetFilter targets = new TargetFilter(true);
    public final NumberSetting minFall = add(new NumberSetting("Min fall", "Fall distance needed before slamming", 1.6, 1.5, 20, 0.1).suffix(" blocks"));
    public final BooleanSetting requireFall = add(new BooleanSetting("Require fall", "Off: also axe-then-mace on the ground", true));
    public final BooleanSetting autoAim = add(new BooleanSetting("Auto aim", "Track the shielded target while you're falling onto them", true));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "How sharply the aim follows (10 relaxed, 20 sharp)", 28, 4, 40, 1));
    public final NumberSetting aimRange = add(new NumberSetting("Aim range", "Only aim at and hit someone this close to you", 4.5, 2.5, 8, 0.25).suffix(" blocks"));
    public final NumberSetting airDelay = add(new NumberSetting("Mid-air delay", "Extra ticks between axe and mace when you're both in the air", 1, 0, 4, 1).suffix(" ticks"));
    public final BooleanSetting swapBack = add(new BooleanSetting("Swap back", "Return to your previous slot after landing", true));

    public final BooleanSetting frontOnly = nitro(new BooleanSetting("Only from the front",
            "Skip the axe when you're beside or behind their shield (it can't block you there): Auto Mace smashes straight away instead", true));
    public final NumberSetting window = nitro(new NumberSetting("Mace window",
            "How long after the axe the mace may still land (the shield stays down for 5 s; this is how long you keep falling for it)", 14, 6, 24, 1).suffix(" ticks"));
    public final BooleanSetting retryAxe = nitro(new BooleanSetting("Retry the axe",
            "Their shield is still up two ticks after the axe (the hit didn't register): axe once more instead of smashing into the shield", true));
    public final BooleanSetting explain = nitro(new BooleanSetting("Explain misses", "When a slam started but the mace never landed, say why", true));

    private boolean armed = true, retried;
    private String missWhy = "";

    /** Their shield is up and turned towards you: the half-circle in front of them. */
    private static boolean shieldFacing(ClientPlayerEntity p, LivingEntity t) {
        Vec3d toMe = p.getPos().subtract(t.getPos());
        Vec3d look = t.getRotationVector();
        return toMe.x * look.x + toMe.z * look.z > 0.0;
    }

    private void miss(String why) {
        if (!explain.get()) return;
        long now = System.currentTimeMillis();
        if (now - lastWarn < 2500) return;
        lastWarn = now;
        WraithClient.get().notifications().warn("Stun Slam", why);
    }
    private long lastSlam, lastWarn;
    private LivingEntity target, maceNext;
    private int maceSlot = -1, backSlot = -1, pendingTicks;

    public StunSlam() {
        super("Stun Slam", "Axe swap breaks the shield, mace swap smashes, back to back", Category.COMBAT);
        icon(Icon.STUN);
        sections(Section.MACE);
        targets.settings().forEach(this::add);
    }

    private boolean committed() {
        return WraithClient.get().modules().get(AutoMace.class).committed()
                || (MinecraftClient.getInstance().player != null && MinecraftClient.getInstance().player.getVelocity().y < -0.15
                && !MinecraftClient.getInstance().player.isOnGround() && Mace.fallen() >= minFall.tunedD() * 0.5);
    }

    private LivingEntity find(double range) {
        MinecraftClient mc = MinecraftClient.getInstance();
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (Entity e : mc.world.getEntities()) {
            if (!(e instanceof LivingEntity le) || !le.isBlocking() || !targets.valid(le)) continue;
            if (frontOnly.get() && !shieldFacing(mc.player, le)) continue;
            double d = Combat.reachTo(le);
            if (d <= range && d < bestD) {
                bestD = d;
                best = le;
            }
        }
        return best;
    }

    /** Will they still be in reach (and will you still be in the air) on the next tick? */
    private boolean nextTickLands(ClientPlayerEntity p, LivingEntity t) {
        if (requireFall.get() && Mace.landingNext()) return false;
        Vec3d rel = Combat.motion(t).subtract(p.getVelocity());
        Box next = t.getBoundingBox().offset(rel);
        return Combat.reachTo(next) <= p.getEntityInteractionRange() - 0.05;
    }

    private void restore() {
        if (backSlot >= 0 && swapBack.get()) InvUtil.selectBack(backSlot);
        backSlot = -1;
    }

    @Override
    protected void onDisable() { restore(); }

    @Override
    protected void onFrame(float dt) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!autoAim.get() || mc.currentScreen != null || mc.player == null || Combat.retreating()) return;
        // Keep aiming through the whole slam: before the axe, and between the axe and the mace
        // (it used to stop right after the axe, which is why the mace so often missed).
        LivingEntity t = maceNext != null ? maceNext : (armed ? target : null);
        if (t == null || !t.isAlive()) return;
        if (requireFall.get() && !committed() && maceNext == null) return; // never aim unless you're falling onto them
        Tracker.onTarget(mc.targetedEntity == t);
        Vec3d aim = Combat.innerPoint(t);
        Tracker.request(aim, Combat.catchUpSpeed((float) aimSpeed.tunedD(), aim), true, 41);
    }

    /** True while a stun slam on {@code t} is lined up or half done. */
    public boolean claims(Entity t) {
        if (!isEnabled()) return false;
        if (maceNext != null) return (t == null || t == maceNext) && dev.wraith.combat.Input.aimingAt(maceNext);
        if (!armed || target == null || (t != null && t != target) || !target.isBlocking()) return false;
        if (Mace.findAxe() < 0 || Mace.findMace(null) < 0 || !dev.wraith.combat.Input.aimingAt(target)) return false;
        return !requireFall.get() || committed();
    }

    /** True while the shield is down and the mace hit is still to come (Auto Mace waits for it). */
    public boolean hasPending() { return isEnabled() && maceNext != null; }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || mc.interactionManager == null) return;
        long now = System.currentTimeMillis();
        if (maceNext != null) {
            // The shield is down for 5 seconds: the mace can land on any tick while you're still
            // falling and in reach, not only the very next one. When you're both in the air, give
            // it the extra tick(s) so the swing goes out with them really in front of you.
            LivingEntity t = maceNext;
            pendingTicks++;
            boolean bothAir = !t.isOnGround() && !p.isOnGround();
            boolean landed = requireFall.get() && (p.isOnGround() || p.isTouchingWater());
            if (!targets.valid(t) || pendingTicks > window.getInt() || landed) {
                if (targets.valid(t)) miss(landed ? "You landed before the mace could reach them" : "They stayed out of reach for the whole mace window");
                maceNext = null;
                return;
            }
            if (retryAxe.get() && !retried && pendingTicks == 3 && t.isBlocking()) {
                // the axe didn't take the shield down: once more, then the mace
                int axe = Mace.findAxe();
                if (axe >= 0 && Input.aimingAt(t) && Mace.swapAttack(axe, t, -1)) {
                    retried = true;
                    pendingTicks = 0;
                }
                return;
            }
            if (pendingTicks <= (bothAir ? airDelay.getInt() : 0)) return;
            if (!Input.aimingAt(t) || (requireFall.get() && !Mace.smashing(minFall.tunedD()))) return;
            // re-read the hotbar: the mace may have moved since the axe hit
            if (!p.getInventory().getStack(maceSlot).isOf(net.minecraft.item.Items.MACE)) maceSlot = InvUtil.findHotbar(net.minecraft.item.Items.MACE, -1);
            if (maceSlot >= 0 && Mace.swapAttack(maceSlot, t, -1)) {
                Mace.smashed();
                maceNext = null;
            }
            return;
        }
        if (requireFall.get() ? (p.isOnGround() || p.isTouchingWater()) : now - lastSlam > 500) {
            armed = true;
            if (p.isOnGround()) restore();
        }
        if (Combat.retreating() || (requireFall.get() && !committed())) return;
        target = find(Mace.dynamicRange(aimRange.get()));
        if (!armed || target == null) return;
        int axe = Mace.findAxe();
        int mace = WraithClient.get().modules().get(AutoMace.class).pickMace(target);
        if (mace < 0) mace = Mace.findMace(null);
        if (axe < 0 || mace < 0) {
            if (now - lastWarn > 10000) {
                lastWarn = now;
                WraithClient.get().notifications().warn("Stun Slam", "Needs an axe and a mace in your hotbar");
            }
            return;
        }
        // As early as possible: the axe doesn't need a fall at all, only the mace does, so start as
        // soon as you're in reach if the smash will be on by the next tick.
        if (requireFall.get()) {
            float soon = Mace.fallen() + (float) Math.max(0, -p.getVelocity().y);
            if (soon < Math.max(1.5f, (float) minFall.tunedD())) return;
        }
        if (!Input.aimingAt(target)) return;
        int cur = p.getInventory().selectedSlot;
        if (backSlot < 0 && cur != axe && cur != mace) backSlot = cur;
        boolean hit = cur == axe ? Combat.attackRaw(target) : Mace.swapAttack(axe, target, -1);
        if (!hit) return;
        maceNext = target;
        maceSlot = mace;
        pendingTicks = 0;
        retried = false;
        armed = false;
        lastSlam = now;
    }

    @Override
    public void onWorldChange() {
        target = null;
        maceNext = null;
        armed = true;
        backSlot = -1;
    }
}
