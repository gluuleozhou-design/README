package dev.wraith.model;

import dev.wraith.setting.NumberSetting;

import java.util.HashMap;
import java.util.Map;

/**
 * How each model leans the combat modules' numbers. Each entry is a multiplier per model
 * {Nexus, Sentinel, Revenant, Oblivion} on your own setting; the result stays inside the
 * setting's range (and any hard cap below). Modules read these through
 * {@link NumberSetting#tuned()}; the menu shows the change next to the value.
 */
public final class Tuning {
    private static final Map<String, float[]> T = new HashMap<>();

    private static void t(String key, float sentinel, float revenant, float oblivion) {
        T.put(key, new float[]{1f, sentinel, revenant, oblivion});
    }

    static {
        // Crystal Bot: what an explosion must be worth, what it may cost, how close to stand, how fast to flick
        t("Crystal Bot/Min damage", 1.20f, 0.85f, 0.70f);
        t("Crystal Bot/Max self damage", 0.70f, 1.20f, 1.40f);
        t("Crystal Bot/Keep health", 1.35f, 0.90f, 0.70f);
        t("Crystal Bot/Min ratio", 1.35f, 0.85f, 0.70f);
        t("Crystal Bot/Aggro below", 0.80f, 1.35f, 1.60f);
        t("Crystal Bot/Careful below", 1.30f, 0.85f, 0.60f);
        t("Crystal Bot/Idle window", 1.20f, 0.80f, 0.70f);
        t("Crystal Bot/Chase beyond", 1.40f, 0.85f, 0.65f);
        t("Crystal Bot/Aim speed", 0.92f, 1.08f, 1.20f);
        t("Crystal Bot/Focus cone", 0.85f, 1.10f, 1.25f);
        t("Crystal Bot/Crystal distance", 1.10f, 0.95f, 0.90f);
        t("Crystal Bot/Anchor distance", 1.05f, 0.97f, 0.94f);
        // Sword Bot: aim, how long it holds a side while strafing
        t("Sword Bot/Aim speed", 0.92f, 1.10f, 1.25f);
        t("Sword Bot/Strafe min", 1.30f, 0.85f, 0.70f);
        t("Sword Bot/Strafe max", 1.30f, 0.85f, 0.70f);
        // Trigger Bot and Kill Aura: aim, reactions, target switching
        t("Trigger Bot/Aim speed", 0.95f, 1.10f, 1.25f);
        t("Trigger Bot/Reaction min", 1.40f, 0.80f, 0.60f);
        t("Trigger Bot/Reaction max", 1.40f, 0.80f, 0.60f);
        t("Trigger Bot/Switch delay", 1.30f, 0.80f, 0.60f);
        t("Trigger Bot/Stickiness", 1.20f, 0.80f, 0.70f);
        t("Kill Aura/Aim speed", 0.90f, 1.10f, 1.30f);
        t("Kill Aura/Switch delay", 1.30f, 0.80f, 0.60f);
        // clicking
        t("Auto Clicker/CPS min", 0.92f, 1.05f, 1.12f);
        t("Auto Clicker/CPS max", 0.92f, 1.05f, 1.12f);
        t("Crystal Macro/Max crystals/sec", 0.90f, 1.15f, 1.20f);
        t("Crystal Macro/Break delay", 1.30f, 0.70f, 0.50f);
        t("Anchor Macro/Step delay", 1.20f, 0.80f, 0.70f);
        t("Auto Air Place/Aim speed", 0.95f, 1.05f, 1.05f);
        // staying alive
        t("Auto Totem/Reaction", 0.90f, 1.05f, 1.10f);
        t("Auto Totem/Hurry below", 1.40f, 1.00f, 0.80f);
        t("Auto Totem/Danger health", 1.30f, 0.90f, 0.75f);
        t("Auto Retreat/Retreat at", 1.50f, 0.80f, 0.50f);
        t("Auto Retreat/Resume at", 1.15f, 0.90f, 0.80f);
        t("Auto Gapple/Health", 1.25f, 0.90f, 0.75f);
        // mace: how big a fall it waits for, how sharply it tracks on the way down
        t("Auto Mace/Min fall", 1.40f, 1.00f, 0.95f);
        t("Auto Mace/Aim speed", 0.92f, 1.08f, 1.15f);
        t("Stun Slam/Min fall", 1.30f, 1.00f, 0.95f);
        t("Stun Slam/Aim speed", 0.92f, 1.08f, 1.15f);
        // movement after hits
        t("Combo Tap/Chance", 0.80f, 1.10f, 1.25f);
        t("Jump Reset/Chance", 1.15f, 1.00f, 1.00f);
    }

    /** Hard caps that hold for every model (the vanilla-possible limits). */
    private static double cap(String key, double v) {
        if (key.endsWith("/CPS min") || key.endsWith("/CPS max") || key.endsWith("/Max crystals/sec")) return Math.min(v, 20);
        if (key.equals("Crystal Bot/Aim speed") || key.equals("Auto Air Place/Aim speed")) return Math.min(v, 210);
        if (key.equals("Auto Totem/Reaction")) return Math.max(v, 100);
        if (key.endsWith("/Chance")) return Math.min(v, 100);
        if (key.endsWith("/Min fall")) return Math.max(v, 1.5);
        return v;
    }

    private Tuning() {}

    public static String key(NumberSetting s) { return s.owner() + "/" + s.getName(); }

    /** The multiplier the active model puts on this setting (1 when it doesn't touch it). */
    public static float factor(NumberSetting s) {
        float[] f = T.get(key(s));
        return f == null ? 1f : f[Models.current().ordinal()];
    }

    /** Whether any model tunes this setting (the menu marks it). */
    public static boolean tuned(NumberSetting s) { return T.containsKey(key(s)); }

    /** {@code raw} as the active model plays it. */
    public static double apply(NumberSetting s, double raw) {
        float[] f = T.get(key(s));
        if (f == null) return raw;
        double v = raw * f[Models.current().ordinal()];
        v = Math.max(s.getMin(), Math.min(s.getMax(), v));
        return cap(key(s), v);
    }
}
