package dev.wraith.module;

import dev.wraith.WraithClient;
import dev.wraith.keybind.Keybind;
import dev.wraith.render.Icon;
import dev.wraith.setting.BooleanSetting;
import dev.wraith.setting.KeybindSetting;
import dev.wraith.setting.NumberSetting;
import dev.wraith.setting.Setting;
import dev.wraith.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Base class for every module. A module has a name, a description, a category, an on/off
 * state, a keybind and any number of settings, which the GUI and config system discover
 * automatically.
 * <p>
 * To add a module: extend this class, declare settings with {@link #add}, override the
 * lifecycle hooks you need, then register it in {@link ModuleManager}.
 */
public abstract class Module {
    private final String name;
    private final String description;
    private final Category category;
    private boolean enabled;
    private Icon icon;
    private NumberSetting inline;
    private final java.util.EnumSet<Section> sections = java.util.EnumSet.noneOf(Section.class);

    private final List<Setting<?>> own = new ArrayList<>();
    private List<Setting<?>> all;

    public final KeybindSetting keybind;
    public final BooleanSetting showInArrayList;

    protected Module(String name, String description, Category category) {
        this(name, description, category, Keybind.NONE);
    }

    protected Module(String name, String description, Category category, Keybind defaultKey) {
        this.name = name;
        this.description = description;
        this.category = category;
        this.icon = category.icon;
        this.keybind = new KeybindSetting("Keybind", "Key or mouse button that toggles this module", defaultKey);
        this.showInArrayList = new BooleanSetting("Show in module list", "List this module on the HUD while it is enabled", true);
    }

    /** Registers a setting. Returns it so it can be assigned to a field in one line. */
    /** A setting that's new in Wraith Nitro (marked with a flame in the menu); also marks this module. */
    protected <S extends Setting<?>> S nitro(S setting) {
        setting.markNitro();
        nitroModule = true;
        return add(setting);
    }

    private boolean nitroModule;

    /** Wraith Nitro rebuilt part of this module. */
    public boolean isNitro() { return nitroModule; }

    protected void markNitro() { nitroModule = true; }

    protected <S extends Setting<?>> S add(S setting) {
        setting.setOwner(name);
        own.add(setting);
        all = null;
        return setting;
    }

    /** Sets the icon shown on this module's row (defaults to the category icon). */
    protected void icon(Icon icon) { this.icon = icon; }

    /**
     * Shows {@code setting} as a slider directly on the module's row, next to its switch.
     * The setting must already be registered with {@link #add}.
     */
    protected void inline(NumberSetting setting) { this.inline = setting; }

    public Icon getIcon() { return icon; }

    /** Puts this module in one or more Combat sections. */
    protected void sections(Section... s) { sections.addAll(java.util.Arrays.asList(s)); }

    public boolean inSection(Section s) { return sections.contains(s); }

    public NumberSetting getInlineSetting() { return inline; }

    public String getName() { return name; }

    public String getDescription() { return description; }

    public Category getCategory() { return category; }

    /** Settings in display order: the module's own, then keybind and list visibility. */
    public List<Setting<?>> getSettings() {
        if (all == null) {
            List<Setting<?>> l = new ArrayList<>(own);
            l.add(keybind);
            if (isToggleable() && showsInArrayListOption()) l.add(showInArrayList);
            all = Collections.unmodifiableList(l);
        }
        return all;
    }

    /** Whether the module has an on/off state. Menu-style modules (like ClickGUI) return false. */
    public boolean isToggleable() { return true; }

    protected boolean showsInArrayListOption() { return true; }

    public boolean isEnabled() { return enabled; }

    public void toggle() { setEnabled(!isEnabled(), true); }

    public void setEnabled(boolean value) { setEnabled(value, false); }

    /**
     * Changes the state and fires the lifecycle hook. Errors inside a hook disable the module
     * and are reported instead of crashing the game.
     */
    public void setEnabled(boolean value, boolean notify) {
        if (!isToggleable() || value == isEnabled()) return;
        storeEnabled(value);
        try {
            if (value) onEnable();
            else onDisable();
        } catch (Throwable t) {
            fail("toggling", t);
            return;
        }
        WraithClient w = WraithClient.get();
        if (w != null && w.config() != null) w.config().markDirty();
        if (w != null && notify && w.notifications() != null) w.notifications().moduleToggled(this, value);
        if (notify) dev.wraith.gui.UiSounds.module(value); // the menu's switch and your key alike
    }

    /** Where the state lives. Modules linked to other state (e.g. HUD elements) override this. */
    protected void storeEnabled(boolean value) { this.enabled = value; }

    private boolean defaultEnabled;

    /** Captured right after construction: the on/off state a fresh install starts with. */
    public void captureDefaults() { defaultEnabled = enabled; }

    public boolean defaultEnabled() { return defaultEnabled; }

    /** Called by the module manager every client tick while enabled. */
    public final void tick() {
        try {
            onTick();
        } catch (Throwable t) {
            fail("ticking", t);
        }
    }

    /** Called at the start of every client tick while enabled (before movement is sent). */
    public final void preTick() {
        try {
            onPreTick();
        } catch (Throwable t) {
            fail("ticking", t);
        }
    }

    /** Called by the module manager every rendered frame while enabled. */
    public final void frame(float dt) {
        try {
            onFrame(dt);
        } catch (Throwable t) {
            fail("running", t);
        }
    }

    private void fail(String what, Throwable t) {
        Log.error(name + " failed while " + what + " and was disabled", t);
        storeEnabled(false);
        WraithClient w = WraithClient.get();
        if (w != null && w.notifications() != null) w.notifications().error(name + " stopped", "It ran into an error and was switched off");
    }

    /** Short state text shown next to the name in the module list, or null. */
    public String getSuffix() { return null; }

    protected void onEnable() {}

    protected void onDisable() {}

    /**
     * Called when the world changes (joining, respawning into another dimension, or a proxy
     * server switch). Drop any references to entities or blocks from the old world here.
     */
    public void onWorldChange() {}

    protected void onTick() {}

    /** Start-of-tick hook: request rotations here so they go out with this tick's movement. */
    protected void onPreTick() {}

    /** Per-frame hook for work that needs finer timing than ticks (e.g. inventory hovering). */
    protected void onFrame(float dt) {}
}
