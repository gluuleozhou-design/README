package dev.wraith.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.ColorSetting;
import dev.wraith.setting.ModeSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.setting.Setting;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-wide preferences shown on the Settings page. Each group maps to a tab; adding a
 * setting to a group is all it takes for it to appear in the GUI and in configs.
 */
public final class ClientSettings {
    // Appearance
    public final BooleanSetting customAccent = new BooleanSetting("Custom accent", "Use your own accent colour instead of the theme's", false);
    public final ColorSetting accentColor = new ColorSetting("Accent colour", "Replaces the theme accent everywhere", 0xFF8FD3FF, false)
            .visibleWhen(customAccent::get);
    public final ModeSetting logoColor = new ModeSetting("Logo colour", "The lotus in your theme's colours (it changes with the theme), or always Void purple", "Theme", "Theme", "Void purple");
    public final ModeSetting iconStyle = new ModeSetting("Icon style",
            "Outline: hollow line icons drawn in your theme colour, with a few detail lines. Filled: two-tone pictures", "Outline", "Outline", "Filled");
    public final BooleanSetting glowEffects = new BooleanSetting("Glow", "Soft light around active elements", true);
    public final NumberSetting glowStrength = new NumberSetting("Glow strength", "How bright glows appear", 1.0, 0.25, 1.5, 0.05)
            .suffix("x").visibleWhen(glowEffects::get);
    public final NumberSetting panelOpacity = new NumberSetting("Panel opacity", "How solid the glass panels look", 0.9, 0.6, 1.0, 0.01);
    public final NumberSetting roundness = new NumberSetting("Roundness", "Corner radius across the interface", 1.0, 0.0, 1.6, 0.05)
            .suffix("x");
    public final BooleanSetting wraithFonts = new BooleanSetting("Wraith fonts", "Use the bundled typefaces instead of the Minecraft font", true);

    // Interface
    public final NumberSetting uiScale = new NumberSetting("Interface scale", "Size of the Wraith interface on top of your GUI scale", 1.0, 0.75, 1.5, 0.05)
            .suffix("x");
    public final BooleanSetting blur = new BooleanSetting("Background blur", "Blur the game behind Wraith screens", true);
    public final BooleanSetting dimBackground = new BooleanSetting("Dim background", "Darken the game behind Wraith screens", true);
    public final BooleanSetting searchOnType = new BooleanSetting("Type to search", "Start searching as soon as you type in the menu", true);
    public final BooleanSetting uiSounds = new BooleanSetting("Interface sounds", "Quiet clicks and chimes", true);
    public final NumberSetting soundVolume = new NumberSetting("Sound volume", "Volume of interface sounds", 0.5, 0.05, 1.0, 0.05)
            .visibleWhen(uiSounds::get);
    public final BooleanSetting rememberPage = new BooleanSetting("Remember last page", "Reopen the menu where you left it", true);

    // Animations
    public final NumberSetting animationSpeed = new NumberSetting("Animation speed", "Playback speed of every transition", 1.0, 0.5, 2.0, 0.05)
            .suffix("x");
    public final BooleanSetting reduceMotion = new BooleanSetting("Reduce motion", "Make transitions near-instant", false);
    public final ModeSetting openEasing = new ModeSetting("Open easing", "Curve used when the menu opens", "Expo",
            "Expo", "Cubic", "Back", "Elastic");
    public final BooleanSetting toggleSparks = new BooleanSetting("Toggle sparks", "Small burst of sparks when you enable a module", true);
    public final BooleanSetting staggerCards = new BooleanSetting("Stagger cards", "Cards cascade in when a page opens", true);
    public final BooleanSetting openShine = new BooleanSetting("Opening shine", "A sweep of light across the menu when it opens", true);
    public final BooleanSetting logoBloom = new BooleanSetting("Logo bloom", "The lotus opens from a pod each time the menu opens", true);
    public final ModeSetting menuIntro = new ModeSetting("Model intro", "Your model's lotus blooms big in the middle of the screen, with its own effects, before the menu appears",
            "First open", "First open", "Every open", "Off");
    public final BooleanSetting modelEffects = new BooleanSetting("Model effects", "Your model's signature now and then on the menu: lightning, shields, blades", true);

    // HUD
    public final BooleanSetting snapToGuides = new BooleanSetting("Snap to guides", "HUD elements snap to edges, centres and each other", true);
    public final BooleanSetting hudInF3 = new BooleanSetting("Show with debug screen", "Keep the HUD visible while F3 is open", false);

    // Performance
    public final BooleanSetting particles = new BooleanSetting("Particles", "Drifting motes and sparks", true);
    public final NumberSetting particleDensity = new NumberSetting("Particle density", "How many particles spawn", 1.0, 0.25, 2.0, 0.05)
            .suffix("x").visibleWhen(particles::get);
    public final NumberSetting particleCap = new NumberSetting("Particle limit", "Hard cap per effect", 80, 20, 200, 10)
            .visibleWhen(particles::get);
    public final BooleanSetting hudParticles = new BooleanSetting("HUD particles", "Motes around the watermark", true)
            .visibleWhen(particles::get);

    // Nitro
    public final BooleanSetting nitroTag = new BooleanSetting("Nitro tag", "The burning NITRO tag under the wordmark", true);
    public final BooleanSetting nitroSound = new BooleanSetting("Nitro sound", "A rock stinger as the Nitro tag lights up when the menu opens", true);
    public final BooleanSetting nitroMarks = new BooleanSetting("Nitro marks", "A small flame next to every module and setting Wraith Nitro added or rebuilt", true);
    public final BooleanSetting nitroEmbers = new BooleanSetting("Nitro embers", "Embers rising behind the menu and a flame-lit edge on the sidebar", true);
    public final BooleanSetting nitroFlowers = new BooleanSetting("Nitro flowers",
            "The model flowers come alive: light climbing the petals, twinkling tips, a beating heart, and a stronger signature for each model", true);
    public final BooleanSetting nitroWatermark = new BooleanSetting("Nitro watermark", "The NITRO tag under the HUD watermark", true);

    // Combat
    public final ModeSetting combatRules = new ModeSetting("Combat rules",
            "What the server plays by. 1.9+: attack cooldown, shields block hits, no sprint crits. 1.8: no cooldown, sword blocking only halves damage (many PvP servers). Auto works it out",
            "Auto", "Auto", "1.9+", "1.8");

    public record Group(String tab, String title, List<Setting<?>> settings) {}

    private final List<Group> groups = new ArrayList<>();

    public ClientSettings() {
        groups.add(new Group("Appearance", "Nitro", List.of(nitroTag, nitroSound, nitroMarks, nitroEmbers, nitroFlowers, nitroWatermark)));
        groups.add(new Group("Appearance", "Colour and light", List.of(customAccent, accentColor, logoColor, iconStyle, glowEffects, glowStrength)));
        groups.add(new Group("Appearance", "Surfaces", List.of(panelOpacity, roundness, wraithFonts)));
        groups.add(new Group("Interface", "Layout", List.of(uiScale, rememberPage, searchOnType)));
        groups.add(new Group("Interface", "Backdrop", List.of(blur, dimBackground)));
        groups.add(new Group("Interface", "Sound", List.of(uiSounds, soundVolume)));
        groups.add(new Group("Animations", "Motion", List.of(animationSpeed, reduceMotion, openEasing)));
        groups.add(new Group("Animations", "Details", List.of(toggleSparks, staggerCards, openShine, logoBloom, menuIntro, modelEffects)));
        groups.add(new Group("HUD", "Editor", List.of(snapToGuides, hudInF3)));
        groups.add(new Group("Performance", "Particles", List.of(particles, particleDensity, particleCap, hudParticles)));
        groups.add(new Group("Combat", "Server rules", List.of(combatRules)));
    }

    public List<Group> groups() { return groups; }

    public List<Group> groups(String tab) {
        List<Group> out = new ArrayList<>();
        for (Group g : groups) if (g.tab().equals(tab)) out.add(g);
        return out;
    }

    public float roundness() { return roundness.getFloat(); }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        for (Group g : groups) for (Setting<?> s : g.settings()) o.add(key(s), s.toJson());
        return o;
    }

    public void fromJson(JsonObject o) {
        if (o == null) return;
        for (Group g : groups) {
            for (Setting<?> s : g.settings()) {
                JsonElement e = o.get(key(s));
                if (e != null) s.fromJson(e);
            }
        }
    }

    public void resetAll() {
        for (Group g : groups) for (Setting<?> s : g.settings()) s.reset();
    }

    private static String key(Setting<?> s) { return s.getName().toLowerCase().replace(' ', '_'); }
}
