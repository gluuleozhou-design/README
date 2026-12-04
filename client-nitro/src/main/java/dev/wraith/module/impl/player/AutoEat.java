package dev.wraith.module.impl.player;

import dev.wraith.combat.AnchorController;
import dev.wraith.combat.InvUtil;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.Set;

/**
 * Eats when you get hungry: switches to food from your hotbar and holds right click, like you
 * would, then switches back. Never eats golden apples (Auto Gapple handles those) or food with
 * bad side effects, and holds off while you're fighting.
 */
public final class AutoEat extends Module {
    private static final Set<net.minecraft.item.Item> SKIP = Set.of(Items.GOLDEN_APPLE, Items.ENCHANTED_GOLDEN_APPLE, Items.ROTTEN_FLESH,
            Items.SPIDER_EYE, Items.POISONOUS_POTATO, Items.PUFFERFISH, Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW, Items.CHICKEN);

    public final NumberSetting hunger = add(new NumberSetting("Hunger threshold", "Eat when hunger drops to this (20 = full)", 14, 1, 19, 1));
    public final ModeSetting prefer = add(new ModeSetting("Prefer", "Which food to pick first", "Saturation", "Saturation", "Hunger", "Any"));
    public final BooleanSetting pauseCombat = add(new BooleanSetting("Pause in combat", "Hold off while you've been hurt or attacked recently", true));
    public final BooleanSetting topUp = nitro(new BooleanSetting("Top up to heal",
            "Hurt and out of a fight: eat up to 18 hunger even above the threshold, since health only regenerates from 18 up", true));
    public final BooleanSetting noWaste = nitro(new BooleanSetting("No waste", "Prefer food that fills what you're missing over a bigger one that would overflow", true));

    private int slot = -1, back = -1, ticks, sinceHurt = 100;
    private boolean eating;

    public AutoEat() {
        super("Auto Eat", "Eats for you when you get hungry", Category.PLAYER);
        icon(Icon.FOOD);
        inline(hunger);
    }

    /** Hungry enough to eat now: at the threshold, or (topping up) below 18 while hurt. */
    private boolean hungry(ClientPlayerEntity p) {
        int food = p.getHungerManager().getFoodLevel();
        if (food <= hunger.getInt()) return true;
        return topUp.get() && food < 18 && p.getHealth() < p.getMaxHealth() && sinceHurt >= 100;
    }

    private int pickFood(ClientPlayerEntity p) {
        int best = -1;
        float bestScore = -Float.MAX_VALUE;
        int missing = 20 - p.getHungerManager().getFoodLevel();
        for (int i = 0; i < 9; i++) {
            ItemStack s = p.getInventory().getStack(i);
            if (s.isEmpty() || SKIP.contains(s.getItem())) continue;
            FoodComponent f = s.get(DataComponentTypes.FOOD);
            if (f == null) continue;
            float score = switch (prefer.get()) {
                case "Saturation" -> f.saturation();
                case "Hunger" -> f.nutrition();
                default -> 1f;
            };
            if (noWaste.get() && f.nutrition() > missing + 1) score -= (f.nutrition() - missing) * 0.75f; // overflow is wasted
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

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
        if (p == null) return;
        sinceHurt = p.hurtTime > 0 ? 0 : sinceHurt + 1;
        if (mc.currentScreen != null) {
            stop(mc);
            return;
        }
        if (eating) {
            ticks++;
            InvUtil.reserve(this, 600);
            boolean gone = !p.getInventory().getStack(slot).contains(DataComponentTypes.FOOD);
            if (p.getInventory().selectedSlot != slot || ticks > 50 || (!p.isUsingItem() && ticks > 6) || gone
                    || (pauseCombat.get() && sinceHurt < 2)) stop(mc);
            else dev.wraith.combat.Input.hold(mc.options.useKey, true);
            return;
        }
        if (!hungry(p) || p.isUsingItem() || p.isCreative()) return;
        if (pauseCombat.get() && (sinceHurt < 60 || dev.wraith.combat.Keys.held(mc.options.attackKey))) return;
        if (AnchorController.isRunning() || lookingAtSomethingUsable(mc)) return;
        if (dev.wraith.WraithClient.get().modules().get(dev.wraith.module.impl.combat.AutoGapple.class).isEating()) return;
        slot = pickFood(p);
        if (slot < 0) return;
        back = p.getInventory().selectedSlot;
        InvUtil.reserve(this, 2500); // your hands are the food's until it's eaten
        InvUtil.as(this, () -> InvUtil.select(slot));
        if (p.getInventory().selectedSlot != slot) {
            InvUtil.release(this); // the switch goes next tick: never hold right click on anything else, and free your hands meanwhile
            return;
        }
        dev.wraith.combat.Input.hold(mc.options.useKey, true); // hold right click: a real press, like eating by hand
        eating = true;
        ticks = 0;
    }

    @Override
    public void onWorldChange() { eating = false; }
}
