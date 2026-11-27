package dev.wraith.module.impl.mace;

import dev.wraith.WraithClient;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Mace;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.module.Section;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;

/**
 * Attribute swap: when you hit with your weapon, the hit is sent from another hotbar item and
 * you're switched straight back, all inside one server tick. The server still has your
 * weapon's attack attributes for that tick, so the hit keeps your weapon's damage and gains the
 * other item's enchantments (Breach's armour cut, Density's smash bonus, an axe's shield
 * disable...). Applies to your own clicks and to Trigger Bot and Kill Aura. It's a number-key
 * press plus your attack key in the same tick (which a player can do), and the number key for
 * your weapon on the next tick.
 */
public final class AttributeSwap extends Module {
    public final ModeSetting swapTo = add(new ModeSetting("Swap to", "Which item the hit is sent from",
            "Breach mace", "Breach mace", "Density mace", "Smart mace", "Axe", "Hotbar slot"));
    public final NumberSetting slot = add(new NumberSetting("Slot", "Hotbar slot to swap to", 1, 1, 9, 1)
            .visibleWhen(() -> swapTo.is("Hotbar slot")));
    public final BooleanSetting playersOnly = add(new BooleanSetting("Players only", "Only swap when hitting players", false));
    public final BooleanSetting notWhileFalling = add(new BooleanSetting("Not while smashing", "Leave falling hits to Auto Mace and Stun Slam", true));

    private long lastWarn;

    public AttributeSwap() {
        super("Attribute Swap", "Hit with your weapon's damage and another item's enchantments", Category.COMBAT);
        icon(Icon.SWAP);
        sections(Section.MACE, Section.SWORD);
    }

    private int targetSlot(Entity target) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return switch (swapTo.get()) {
            case "Breach mace" -> {
                int s = Mace.findMace(Enchantments.BREACH);
                yield s >= 0 && Mace.has(p.getInventory().getStack(s), Enchantments.BREACH) ? s : -1;
            }
            case "Density mace" -> {
                int s = Mace.findMace(Enchantments.DENSITY);
                yield s >= 0 && Mace.has(p.getInventory().getStack(s), Enchantments.DENSITY) ? s : -1;
            }
            case "Smart mace" -> target instanceof LivingEntity le ? Mace.bestMace(le) : Mace.findMace(null);
            case "Axe" -> Mace.findAxe();
            default -> slot.getInt() - 1;
        };
    }

    private boolean applies(Entity target, boolean force) {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if ((!isEnabled() && !force) || p == null || !(target instanceof LivingEntity)) return false;
        if (playersOnly.get() && !(target instanceof PlayerEntity)) return false;
        if (!Combat.isWeapon(p.getMainHandStack()) || Mace.isMace(p.getMainHandStack())) return false;
        return !(notWhileFalling.get() && Mace.smashing(1.5));
    }

    /** Performs the swap hit if it applies. @return true if the hit was sent. */
    public boolean swapAttack(Entity target) { return swapAttackFor(target, false); }

    /**
     * Swap hit on {@code target} if it's valid right now (a weapon in hand, the swap item in the
     * hotbar, not a smash). {@code force} lets Trigger Bot use it while this module is off.
     */
    public boolean swapAttackFor(Entity target, boolean force) {
        if (!applies(target, force)) return false;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        int to = targetSlot(target);
        int back = p.getInventory().selectedSlot;
        if (to < 0 || to == back) {
            long now = System.currentTimeMillis();
            if (to < 0 && isEnabled() && now - lastWarn > 10000) {
                lastWarn = now;
                WraithClient.get().notifications().warn("Attribute Swap", "No " + swapTo.get().toLowerCase() + " in your hotbar");
            }
            return false;
        }
        return Mace.swapAttack(to, target, back); // number key + attack this tick, number key back next tick
    }

    /** Your own left click on an entity. @return true to replace vanilla's hit. */
    public boolean onAttackPress() {
        MinecraftClient mc = MinecraftClient.getInstance();
        Entity t = mc.targetedEntity;
        return t != null && swapAttack(t);
    }

    @Override
    public String getSuffix() { return swapTo.get(); }
}
