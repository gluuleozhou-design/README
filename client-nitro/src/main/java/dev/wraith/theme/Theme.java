package dev.wraith.theme;

import dev.wraith.util.ColorUtil;

/**
 * A named palette. Fields are mutable so the live theme can be blended between palettes
 * without allocating anything per frame.
 */
public final class Theme {
    public final String name;
    public final String description;
    /** Deepest layer: window base, overlays. */
    public int background;
    /** Panels and content regions. */
    public int surface;
    /** Cards, controls and hover fills. */
    public int raised;
    /** Hairline borders. */
    public int stroke;
    public int text;
    public int textSecondary;
    public int textMuted;
    /** Primary accent: used sparingly for state and focus. */
    public int accent;
    /** Deeper accent tone, for gradients and pressed states. */
    public int accentDeep;
    /** Soft glow colour. */
    public int glow;
    public int success;
    public int danger;
    /** Gilded Obsidian's gold lining and obsidian texture, 0..1 (blends when switching themes). */
    public float gild;

    public Theme(String name, String description, int background, int surface, int raised, int text, int textSecondary,
                 int textMuted, int accent, int accentDeep, int glow, int danger) {
        this.name = name;
        this.description = description;
        this.background = background;
        this.surface = surface;
        this.raised = raised;
        this.stroke = ColorUtil.withAlpha(text, 0.075f);
        this.text = text;
        this.textSecondary = textSecondary;
        this.textMuted = textMuted;
        this.accent = accent;
        this.accentDeep = accentDeep;
        this.glow = glow;
        this.success = ColorUtil.lerp(accent, 0xFF7FE0B8, 0.6f);
        this.danger = danger;
    }

    /** Marks a theme as gilded (gold lining, obsidian texture, gold-foil wordmark). */
    public Theme gilded() {
        this.gild = 1f;
        return this;
    }

    public Theme copy() {
        Theme t = new Theme(name, description, background, surface, raised, text, textSecondary, textMuted, accent, accentDeep, glow, danger);
        t.copyFrom(this);
        return t;
    }

    public void copyFrom(Theme o) {
        background = o.background;
        surface = o.surface;
        raised = o.raised;
        stroke = o.stroke;
        text = o.text;
        textSecondary = o.textSecondary;
        textMuted = o.textMuted;
        accent = o.accent;
        accentDeep = o.accentDeep;
        glow = o.glow;
        success = o.success;
        danger = o.danger;
        gild = o.gild;
    }

    public void blend(Theme a, Theme b, float t) {
        background = ColorUtil.lerp(a.background, b.background, t);
        surface = ColorUtil.lerp(a.surface, b.surface, t);
        raised = ColorUtil.lerp(a.raised, b.raised, t);
        stroke = ColorUtil.lerp(a.stroke, b.stroke, t);
        text = ColorUtil.lerp(a.text, b.text, t);
        textSecondary = ColorUtil.lerp(a.textSecondary, b.textSecondary, t);
        textMuted = ColorUtil.lerp(a.textMuted, b.textMuted, t);
        accent = ColorUtil.lerp(a.accent, b.accent, t);
        accentDeep = ColorUtil.lerp(a.accentDeep, b.accentDeep, t);
        glow = ColorUtil.lerp(a.glow, b.glow, t);
        success = ColorUtil.lerp(a.success, b.success, t);
        danger = ColorUtil.lerp(a.danger, b.danger, t);
        gild = a.gild + (b.gild - a.gild) * t;
    }
}
