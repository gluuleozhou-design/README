package dev.wraith.module.impl.combat;

import dev.wraith.combat.AnchorController;
import dev.wraith.combat.InvUtil;
import dev.wraith.combat.Rotator;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.NumberSetting;
import dev.wraith.setting.BooleanSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;

/**
 * When your health drops low, looks down at your feet with a quick mouse-like flick, throws a
 * splash potion of healing from your hotbar, switches back and looks up again.
 */
public final class AutoHealthPot extends Module {
    public final NumberSetting health = add(new NumberSetting("Health", "Throw a potion at or below this health", 8, 1, 19, 1).suffix(" HP"));
    public final NumberSetting pitch = add(new NumberSetting("Throw angle", "How far down to look when throwing (90 = straight down)", 86, 60, 90, 1).suffix("\u00b0"));
    public final NumberSetting aimSpeed = add(new NumberSetting("Aim speed", "Camera speed for the flick", 140, 40, 180, 5).suffix("\u00b0/tick"));
    public final NumberSetting delay = add(new NumberSetting("Delay", "Minimum time between potions", 450, 100, 2000, 25).suffix(" ms"));
    public final BooleanSetting returnAim = add(new BooleanSetting("Return aim", "Look back up afterwards", true));

    private enum Step { IDLE, AIM }

    private Step step = Step.IDLE;
    private float savedYaw, savedPitch;
    private int ticks, potSlot;
    private long lastThrow;

    public AutoHealthPot() {
        super("Auto Health Pot", "Throws a healing potion at your feet when you're low", Category.COMBAT);
        icon(Icon.POTION);
        sections(Section.POT, Section.NETH_POT);
        inline(health);
    }

    static boolean isHealing(ItemStack s) {
        if (!s.isOf(Items.SPLASH_POTION)) return false;
        PotionContentsComponent c = s.get(DataComponentTypes.POTION_CONTENTS);
        if (c == null) return false;
        for (StatusEffectInstance e : c.getEffects()) if (e.getEffectType().equals(StatusEffects.INSTANT_HEALTH)) return true;
        return false;
    }

    private int findPot() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        for (int i = 0; i < 9; i++) if (isHealing(p.getInventory().getStack(i))) return i;
        return -1;
    }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.currentScreen != null || mc.interactionManager == null || AnchorController.isRunning()) {
            if (step != Step.IDLE) Rotator.stop();
            step = Step.IDLE;
            return;
        }
        long now = System.currentTimeMillis();
        if (step == Step.IDLE) {
            if (p.getHealth() > health.get() || now - lastThrow < delay.getInt() || p.isUsingItem() || dev.wraith.combat.Combat.retreating()) return;
            potSlot = findPot();
            if (potSlot < 0) return;
            savedYaw = p.getYaw();
            savedPitch = p.getPitch();
            ticks = 0;
            step = Step.AIM;
            Rotator.configure(aimSpeed.getFloat(), 0.15f, true);
            Rotator.aimAngles(p.getYaw(), pitch.getFloat());
            return;
        }
        // AIM: throw once the camera is down
        if (++ticks > 12) {
            step = Step.IDLE;
            InvUtil.release(this);
            Rotator.stop();
            return;
        }
        InvUtil.reserve(this, 400); // aiming down for the throw: nothing else switches or swings
        if (p.getPitch() < pitch.getFloat() - 4f) {
            if (!Rotator.isActive()) Rotator.aimAngles(p.getYaw(), pitch.getFloat());
            return;
        }
        if (!InvUtil.slotHas(potSlot, Items.SPLASH_POTION)) {
            step = Step.IDLE;
            return;
        }
        int back = p.getInventory().selectedSlot;
        boolean[] thrown = {false};
        InvUtil.as(this, () -> {
            if (!InvUtil.canSwitch(potSlot)) return;
            thrown[0] = dev.wraith.combat.Interact.useItem(potSlot); // number key + right click
        });
        if (!thrown[0]) return;
        InvUtil.release(this);
        InvUtil.selectBack(back);
        lastThrow = now;
        step = Step.IDLE;
        if (returnAim.get()) Rotator.aimAngles(savedYaw, savedPitch);
        else Rotator.stop();
    }

    @Override
    public void onWorldChange() {
        step = Step.IDLE;
    }
}
