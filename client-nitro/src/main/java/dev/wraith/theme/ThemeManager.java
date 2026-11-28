package dev.wraith.theme;

import dev.wraith.animation.Animation;
import dev.wraith.animation.Ease;
import dev.wraith.config.ClientSettings;
import dev.wraith.util.ColorUtil;
import dev.wraith.util.Log;

import java.util.List;

/** Owns the palettes and the live, animated theme every renderer reads from. */
public final class ThemeManager {
    private final List<Theme> themes = Themes.builtIn();
    private final Theme live;
    private final Theme from;
    private Theme target;
    private final Animation blend = new Animation(1f, 480f, Ease.IN_OUT_CUBIC);
    private ClientSettings settings;

    public ThemeManager() {
        // Void is the default look (a saved config still picks its own theme).
        Theme start = find("Void");
        target = start != null ? start : themes.get(0);
        live = target.copy();
        from = target.copy();
        Log.info("ThemeManager initialized ({} themes)", themes.size());
    }

    public void bind(ClientSettings settings) { this.settings = settings; }

    /** Call once at the start of a render root. Idempotent within a frame. */
    public void update() {
        float t = blend.get();
        if (t >= 1f) live.copyFrom(target);
        else live.blend(from, target, t);
        if (settings != null && settings.customAccent.get()) {
            int c = settings.accentColor.getColor() | 0xFF000000;
            live.accent = c;
            live.accentDeep = ColorUtil.darken(c, 0.4f);
            live.glow = ColorUtil.brighten(c, 0.25f);
        }
    }

    public Theme get() { return live; }

    public Theme getTarget() { return target; }

    public List<Theme> getThemes() { return themes; }

    public void setTheme(String name) { setTheme(find(name), true); }

    public void setTheme(Theme t, boolean animate) {
        if (t == null || t == target) return;
        from.copyFrom(live);
        target = t;
        if (animate) blend.play(0f, 1f);
        else blend.set(1f);
        dev.wraith.config.ConfigManager.markDirtyStatic();
    }

    public Theme find(String name) {
        if ("Aurora".equalsIgnoreCase(name)) name = "Emerald"; // Aurora became Emerald
        for (Theme t : themes) if (t.name.equalsIgnoreCase(name)) return t;
        return null;
    }
}
