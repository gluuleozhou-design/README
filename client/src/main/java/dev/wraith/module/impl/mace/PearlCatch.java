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

    private int waiting = -1;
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
    }
}
