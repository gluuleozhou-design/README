package dev.wraith.combat;

import dev.wraith.WraithClient;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Which combat rules the server plays by: 1.9+ (attack cooldown, shields that block a hit,
 * no crits while sprinting) or 1.8 (no cooldown, sword blocking that only halves damage, sprint
 * crits). Lots of PvP servers run 1.8 combat, either as a real 1.8 server behind ViaVersion or
 * a modern server with a combat plugin. The fighting modules built for 1.9+ did almost nothing
 * there: they waited for an attack charge the server doesn't use and never swung at anyone
 * "blocking" (everyone block-hits in 1.8).
 * <p>
 * Auto works it out from what the server shows you:
 * <ul>
 *   <li>Your attack speed is huge (16+): a combat plugin turned the cooldown off. 1.8.</li>
 *   <li>A shield appears in someone's offhand exactly while they block with a sword and is gone
 *   when they stop, or in yours exactly while you hold a sword: ViaVersion drawing 1.8 sword
 *   blocking. 1.8, after two of these.</li>
 *   <li>Anyone (you included) holds anything other than a shield in the offhand: a real offhand
 *   exists, so the server is 1.9+. This always wins.</li>
 * </ul>
 * Until it knows, it plays by 1.9+ rules. You can also set it by hand (Settings, Combat).
 */
public final class Rules {
    private Rules() {}

    private static int tick;
    private static int legacySigns;
    private static boolean modernSeen, pluginLegacy;
    private static final Set<Integer> counted = new HashSet<>();
    private static final Map<Integer, Integer> shieldOnAt = new HashMap<>(), useOnAt = new HashMap<>(), useOffAt = new HashMap<>();
    private static final Map<Integer, Boolean> hadShield = new HashMap<>(), wasUsing = new HashMap<>();
    private static boolean ownShield, ownSword;
    private static int ownShieldAt = -100, ownSwordAt = -100;

    private static String setting() {
        WraithClient w = WraithClient.get();
        return w == null || w.settings() == null ? "Auto" : w.settings().combatRules.get();
    }

    /** The server plays 1.8 combat. */
    public static boolean legacy() {
        String s = setting();
        if (s.equals("1.8")) return true;
        if (s.equals("1.9+")) return false;
        return pluginLegacy || (legacySigns >= 2 && !modernSeen);
    }

    /** For Diagnostics. */
    public static String describe() {
        String s = setting();
        if (!s.equals("Auto")) return s + " (set by hand)";
        if (pluginLegacy) return "1.8 (attack cooldown turned off by the server)";
        if (modernSeen) return "1.9+ (players have real offhands)";
        if (legacySigns >= 2) return "1.8 (ViaVersion sword blocking seen)";
        return "1.9+ (not sure yet: assuming the modern rules)";
    }

    private static boolean shield(ItemStack s) { return s.isOf(Items.SHIELD); }

    /** Start of every tick. */
    public static void tick() {
        tick++;
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || mc.world == null) return;
        pluginLegacy = p.getAttributeValue(EntityAttributes.ATTACK_SPEED) >= 16.0;

        // your own hands
        ItemStack off = p.getOffHandStack();
        if (!off.isEmpty() && !shield(off)) modernSeen = true;
        boolean sword = Combat.isWeapon(p.getMainHandStack());
        boolean sh = shield(off);
        if (sword != ownSword) {
            ownSword = sword;
            ownSwordAt = tick;
        }
        if (sh != ownShield) {
            ownShield = sh;
            ownShieldAt = tick;
            // the shield came or went within a couple of ticks of switching to or away from a sword
            if (Math.abs(ownShieldAt - ownSwordAt) <= 2 && sh == sword) legacySigns++;
        }

        // other players
        for (PlayerEntity e : mc.world.getPlayers()) {
            if (e == p || e.squaredDistanceTo(p) > 48 * 48) continue;
            int id = e.getId();
            ItemStack o = e.getOffHandStack();
            if (!o.isEmpty() && !shield(o)) {
                modernSeen = true;
                continue;
            }
            boolean using = e.isUsingItem();
            boolean s2 = shield(o);
            if (!Boolean.valueOf(using).equals(wasUsing.get(id))) {
                if (using) useOnAt.put(id, tick);
                else useOffAt.put(id, tick);
                wasUsing.put(id, using);
            }
            Boolean before = hadShield.get(id);
            if (before != null && before != s2) {
                if (s2) {
                    shieldOnAt.put(id, tick);
                } else if (!counted.contains(id)) {
                    // the shield showed up as they started blocking and left as they stopped:
                    // ViaVersion's picture of 1.8 sword blocking
                    int on = shieldOnAt.getOrDefault(id, -100), useOn = useOnAt.getOrDefault(id, -200), useOff = useOffAt.getOrDefault(id, -200);
                    if (Math.abs(on - useOn) <= 3 && Math.abs(tick - useOff) <= 3 && Combat.isWeapon(e.getMainHandStack())) {
                        legacySigns++;
                        counted.add(id); // one sign per player, so one block-hitter can't decide it alone
                    }
                }
            }
            hadShield.put(id, s2);
        }
    }

    public static void reset() {
        legacySigns = 0;
        modernSeen = false;
        counted.clear();
        shieldOnAt.clear();
        useOnAt.clear();
        useOffAt.clear();
        hadShield.clear();
        wasUsing.clear();
        ownShieldAt = ownSwordAt = -100;
    }
}
