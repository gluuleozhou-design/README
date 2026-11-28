package dev.wraith.module.impl.mace;

import dev.wraith.combat.InvUtil;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.module.Triggerable;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.KeybindSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;

/**
 * Throws an ender pearl, then a wind charge straight after it along the same line, so the
 * charge catches up with the pearl and blasts it onwards. Runs from the trigger key, or
 * automatically after pearls you throw yourself. Both throws use your real aim.
 */
public final class PearlCatch extends Module implements Triggerable {
    public final KeybindSetting trigger = add(new KeybindSetting("Trigger key", "Throw a pearl and catch it from any slot", dev.wraith.keybind.Keybind.NONE));
    public final BooleanSetting afterManual = add(new BooleanSetting("After your own throws", "Also follow up pearls you throw yourself", true));
    public final NumberSetting minUp = add(new NumberSetting("Min upward angle", "Only follow pearls thrown at least this far above level (sideways throws are left alone)", 30, 5, 85, 1).suffix("\u00b0"));
    public final NumberSetting delay = add(new NumberSetting("Delay", "Ticks between the pearl and the wind charge", 1, 0, 6, 1).suffix(" ticks"));
    public final BooleanSetting swapBack = add(new BooleanSetting("Swap back", "Return to the slot you were on afterwards", true));

    public final BooleanSetting intercept = nitro(new BooleanSetting("Intercept aim",
            "Aim the wind charge where your pearl will be when the charge reaches it (the pearl drops as it flies; the charge goes straight), a quick small correction before the throw", true));
    public final NumberSetting maxCorrection = nitro(new NumberSetting("Max correction", "The biggest aim correction allowed for the catch; past it, the charge goes along your aim as before", 20, 3, 45, 1).suffix("\u00b0")
            .visibleWhen(() -> intercept.get()));

    private int waiting = -1, aimTicks;

    /** Your newest pearl in flight, or null. */
    private static net.minecraft.entity.projectile.thrown.EnderPearlEntity myPearl(ClientPlayerEntity p) {
        net.minecraft.entity.projectile.thrown.EnderPearlEntity best = null;
        for (var e : MinecraftClient.getInstance().world.getEntities()) {
            if (e instanceof net.minecraft.entity.projectile.thrown.EnderPearlEntity pe && pe.getOwner() == p
                    && (best == null || pe.age < best.age)) best = pe;
        }
        return best;
    }

    /**
     * The yaw and pitch that meet the pearl: steps the pearl forward (drag 0.99, gravity 0.03 a
     * tick, as vanilla) and finds the tick where a charge leaving your eyes at 1.5 blocks a tick
     * would arrive at the same spot. Null when there's no meeting point in two seconds.
     */
    private static float[] interceptAngles(ClientPlayerEntity p, net.minecraft.entity.Entity pearl) {
        net.minecraft.util.math.Vec3d eye = p.getEyePos(), pos = pearl.getPos(), v = pearl.getVelocity();
        for (int k = 1; k <= 40; k++) {
            pos = pos.add(v);
            v = v.multiply(0.99).add(0, -0.03, 0);
            double travel = 1.5 * (k - 1); // the charge leaves next tick
            if (travel >= eye.distanceTo(pos)) {
                net.minecraft.util.math.Vec3d d = pos.subtract(eye);
                float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
                float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
                return new float[] {yaw, pitch};
            }
        }
        return null;
    }
    private int origSlot = -1;
    private int pearlsBefore = -1;

    public PearlCatch() {
        super("Pearl Catch", "Pearl, then a wind charge along the same line to boost it", Category.COMBAT);
        icon(Icon.PEARL);
        sections(Section.MACE);
    }

    @Override
    public KeybindSetting triggerKey() { return trigger; }

    @Override
    public void trigger() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null || mc.currentScreen != null || waiting >= 0) return;
        if (-p.getPitch() < minUp.get()) return; // only when you're throwing upwards
        int pearl = InvUtil.findHotbar(Items.ENDER_PEARL, -1);
        if (pearl < 0 || InvUtil.findHotbar(Items.WIND_CHARGE, -1) < 0) return;
        if (p.getItemCooldownManager().isCoolingDown(p.getInventory().getStack(pearl))) return;
        origSlot = p.getInventory().selectedSlot;
        pearlsBefore = -1;
        if (!InvUtil.canSwitch(pearl)) return;
        dev.wraith.combat.Interact.useItem(pearl); // number key + right click
        dev.wraith.WraithClient.get().modules().get(dev.wraith.module.impl.combat.AutoPearlCrystal.class).onPearlThrown();
        waiting = delay.getInt();
        if (waiting == 0) fireWind();
    }

    /** Right click with a pearl in hand (vanilla throws it this tick). */
    public void onManualThrow() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!isEnabled() || !afterManual.get() || waiting >= 0 || mc.player == null) return;
        if (-mc.player.getPitch() < minUp.get()) return; // thrown sideways or down: not a catch
        if (InvUtil.findHotbar(Items.WIND_CHARGE, -1) < 0) return;
        if (mc.player.getItemCooldownManager().isCoolingDown(mc.player.getMainHandStack())) return;
        origSlot = mc.player.getInventory().selectedSlot;
        pearlsBefore = mc.player.getMainHandStack().getCount();
        waiting = delay.getInt() + 1; // vanilla's throw happens later this tick
    }

    @Override
    protected void onPreTick() {
        if (waiting < 0) return;
        if (MinecraftClient.getInstance().currentScreen != null) {
            waiting = -1;
            return;
        }
        if (waiting > 0 && --waiting > 0) return;
        fireWind();
    }

    private void fireWind() {
        waiting = -1;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.interactionManager == null) return;
        if (pearlsBefore >= 0 && origSlot >= 0 && !p.isCreative()
                && p.getInventory().getStack(origSlot).isOf(Items.ENDER_PEARL)
                && p.getInventory().getStack(origSlot).getCount() >= pearlsBefore) return; // the pearl never left
        int wind = InvUtil.findHotbar(Items.WIND_CHARGE, -1);
        if (wind < 0) return;
        if (intercept.get()) {
            var pearl = myPearl(p);
            float[] want = pearl == null ? null : interceptAngles(p, pearl);
            if (want != null) {
                float dy = net.minecraft.util.math.MathHelper.wrapDegrees(want[0] - p.getYaw()), dp = want[1] - p.getPitch();
                double off = Math.hypot(dy, dp);
                if (off > 0.6 && off <= maxCorrection.get() && aimTicks < 3) {
                    // a quick correction first (at most three ticks), then the throw
                    dev.wraith.combat.Rotator.configure(170f, 0f, true);
                    dev.wraith.combat.Rotator.aimAngles(p.getYaw() + dy, want[1]);
                    aimTicks++;
                    waiting = 1;
                    return;
                }
            }
        }
        aimTicks = 0;
        if (!InvUtil.canSwitch(wind)) {
            waiting = 1; // one switch per tick: try again next tick
            return;
        }
        dev.wraith.combat.Interact.useItem(wind); // number key + right click, along your real aim
        if (swapBack.get() && origSlot >= 0) InvUtil.selectBack(origSlot);
    }

    @Override
    public void onWorldChange() {
        waiting = -1;
        aimTicks = 0;
    }
}
