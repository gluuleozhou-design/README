package dev.wraith.module.impl.combat;

import dev.wraith.combat.Input;
import dev.wraith.combat.Keys;
import dev.wraith.combat.Move;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Jumps the moment you're hit while on the ground (a jump reset). The knockback arrives as a
 * velocity at the start of a tick, while you're still on the ground: a jump that same tick
 * replaces its upward part with your own jump, and if you sprint at them as you jump, the jump's
 * push along where you face (0.2) eats into the knockback too, so you lose far less ground and
 * can trade back sooner. Your own jump, forward and sprint keys, for that one tick; never when
 * the push would take you off a ledge. Steps aside while Sword Bot is driving (it does its own).
 */
public final class JumpReset extends Module {
    public final NumberSetting chance = add(new NumberSetting("Chance", "How often to jump reset a hit", 100, 10, 100, 5).suffix("%"));
    public final NumberSetting delay = add(new NumberSetting("Delay", "Ticks after the hit before jumping (0 = the same tick; later jumps reset less)", 0, 0, 2, 1).suffix(" ticks"));
    public final BooleanSetting sprintInto = add(new BooleanSetting("Sprint into it",
            "As you jump, sprint at whoever hit you (when they're in front of you and you're not backing off): less knockback still", true));

    public final BooleanSetting smartSkip = nitro(new BooleanSetting("Smart skip",
            "Don't jump where a jump can't help: a block right above your head (you'd bonk and lose the reset), or standing in a cobweb", true));

    private int lastHurt, due = -1;

    /** A jump here would do nothing useful: a ceiling within a block of your head, or a web around you. */
    public static boolean jumpUseless(ClientPlayerEntity p) {
        var w = MinecraftClient.getInstance().world;
        net.minecraft.util.math.BlockPos head = net.minecraft.util.math.BlockPos.ofFloored(p.getX(), p.getBoundingBox().maxY + 0.4, p.getZ());
        if (!w.getBlockState(head).getCollisionShape(w, head).isEmpty()) return true;
        net.minecraft.util.math.BlockPos feet = p.getBlockPos();
        return w.getBlockState(feet).isOf(net.minecraft.block.Blocks.COBWEB) || w.getBlockState(feet.up()).isOf(net.minecraft.block.Blocks.COBWEB);
    }
    private boolean holdingJump, holdingForward;

    public JumpReset() {
        super("Jump Reset", "Jumps as you're hit to take less knockback", Category.COMBAT);
        icon(Icon.JUMP);
        sections(Section.SWORD, Section.UHC, Section.POT, Section.NETH_POT, Section.MACE);
    }

    /**
     * True the tick someone actually hit you: your hurt time just went up AND a player or mob
     * within reach is mid-swing. Fall damage, fire, lava, potions and cactus don't count.
     */
    public static boolean justHit(ClientPlayerEntity p, int last) {
        if (!(p.hurtTime > last && p.hurtTime >= 9)) return false;
        MinecraftClient mc = MinecraftClient.getInstance();
        for (net.minecraft.entity.Entity e : mc.world.getEntities()) {
            if (e == p || !(e instanceof net.minecraft.entity.LivingEntity le) || !le.isAlive()) continue;
            if (le.squaredDistanceTo(p) > 6.0 * 6.0) continue;
            if (le.handSwinging) return true; // melee hit
        }
        return false;
    }

    /** Whoever just hit you: the nearest living thing in reach that's mid-swing. */
    private static net.minecraft.entity.LivingEntity hitter(ClientPlayerEntity p) {
        MinecraftClient mc = MinecraftClient.getInstance();
        net.minecraft.entity.LivingEntity best = null;
        double bestD = 36;
        for (net.minecraft.entity.Entity e : mc.world.getEntities()) {
            if (e == p || !(e instanceof net.minecraft.entity.LivingEntity le) || !le.isAlive() || !le.handSwinging) continue;
            double d = le.squaredDistanceTo(p);
            if (d < bestD) {
                bestD = d;
                best = le;
            }
        }
        return best;
    }

    private void letGo(MinecraftClient mc) {
        if (holdingJump) Input.restore(mc.options.jumpKey);
        if (holdingForward) {
            Input.restore(mc.options.forwardKey);
            var w = dev.wraith.WraithClient.get();
            if (w != null && w.modules().get(dev.wraith.module.impl.movement.Sprint.class).isEnabled()) Input.hold(mc.options.sprintKey, true);
            else Input.restore(mc.options.sprintKey);
        }
        holdingJump = holdingForward = false;
    }

    @Override
    protected void onDisable() { letGo(MinecraftClient.getInstance()); }

    @Override
    protected void onPreTick() {
        MinecraftClient mc0 = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc0.player;
        if (p == null) return;
        letGo(mc0); // a jump is one tick of the key
        if (justHit(p, lastHurt) && p.isOnGround() && !p.isTouchingWater() && !p.isClimbing()
                && MinecraftClient.getInstance().currentScreen == null
                && ThreadLocalRandom.current().nextInt(100) < chance.tunedInt()) {
            due = delay.getInt();
        }
        lastHurt = p.hurtTime;
        if (due < 0) return;
        if (due-- > 0) return;
        due = -1;
        var mods = dev.wraith.WraithClient.get().modules();
        if (!p.isOnGround() || Move.drivenBy(mods.get(SwordBot.class))) return; // Sword Bot jump resets on its own
        if (smartSkip.get() && jumpUseless(p)) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        Input.hold(mc.options.jumpKey, true);
        holdingJump = true;
        net.minecraft.entity.LivingEntity who = hitter(p);
        if (sprintInto.get() && who != null && !Keys.held(mc.options.backKey) && p.getHungerManager().getFoodLevel() > 6) {
            net.minecraft.util.math.Vec3d look = p.getRotationVector();
            net.minecraft.util.math.Vec3d to = who.getPos().subtract(p.getPos());
            double cos = (look.x * to.x + look.z * to.z) / Math.max(1e-6, Math.hypot(look.x, look.z) * Math.hypot(to.x, to.z));
            if (cos > 0.6 && !Move.unsafe(new net.minecraft.util.math.Vec3d(look.x, 0, look.z), 1.6, 3)) {
                Input.hold(mc.options.forwardKey, true);
                Input.hold(mc.options.sprintKey, true);
                holdingForward = true;
            }
        }
    }

    @Override
    public void onWorldChange() {
        lastHurt = 0;
        due = -1;
        holdingJump = holdingForward = false;
    }
}
