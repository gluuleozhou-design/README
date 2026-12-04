package dev.wraith.module.impl.client;

import dev.wraith.WraithClient;
import dev.wraith.combat.AnchorController;
import dev.wraith.combat.Combat;
import dev.wraith.combat.Input;
import dev.wraith.combat.TargetFilter;
import dev.wraith.module.Category;
import dev.wraith.module.Module;
import dev.wraith.render.Icon;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.player.PlayerEntity;

import java.util.ArrayList;
import java.util.List;

/**
 * Tells you why the modules aren't doing anything on a server: keybinds Wraith needs that
 * aren't bound, what's holding the fighting modules back right now, and why nearby players
 * aren't being picked as targets. Turn it on, stand near someone, read the notifications.
 */
public final class Diagnostics extends Module {
    public final dev.wraith.setting.BooleanSetting healthCheck = nitro(new dev.wraith.setting.BooleanSetting("Health check",
            "When turned on, also list anything Wraith couldn't set up this session (the custom font, a hook, a game member it reads) and write it all to wraith/compat.txt", true));

    private long last;
    private String lastRules = "";

    public Diagnostics() {
        super("Diagnostics", "Explains why modules aren't acting on this server", Category.CLIENT);
        icon(Icon.PULSE);
    }

    @Override
    protected void onEnable() {
        last = 0;
        lastRules = "";
        // the keys Wraith will press for you, as it read them from your controls
        var n = WraithClient.get().notifications();
        if (healthCheck.get()) {
            var problems = dev.wraith.util.Health.problems();
            if (problems.isEmpty()) n.success("Diagnostics", "Health check: everything set up fine");
            else problems.forEach((feature, why) -> n.warn("Diagnostics", feature + " is off: " + why));
            dev.wraith.util.Compat.report(); // hooks seen so far + these problems, in wraith/compat.txt
        }
        n.info("Diagnostics", "Your keys, as Wraith uses them: " + dev.wraith.combat.Keys.summary());
        if (MinecraftClient.getInstance().player != null) {
            n.info("Diagnostics", "Anchor: " + dev.wraith.combat.KeyPlans.anchor(false));
            n.info("Diagnostics", "Safe anchor: " + dev.wraith.combat.KeyPlans.anchor(true));
            n.info("Diagnostics", "Auto Totem: " + dev.wraith.combat.KeyPlans.totem());
        }
    }

    private static boolean bound(KeyBinding k) {
        InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(k);
        return key != null && !key.equals(InputUtil.UNKNOWN_KEY);
    }

    @Override
    protected void onTick() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        long now = System.currentTimeMillis();
        if (p == null || now - last < 5000) return;
        last = now;
        var n = WraithClient.get().notifications();

        // keys Wraith presses for you
        List<String> unbound = new ArrayList<>();
        if (!bound(mc.options.attackKey)) unbound.add("attack");
        if (!bound(mc.options.useKey)) unbound.add("use");
        if (!bound(mc.options.inventoryKey)) unbound.add("inventory");
        if (!bound(mc.options.swapHandsKey)) unbound.add("swap hands");
        for (int i = 0; i < 9; i++) if (!bound(mc.options.hotbarKeys[i])) unbound.add("hotbar " + (i + 1));
        if (!unbound.isEmpty()) n.warn("Diagnostics", "Unbound keys Wraith needs: " + String.join(", ", unbound));

        // keys shared with another binding: vanilla gives a physical key press to only one binding
        // per key (Wraith presses the binding itself, so its own presses aren't affected)
        List<String> shared = new ArrayList<>();
        KeyBinding[] needed = {mc.options.attackKey, mc.options.useKey, mc.options.inventoryKey, mc.options.swapHandsKey,
                mc.options.jumpKey, mc.options.sprintKey, mc.options.forwardKey};
        for (KeyBinding k : needed) {
            InputUtil.Key key = KeyBindingHelper.getBoundKeyOf(k);
            if (key == null || key.equals(InputUtil.UNKNOWN_KEY)) continue;
            for (KeyBinding other : mc.options.allKeys) {
                if (other == k || !key.equals(KeyBindingHelper.getBoundKeyOf(other))) continue;
                shared.add(Text.translatable(k.getTranslationKey()).getString() + " / " + Text.translatable(other.getTranslationKey()).getString());
            }
        }
        if (!shared.isEmpty()) n.warn("Diagnostics", "Keys bound twice (Wraith's own presses still reach the right one, but vanilla gives YOUR press of that key to only one of them): " + String.join(", ", shared));

        // the server's combat rules, and whether it's counting your hits
        String rules = dev.wraith.combat.Rules.describe();
        if (!rules.equals(lastRules)) n.info("Diagnostics", "Combat rules: " + rules);
        lastRules = rules;
        int checked = dev.wraith.combat.Duel.hitsChecked(), ignored = dev.wraith.combat.Duel.hitsIgnored();
        if (checked >= 4 && ignored * 2 >= checked) {
            n.warn("Diagnostics", ignored + " of your last " + checked + " hits never showed on the server: it isn't counting them here "
                    + "(PvP off in this area, a safe zone, or the server rejecting them). Wraith can't change that.");
        }
        var trigger = WraithClient.get().modules().get(dev.wraith.module.impl.combat.TriggerBot.class);
        if (trigger.isEnabled()) n.info("Diagnostics", "Trigger Bot: " + trigger.status());

        // what is holding things back
        List<String> held = new ArrayList<>();
        if (mc.currentScreen != null) held.add("a screen is open");
        else if (Input.gameplayBlocked()) held.add("an inventory is opening");
        if (Combat.retreating()) held.add("Auto Retreat is retreating");
        if (AnchorController.isRunning()) held.add("an anchor macro is running");
        if (p.isUsingItem()) held.add("you're using an item");
        if (p.isSpectator()) held.add("you're in spectator");
        if (!held.isEmpty()) n.info("Diagnostics", "Held back: " + String.join(", ", held));
        var cb = WraithClient.get().modules().get(dev.wraith.module.impl.combat.CrystalBot.class);
        String hc = cb.isEnabled() ? cb.hitCrystalReport() : null;
        if (hc != null) n.info("Diagnostics", hc);
        if (dev.wraith.model.Sense.focus() != null) n.info("Diagnostics", dev.wraith.model.Sense.summary()); // the model's read of the fight

        // targets
        int players = 0;
        for (PlayerEntity e : mc.world.getPlayers()) if (e != p && e.squaredDistanceTo(p) < 16 * 16) players++;
        if (players > 0) {
            StringBuilder sb = new StringBuilder(players + " player(s) within 16 blocks");
            if (!TargetFilter.SKIPPED.isEmpty()) {
                sb.append("; skipped as: ");
                TargetFilter.SKIPPED.forEach((k, v) -> sb.append(k).append(" ×").append(v).append(' '));
            } else {
                sb.append("; all targetable");
            }
            n.info("Diagnostics", sb.toString().trim());
        } else if (held.isEmpty() && unbound.isEmpty()) {
            n.success("Diagnostics", "Nothing is holding Wraith back; no players nearby to fight");
        }
    }
}
