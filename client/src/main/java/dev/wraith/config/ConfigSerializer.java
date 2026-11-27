package dev.wraith.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.wraith.WraithClient;
import dev.wraith.module.Module;
import dev.wraith.setting.Setting;
import dev.wraith.theme.Theme;

/** Converts the whole client state to and from the config JSON layout. */
public final class ConfigSerializer {
    public static final int VERSION = 24;
    /** Version of the last config file read (to re-save old files right away). */
    public static int lastReadVersion = VERSION;

    /** Modules whose settings were retuned in version 2: older saved values are dropped for these. */
    private static final java.util.Set<String> RETUNED_V2 = java.util.Set.of("Auto Totem", "Hover Totem", "Safe Anchor", "Anchor Macro",
            "Trigger Bot", "Kill Aura", "Auto Mace", "Stun Slam", "Breach Swap", "Pearl Catch", "Auto Hit Crystal");
    /** Retuned again in version 3. */
    /** Single settings whose defaults changed in version 18 ("Module/Setting"): only these go back to default. */
    private static final java.util.Set<String> RETUNED_SETTINGS_V18 = java.util.Set.of("Safe Anchor/Chord window", "Crystal Bot/Aim speed");
    private static final java.util.Set<String> RETUNED_SETTINGS_V19 = java.util.Set.of("Crystal Bot/Max self damage", "Crystal Bot/Min ratio");
    private static final java.util.Set<String> RETUNED_SETTINGS_V20 = java.util.Set.of("Crystal Bot/Max self damage", "Crystal Bot/Min ratio",
            "Crystal Bot/Damage tick timing", "Safe Anchor/Chord window");
    private static final java.util.Set<String> RETUNED_SETTINGS_V21 = java.util.Set.of("Auto Air Place/Second anchor", "Crystal Bot/Aim speed");
    private static final java.util.Set<String> RETUNED_SETTINGS_V22 = java.util.Set.of("Sword Bot/Combo taps");
    private static final java.util.Set<String> RETUNED_SETTINGS_V23 = java.util.Set.of("Block ESP/Range", "Block ESP/Limit", "Tracers/Range");
    private static final java.util.Set<String> RETUNED_V17 = java.util.Set.of("Crystal Bot", "Auto Retreat");
    private static final java.util.Set<String> RETUNED_V16 = java.util.Set.of("Crystal Bot", "Anchor Macro", "Trigger Bot");
    private static final java.util.Set<String> RETUNED_V15 = java.util.Set.of("Crystal Bot");
    private static final java.util.Set<String> RETUNED_V13 = java.util.Set.of("Trigger Bot", "Crystal Bot", "Auto Mace", "Stun Slam");
    private static final java.util.Set<String> RETUNED_V12 = java.util.Set.of("Crystal Bot", "Stun Slam");
    private static final java.util.Set<String> RETUNED_V11 = java.util.Set.of("Auto Mace", "Stun Slam", "Crystal Bot", "Auto Totem");
    private static final java.util.Set<String> RETUNED_V10 = java.util.Set.of("Auto Mace", "Stun Slam");
    private static final java.util.Set<String> RETUNED_V9 = java.util.Set.of("Trigger Bot", "Auto Mace", "Auto Pearl Crystal");
    private static final java.util.Set<String> RETUNED_V8 = java.util.Set.of("Auto Pearl Crystal", "Auto Mace", "Stun Slam");
    private static final java.util.Set<String> RETUNED_V7 = java.util.Set.of("Auto Totem", "Pot Refill");
    private static final java.util.Set<String> RETUNED_V6 = java.util.Set.of("Auto Totem", "Trigger Bot");
    private static final java.util.Set<String> RETUNED_V5 = java.util.Set.of("Trigger Bot");
    private static final java.util.Set<String> RETUNED_V4 = java.util.Set.of("Safe Anchor", "Auto Pearl Crystal", "Auto Mace");
    private static final java.util.Set<String> RETUNED_V3 = java.util.Set.of("Safe Anchor", "Auto Web", "Shield Stun", "Auto Mace", "Stun Slam", "Auto Pearl Crystal");

    private ConfigSerializer() {}

    /** Combat modules switched on in each game-mode preset. */
    public static final java.util.Map<String, java.util.List<String>> PRESETS = new java.util.LinkedHashMap<>();

    static {
        PRESETS.put("crystal", java.util.List.of("Crystal Bot", "Anchor Macro", "Safe Anchor", "Auto Pearl Crystal", "Crystal Macro", "Crystal Optimizer", "Pop Counter", "Auto Totem"));
        PRESETS.put("sword", java.util.List.of("Trigger Bot", "Auto Crit", "Combo Tap", "Jump Reset", "Shield Stun", "Auto Totem", "Auto Retreat"));
        PRESETS.put("mace", java.util.List.of("Auto Mace", "Stun Slam", "Attribute Swap", "Pearl Catch", "Auto Totem", "Auto Retreat"));
        PRESETS.put("uhc", java.util.List.of("Trigger Bot", "Shield Stun", "Auto Web", "Anti Web", "Auto Gapple", "Water Clutch", "Auto Retreat"));
        PRESETS.put("pot", java.util.List.of("Trigger Bot", "Auto Health Pot", "Pot Refill"));
        PRESETS.put("nethpot", java.util.List.of("Trigger Bot", "Shield Stun", "Auto Health Pot", "Pot Refill", "Auto Totem", "Auto Gapple"));
        PRESETS.put("cart", java.util.List.of("Auto Insta Cart", "Auto Xbow", "Auto Totem", "Trigger Bot", "Auto Retreat"));
    }

    /** Current setup with only {@code enabled} switched on among Combat modules. */
    public static JsonObject preset(WraithClient w, String name, java.util.List<String> enabled) {
        JsonObject root = write(w);
        root.addProperty("preset", true); // made by Wraith: safe to refresh when presets are recreated
        JsonObject modules = root.getAsJsonObject("modules");
        for (Module m : w.modules().getModules()) {
            if (m.getCategory() != dev.wraith.module.Category.COMBAT || !m.isToggleable()) continue;
            JsonObject mo = modules.getAsJsonObject(m.getName());
            if (mo != null) mo.addProperty("enabled", enabled.contains(m.getName()));
        }
        if (name.equals("uhc")) {
            JsonObject stun = modules.getAsJsonObject("Shield Stun");
            if (stun != null && stun.has("settings")) stun.getAsJsonObject("settings").addProperty("mode", "Stun web");
        }
        return root;
    }

    public static JsonObject write(WraithClient w) {
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.addProperty("theme", w.themes().getTarget().name);
        root.add("client", w.settings().toJson());
        JsonObject modules = new JsonObject();
        for (Module m : w.modules().getModules()) {
            JsonObject mo = new JsonObject();
            if (m.isToggleable()) mo.addProperty("enabled", m.isEnabled());
            JsonObject so = new JsonObject();
            for (Setting<?> s : m.getSettings()) so.add(key(s), s.toJson());
            mo.add("settings", so);
            modules.add(m.getName(), mo);
        }
        root.add("modules", modules);
        root.add("hud", w.hud().toJson());
        return root;
    }

    public static void read(WraithClient w, JsonObject root) {
        if (root.has("client") && root.get("client").isJsonObject()) w.settings().fromJson(root.getAsJsonObject("client"));
        int fileVersion = root.has("version") ? root.get("version").getAsInt() : 1;
        if (fileVersion < 24) w.settings().logoColor.reset(); // the lotus follows the theme now
        if (root.has("theme")) {
            Theme t = w.themes().find(root.get("theme").getAsString());
            if (t != null) w.themes().setTheme(t, false);
        }
        // HUD before modules: some client modules mirror HUD element visibility.
        if (root.has("hud") && root.get("hud").isJsonObject()) w.hud().fromJson(root.getAsJsonObject("hud"));
        if (root.has("modules") && root.get("modules").isJsonObject()) {
            JsonObject modules = root.getAsJsonObject("modules");
            int version = root.has("version") ? root.get("version").getAsInt() : 1;
            lastReadVersion = version;
            for (Module m : w.modules().getModules()) {
                JsonElement e = modules.get(m.getName());
                if (e == null || !e.isJsonObject()) {
                    // This config predates the module (or never had it): start it from its
                    // defaults instead of carrying over whatever the previous config had on.
                    for (Setting<?> s : m.getSettings()) s.reset();
                    if (m.isToggleable() && m.isEnabled() != m.defaultEnabled()) m.setEnabled(m.defaultEnabled());
                    continue;
                }
                JsonObject mo = e.getAsJsonObject();
                boolean retuned = retuned(m.getName(), version);
                JsonObject so = mo.has("settings") && mo.get("settings").isJsonObject() ? mo.getAsJsonObject("settings") : null;
                for (Setting<?> s : m.getSettings()) {
                    String sk = m.getName() + "/" + s.getName();
                    boolean settingRetuned = (version < 18 && RETUNED_SETTINGS_V18.contains(sk)) || (version < 19 && RETUNED_SETTINGS_V19.contains(sk))
                            || (version < 20 && RETUNED_SETTINGS_V20.contains(sk))
                            || (version < 21 && RETUNED_SETTINGS_V21.contains(sk))
                            || (version < 22 && RETUNED_SETTINGS_V22.contains(sk))
                            || (version < 23 && RETUNED_SETTINGS_V23.contains(sk));
                    JsonElement v = so == null || retuned || settingRetuned ? null : so.get(key(s));
                    if (v != null) s.fromJson(v);
                    else s.reset(); // missing (newer setting) or retuned: the default, not the last config's value
                }
                if (m.isToggleable()) {
                    boolean on = mo.has("enabled") ? mo.get("enabled").getAsBoolean() : m.defaultEnabled();
                    if (m.isEnabled() != on) m.setEnabled(on);
                }
            }
        }
    }

    private static boolean retuned(String name, int version) {
        return (version < 2 && RETUNED_V2.contains(name)) || (version < 3 && RETUNED_V3.contains(name))
                || (version < 4 && RETUNED_V4.contains(name)) || (version < 5 && RETUNED_V5.contains(name))
                || (version < 6 && RETUNED_V6.contains(name)) || (version < 7 && RETUNED_V7.contains(name))
                || (version < 8 && RETUNED_V8.contains(name)) || (version < 9 && RETUNED_V9.contains(name))
                || (version < 10 && RETUNED_V10.contains(name)) || (version < 11 && RETUNED_V11.contains(name))
                || (version < 12 && RETUNED_V12.contains(name)) || (version < 13 && RETUNED_V13.contains(name))
                || (version < 15 && RETUNED_V15.contains(name)) || (version < 16 && RETUNED_V16.contains(name))
                || (version < 17 && RETUNED_V17.contains(name));
    }

    private static String key(Setting<?> s) { return s.getName().toLowerCase().replace(' ', '_'); }
}
