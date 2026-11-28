package dev.wraith.module.impl.combat;

import dev.wraith.combat.AnchorController;
import dev.wraith.combat.InvUtil;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

/**
 * Eats a golden apple when you're low: switches to it and holds right click like you would,
 * then switches back once it's eaten. Skips while you're looking at something you'd open
 * instead, and while regeneration from the last apple is still running.
 */
public final class AutoGapple extends Module {
    public final NumberSetting health = add(new NumberSetting("Health", "Eat at or below this health", 10, 1, 19, 1).suffix(" HP"));
    public final ModeSetting apple = nitro(new ModeSetting("Apple",
            "Smart: a normal apple usually, an enchanted one when you're close to dying, burning without fire resistance or about to take a big hit",
            "Smart", "Smart", "Normal first", "Enchanted first"));
    public final BooleanSetting keepAbsorption = nitro(new BooleanSetting("Keep absorption up",
            "In a fight (hurt lately, a player close): eat again when your absorption hearts are gone, before your health is low", true));
    public final NumberSetting absorbBelow = nitro(new NumberSetting("Absorption below", "Health at or below which a fight refresh is worth an apple", 16, 8, 20, 1).suffix(" HP"));
    public final BooleanSetting skipRegen = add(new BooleanSetting("Skip while regenerating", "Don't eat again while Regeneration is active", true));

    private int slot = -1, back = -1, ticks;
    private boolean eating;

    public AutoGapple() {
        super("Auto Gapple", "Eats a golden apple when your health gets low", Category.COMBAT);
        icon(Icon.GAPPLE);
        sections(Section.UHC, Section.NETH_POT);
        inline(health);
    }

    public boolean isEating() { return isEnabled() && eating; }

    private int find(ClientPlayerEntity p) {
        int normal = InvUtil.findHotbar(Items.GOLDEN_APPLE, -1), ench = InvUtil.findHotbar(Items.ENCHANTED_GOLDEN_APPLE, -1);
        boolean wantEnch;
        if (apple.is("Normal first")) wantEnch = false;
        else if (apple.is("Enchanted first")) wantEnch = true;
        else wantEnch = needsEnchanted(p);
        if (wantEnch) return ench >= 0 ? ench : normal;
        return normal >= 0 ? normal : ench;
    }

    /** An enchanted apple is worth it: nearly dead, on fire with nothing against it, or a big blast or hit on the way. */
    private static boolean needsEnchanted(ClientPlayerEntity p) {
        float hp = p.getHealth() + p.getAbsorptionAmount();
        if (p.getHealth() <= 5f) return true;
        if (p.isOnFire() && !p.hasStatusEffect(StatusEffects.FIRE_RESISTANCE)) return true;
        return dev.wraith.model.Sense.threat() >= hp - 2f;
    }

    /** In a fight: hurt in the last few seconds with a player close by. */
    private boolean inFight(MinecraftClient mc, ClientPlayerEntity p) {
        if (System.currentTimeMillis() - lastHurtAt > 4000) return false;
        for (var o : mc.world.getPlayers()) if (o != p && o.isAlive() && o.squaredDistanceTo(p) < 10 * 10) return true;
        return false;
    }

    private long lastHurtAt;

    private boolean lookingAtSomethingUsable(MinecraftClient mc) {
        HitResult hr = mc.crosshairTarget;
        if (hr instanceof BlockHitResult bhr && hr.getType() == HitResult.Type.BLOCK) {
            BlockState s = mc.world.getBlockState(bhr.getBlockPos());
            return s.hasBlockEntity() || s.createScreenHandlerFactory(mc.world, bhr.getBlockPos()) != null;
        }
        return hr != null && hr.getType() == HitResult.Type.ENTITY;
    }

    private void stop(MinecraftClient mc) {
        if (eating) {
            dev.wraith.combat.Input.restore(mc.options.useKey);
            if (back >= 0) InvUtil.as(this, () -> InvUtil.select(back));
        }
        eating = false;
        InvUtil.release(this);
    }

    @Override
    protected void onDisable() { stop(MinecraftClient.getInstance()); }

    @Override
    protected void onPreTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p != null && p.hurtTime == p.maxHurtTime - 1) lastHurtAt = System.currentTimeMillis();
        if (p == null || mc.currentScreen != null) {
            stop(mc);
            return;
        }
        if (eating) {
            ticks++;
            InvUtil.reserve(this, 600);
            boolean done = !p.getInventory().getStack(slot).isOf(Items.GOLDEN_APPLE) && !p.getInventory().getStack(slot).isOf(Items.ENCHANTED_GOLDEN_APPLE);
            if (p.getInventory().selectedSlot != slot || ticks > 45 || (!p.isUsingItem() && ticks > 6) || done) stop(mc);
            else dev.wraith.combat.Input.hold(mc.options.useKey, true);
            return;
        }
        double eatAt = health.tunedD();
        if (dev.wraith.model.Sense.active()) {
            // the model: regrouping tops up early, all in it doesn't stop to eat unless it's critical,
            // and Sentinel waits for a moment when nothing charged is on it (a gapple takes 1.6 s)
            var in = dev.wraith.model.Sense.intent();
            var d = dev.wraith.model.Sense.doc();
            if (in == dev.wraith.model.Intent.REGROUP) eatAt = Math.min(19, eatAt + 4);
            if (in == dev.wraith.model.Intent.ALL_IN) eatAt = Math.min(eatAt, d.allInEatBelow);
            if (d.safeEating && p.getHealth() > 6f && p.getHealth() <= eatAt && dev.wraith.model.Sense.threat() >= 4f) return;
        }
        boolean refresh = keepAbsorption.get() && p.getAbsorptionAmount() <= 0f && p.getHealth() <= absorbBelow.tunedD()
                && !p.hasStatusEffect(StatusEffects.REGENERATION) && inFight(mc, p);
        if ((p.getHealth() > eatAt && !refresh) || p.isUsingItem() || AnchorController.isRunning() || dev.wraith.combat.Combat.retreating()) return;
        if (skipRegen.get() && p.hasStatusEffect(StatusEffects.REGENERATION)) return;
        if (lookingAtSomethingUsable(mc)) return;
        slot = find(p);
        if (slot < 0) return;
        back = p.getInventory().selectedSlot;
        InvUtil.reserve(this, 2500); // your hands are the food's until it's eaten
        InvUtil.as(this, () -> InvUtil.select(slot));
        if (p.getInventory().selectedSlot != slot) {
            InvUtil.release(this); // the switch goes next tick: never hold right click on anything else, and free your hands meanwhile
            return;
        }
        dev.wraith.combat.Input.hold(mc.options.useKey, true); // hold right click (a real press), exactly like eating by hand
        eating = true;
        ticks = 0;
    }

    @Override
    public void onWorldChange() { eating = false; }
}
